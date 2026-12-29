package com.andreaserick.multiversechess

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import com.andreaserick.multiversechess.ai.ChatMessage
import com.andreaserick.multiversechess.ai.DeviceModelRunner
import com.andreaserick.multiversechess.ai.LanguageModel
import com.andreaserick.multiversechess.engine.GameSession
import com.andreaserick.multiversechess.engine.GameState
import com.andreaserick.multiversechess.engine.Mode
import com.andreaserick.multiversechess.engine.Move
import com.andreaserick.multiversechess.engine.OnlineEvent
import com.andreaserick.multiversechess.engine.Outcome
import com.andreaserick.multiversechess.engine.Pos
import com.andreaserick.multiversechess.engine.Side
import com.andreaserick.multiversechess.engine.TurnSearch
import com.andreaserick.multiversechess.engine.TurnSearchResult
import com.andreaserick.multiversechess.engine.Variant
import com.andreaserick.multiversechess.online.Ticket
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject

/** A device that keeps its files in [filesDir] and everything else in memory. */
internal class FakePlatform(
    override val filesDir: File,
    override val relayUrl: String = "",
    override val deviceModels: DeviceModelRunner? = null,
) : Platform {
    val stored = HashMap<String, MutableMap<String, Any?>>()

    override fun values(name: String): KeyValues = FakeValues(stored.getOrPut(name) { HashMap() })
    override fun seal(text: String): String = if (text.isEmpty()) "" else text.reversed()
    override fun open(sealed: String): String = sealed.reversed()
}

/** A model on the device, that answers when the test says. Like a real one, it can't be interrupted. */
internal class FakeDeviceModel : DeviceModelRunner {
    /** The answers asked for so far, in order. */
    val asked = mutableListOf<CompletableDeferred<String>>()
    var releases = 0
        private set

    /** Whether it has been asked something since it was last released, and so takes up memory. */
    var loaded = false
        private set

    fun chosenOn(platform: Platform) = platform.values("ai").edit {
        put("provider", "ON_DEVICE")
        put("device_model", "fake.litertlm")
    }

    override fun model(file: File, name: String) = object : LanguageModel {
        override val name = name

        override suspend fun chat(system: String, messages: List<ChatMessage>): String {
            loaded = true
            val answer = CompletableDeferred<String>().also(asked::add)
            return withContext(NonCancellable) { answer.await() }
        }
    }

    override suspend fun release() {
        releases++
        loaded = false
    }

    override fun closeIdle() = Unit
}

/** The work [start] sets going in this view model, to wait for even once it's cancelled. */
internal fun GameViewModel.jobOf(start: GameViewModel.() -> Unit): Job {
    val jobs = viewModelScope.coroutineContext.job.children
    val before = jobs.toSet()
    start()
    return jobs.single { it !in before }
}

/**
 * Keeps every search from starting until the latch this gives back is counted down. One that's over before anyone can
 * wait for it counts at once, and on a slow machine, which ones are is chance. Whatever starts them queues behind what
 * holds the threads.
 */
internal fun holdSearches(): CountDownLatch {
    val held = CountDownLatch(1)
    repeat(Runtime.getRuntime().availableProcessors().coerceAtLeast(2)) { CoroutineScope(Dispatchers.Default).launch { held.await() } }
    return held
}

/** Closes the app this view model belongs to, whatever it's doing. */
internal fun GameViewModel.closeApp() = ViewModelStore().run {
    put("game", this@closeApp)
    clear()
}

/** The relay's rule for the key a seat is taken with, which its own tests hold it to (relay/test/vectors.json). */
internal object RelayKeyRule {
    private val keys = JSONObject(File("../relay/test/vectors.json").readText()).getJSONObject("keys")
    private val rule = Regex(keys.getString("rule"))

    /** What the relay looks for the key under. */
    val field: String = keys.getString("field")

    fun takes(key: String): Boolean = rule.matches(key)
}

/**
 * A relay where Ada invites a friend to play Black in any game asked for, a [variant] game with [modes]; it gives out
 * the seat, and keeps the games' events and passes them on, as relay/src/index.js does. [rolls] are its dice.
 */
internal class InvitingRelay(
    private val modes: Set<Mode> = emptySet(),
    private val variant: Variant = Variant.STANDARD,
    private val rolls: Random = Random(0),
) : AutoCloseable {
    private val server = MockWebServer()

    /** A game: its events so far, and the connection of the player at this device. */
    private class Room {
        val events = mutableListOf<JSONObject>()
        var socket: WebSocket? = null
    }

    private val rooms = HashMap<String, Room>()

    /** What happens to the next event the player sends, as when the connection drops around it. */
    enum class Loss { EVENT, ECHO }

    /** Set to lose the next event sent, or its echo, and the connection with it; null again once that has happened. */
    @Volatile
    var toLose: Loss? = null

    /** Every request to create or join a game: its path and what was sent. */
    val posts = CopyOnWriteArrayList<Pair<String, JSONObject>>()

    /** The keys of the seats taken, by the path they were taken at; empty for a join without one. */
    private val seats = HashMap<String, String>()

    /** How many more joins go unanswered, as when the connection drops once the relay has given out the seat. */
    @Volatile
    var answersToLose = 0
    val url: String

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = answer(request)
        }
        server.start()
        url = server.url("/").toString().trimEnd('/')
    }

    /** Someone else takes the seat in the game [code]. */
    fun fill(code: String) = synchronized(seats) { seats["/api/rooms/$code/join"] = "someone else's key" }

    /** The events of the game [code], in order. */
    fun events(code: String): List<JSONObject> = synchronized(seats) { rooms[code]?.events.orEmpty().toList() }

    /** The friend's [event] in the game [code], as [side]: kept, and passed on to the player if they're connected. */
    fun pass(code: String, side: Side, event: OnlineEvent) = synchronized(seats) { keep(room(code), side, OnlineEvent.encode(event)) }

    /** The connection to the game [code] drops, if it's open. */
    fun disconnect(code: String) = synchronized(seats) { room(code).socket?.drop() }

    private fun WebSocket.drop() = close(GOING_AWAY, null)

    private fun room(code: String) = rooms.getOrPut(code, ::Room)

    private fun keep(room: Room, side: Side, event: String, echo: Boolean = true) {
        val kept = JSONObject().put("side", side.name).put("event", event)
        if (Mode.QUANTUM in modes) kept.put("roll", rolls.nextLong().toULong().toString(16).padStart(16, '0'))
        room.events += kept
        if (echo) room.socket?.send(JSONObject(kept.toString()).put("type", "event").put("index", room.events.lastIndex).toString())
    }

    /** The connection of the player on [side] to the game in [room]. */
    private fun connection(room: Room, side: Side) = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response): Unit = synchronized(seats) {
            room.socket = webSocket
            webSocket.send(
                JSONObject("""{"type":"hello","joined":true,"opponent":true,"names":{"WHITE":"Ada","BLACK":"Bo"}}""")
                    .put("events", JSONArray(room.events)).toString(),
            )
        }

        override fun onMessage(webSocket: WebSocket, text: String): Unit = synchronized(seats) {
            val message = JSONObject(text)
            if (message.getInt("index") != room.events.size) return
            val loss = toLose
            if (loss != Loss.EVENT) keep(room, side, message.getString("event"), echo = loss == null)
            if (loss != null) {
                webSocket.drop()
                toLose = null
            }
        }
    }

    private fun answer(request: RecordedRequest): MockResponse = synchronized(seats) {
        val path = request.url.encodedPath
        val rules = """"variant":"${variant.name}","limit":2""" + modes.joinToString("") { ""","${it.key}":true""" }
        when {
            request.method == "POST" -> {
                val body = JSONObject(request.body?.utf8().orEmpty())
                posts += path to body
                if (!path.endsWith("/join")) {
                    // KJHGFEDCBA, and then another for every game.
                    val before = posts.count { !it.first.endsWith("/join") } - 1
                    val code = "KJHGFEDCB" + Ticket.CODE_ALPHABET.let { it[(it.indexOf('A') + before) % it.length] }
                    return MockResponse(body = """{"code":"$code","token":"host","side":"WHITE",$rules}""")
                }
                val key = body.optString(RelayKeyRule.field).takeIf(RelayKeyRule::takes).orEmpty()
                val taken = seats.getOrPut(path) { key }
                when {
                    answersToLose > 0 -> {
                        answersToLose--
                        MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
                    }
                    taken != key || (key.isEmpty() && posts.count { it.first == path } > 1) -> MockResponse(code = 409, body = """{"error":"Full"}""")
                    else -> MockResponse(body = """{"code":"${path.split('/')[3]}","token":"guest","side":"BLACK",$rules}""")
                }
            }
            path.endsWith("/socket") -> {
                val side = if (request.headers["Authorization"] == "Bearer guest") Side.BLACK else Side.WHITE
                MockResponse.Builder().webSocketUpgrade(connection(room(path.split('/')[3]), side)).build()
            }
            else -> MockResponse(body = """{"hostName":"Ada","side":"WHITE",$rules,"full":${"$path/join" in seats}}""")
        }
    }

    override fun close() = server.close()

    private companion object {
        /** How a WebSocket says its server is going away. */
        const val GOING_AWAY = 1001
    }
}

/** A random legal turn in this position that leans toward captures, travel and, with the Quantum rule, splits; or null if none was found. */
internal fun GameState.randomTurn(random: Random): List<Move>? {
    repeat(30) {
        var state = this
        while (!state.canSubmit && state.turnMoves.size < 8) state = state.apply(state.randomMove(random) ?: break)
        if (state.canSubmit && !state.isInCheck(sideToMove)) return state.turnMoves
    }
    return (TurnSearch(2_000).findLegalTurn(this) as? TurnSearchResult.Found)?.result?.turnMoves
}

/** A move on one of the boards that still have to be played. */
private fun GameState.randomMove(random: Random): Move? {
    val board = timelines.getValue(mandatoryTimelines.randomOrNull(random) ?: return null)
    val pieces = board.last.pieces().filter { it.second.side == sideToMove }.map { Pos(board.index, board.end, it.first.x, it.first.y) }
    val moves = pieces.flatMap(::legalMovesFrom)
    if (random.nextInt(4) == 0) {
        val (from, squares) = pieces.map { it to splitsFrom(it) }.filter { it.second.isNotEmpty() }.randomOrNull(random) ?: (null to emptyList())
        if (from != null) return squares.shuffled(random).let { splitMove(from, it[0], it[1]) }
    }
    val captures = moves.filter { capturedBy(it) != null }
    val journeys = moves.filter { !it.isSpatial }
    return when (random.nextInt(6)) {
        in 0..2 -> captures.randomOrNull(random)
        3 -> journeys.randomOrNull(random)
        else -> null
    } ?: moves.randomOrNull(random)
}

/** The event a friend's app sends for a turn of [moves], if it doesn't say how the turn ended. */
internal fun turnEvent(moves: List<Move>) = OnlineEvent.Turn(
    moves.map { it.from to it.to }, Outcome.Ongoing, undecided = false,
    splits = moves.withIndex().mapNotNull { (i, move) -> move.split?.let { i to it } }.toMap(),
)

/** This game after an [event] the relay has kept, or null if that breaks the rules. */
internal fun GameSession.after(event: JSONObject): GameSession? = OnlineEvent.decode(event.getString("event"))
    ?.let { applyEvent(it, Side.valueOf(event.getString("side")), event.optString("roll").toULongOrNull(16)?.toLong()) }

/** Plays [moves] on the board, tapping as the player would. */
internal fun GameViewModel.tapTurn(moves: List<Move>) {
    for (move in moves) {
        tap(move.from)
        val split = move.split
        if (split != null) toggleSplit()
        tap(move.to)
        if (split != null) tap(move.from.copy(x = split.x, y = split.y))
    }
}

/** The puzzle "Crossing over", as a model would write it. */
internal const val PUZZLE_DRAFT = """TITLE: Crossing over
HINT: One move can play two boards.
WHITE: Kg1, Ne3, Pg2, Ph2
BLACK: Kh8, Rb8, Rg8, Pg7, Ph7
HISTORY:
e3f5
b8b7
f5e3
L0 T2 b7 > L0 T1 b7
L-1 g1f1
L-1 b7c7
SOLUTION:
L-1 T3 f5 > L0 T3 f7"""

private class FakeValues(private val map: MutableMap<String, Any?>) : KeyValues {
    override fun getString(key: String): String? = map[key] as? String
    override fun getInt(key: String, default: Int): Int = map[key] as? Int ?: default
    override fun getBoolean(key: String, default: Boolean): Boolean = map[key] as? Boolean ?: default
    override fun getStringSet(key: String): Set<String> = (map[key] as? Set<*>)?.filterIsInstance<String>()?.toSet().orEmpty()
    override fun contains(key: String): Boolean = key in map
    override fun edit(change: MutableMap<String, Any?>.() -> Unit) {
        for ((key, value) in buildMap(change)) if (value == null) map.remove(key) else map[key] = value
    }
}

/** Games for a test, stopped at its end: one still saving would get in the way of deleting the test's folder. */
internal class Games {
    private val opened = mutableListOf<GameViewModel>()

    fun open(platform: Platform) = GameViewModel(platform).also(opened::add)

    fun close() = runBlocking {
        opened.forEach { it.viewModelScope.cancel() }
        opened.forEach { it.finishSaving() }
    }
}
