package com.andreaserick.multiversechess

import com.andreaserick.multiversechess.engine.GameMode
import com.andreaserick.multiversechess.engine.GameSession
import com.andreaserick.multiversechess.engine.Mode
import com.andreaserick.multiversechess.engine.OnlineEvent
import com.andreaserick.multiversechess.engine.Outcome
import com.andreaserick.multiversechess.engine.PieceType
import com.andreaserick.multiversechess.engine.Pos
import com.andreaserick.multiversechess.engine.Side
import com.andreaserick.multiversechess.engine.Soul
import com.andreaserick.multiversechess.engine.Variant
import com.andreaserick.multiversechess.engine.WaitingSoul
import com.andreaserick.multiversechess.online.RelayException
import com.andreaserick.multiversechess.online.Ticket
import com.andreaserick.multiversechess.online.requireModes
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher as RelayDispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.io.TempDir

class OnlineTicketTest {
    @TempDir
    lateinit var dir: File
    private val games = Games()

    @AfterTest
    fun close() = games.close()

    /** A game reopened under other rules than it was started with would refuse the friend's moves. */
    @Test
    fun `an online game is reopened with the rules it was started with`() {
        for (modes in subsets()) {
            val inferno = Mode.INFERNO in modes
            val quantum = Mode.QUANTUM in modes
            val ticket = Ticket(
                code = "2FHZJSHSF6", token = "token", side = Side.BLACK, variant = Variant.STANDARD, timelineLimit = 4,
                opponentName = "Bo", modes = modes,
            )
            val reopened = Ticket.decode(ticket.encode())
            assertEquals(ticket, reopened)
            assertEquals(quantum, reopened?.mode?.quantum)
            assertEquals(inferno, reopened?.mode?.inferno)
            assertEquals(modes, reopened?.mode?.modes)
        }
    }

    /** Tickets kept by an earlier version don't name the modes added since. */
    @Test
    fun `a ticket that doesn't name a mode is for a game without it`() {
        val all = Ticket("2FHZJSHSF6", "token", Side.BLACK, Variant.STANDARD, timelineLimit = 4, modes = Mode.entries.toSet())
        for (mode in Mode.entries) {
            val json = JSONObject(all.encode()).apply { remove(mode.key) }
            assertEquals(all.modes - mode, Ticket.decode(json.toString())?.modes)
        }
    }

    @Test
    fun `a relay has to know every mode of a game`() {
        val refused = assertFailsWith<RelayException> { requireModes(setOf(Mode.INFERNO, Mode.POSSESSION), known = setOf(Mode.INFERNO)) }
        assertEquals(RelayException.RULE_UNKNOWN, refused.status)
        assertEquals(setOf(Mode.POSSESSION), refused.unknown)
        for (modes in subsets()) requireModes(modes, known = modes)
    }

    /** It leaves out what it doesn't know, and would start an ordinary game. */
    @Test
    fun `a relay too old for a mode starts no game, and the player is told which`() = runBlocking {
        withContext(Dispatchers.Main) {
            MockWebServer().use { relay ->
                relay.enqueue(MockResponse(body = """{"code":"ABCDEFGHJK","token":"t","side":"WHITE","variant":"STANDARD","limit":2,"inferno":true,"quantum":true}"""))
                relay.start()
                val game = games.open(FakePlatform(dir, relay.url("/").toString().trimEnd('/')))
                game.inviteFriend(Variant.STANDARD, 2, Side.WHITE, "Bo", Mode.entries.toSet())
                withTimeout(10_000) { while (game.connecting?.error == null) delay(10) }
                assertEquals("The game server doesn't know Possession yet. Switch it off to play a friend.", game.connecting?.error)
                assertNull(game.session)
                assertNull(game.online)
                assertNull(game.resumableOnline)
            }
        }
    }

    /** An online game as its events are made: each turn is played here as pass and play. */
    private class Played(modes: Set<Mode>) {
        var game = GameSession(GameMode(timelineLimit = 2, modes = modes))
        val events = mutableListOf<JSONObject>()

        fun turn(from: String, to: String) = apply {
            val side = game.state.sideToMove
            val t = game.state.present
            game = game.tap(Pos.of(0, t, from)).tap(Pos.of(0, t, to)).submit()
            assertEquals(side.opponent, game.state.sideToMove, "$from $to")
            add(side, OnlineEvent.Turn(game.lastTurn.map { it.from to it.to }, Outcome.Ongoing, undecided = false))
        }

        fun free(index: Int) = apply {
            game = assertNotNull(game.free(index))
            add(game.state.sideToMove, OnlineEvent.Free(index, assertNotNull(game.returned)))
        }

        private fun add(side: Side, event: OnlineEvent) {
            events += JSONObject().put("side", side.name).put("event", OnlineEvent.encode(event))
        }
    }

    /** A relay with a game of [events], in which White's player has a seat; it passes on what they send, kept in [received]. */
    private inner class Relay(modes: Set<Mode>, private val events: List<JSONObject>) : AutoCloseable {
        private val server = MockWebServer()
        val received = CopyOnWriteArrayList<JSONObject>()

        @Volatile
        private var socket: WebSocket? = null
        val platform: FakePlatform

        init {
            server.enqueue(MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    socket = webSocket
                    webSocket.send(
                        JSONObject("""{"type":"hello","joined":true,"opponent":true,"names":{"WHITE":"A","BLACK":"B"}}""")
                            .put("events", JSONArray(events)).toString(),
                    )
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val event = JSONObject(text)
                    received += event
                    webSocket.send(event.put("side", "WHITE").toString())
                }
            }).build())
            server.start()
            platform = FakePlatform(dir, server.url("/").toString().trimEnd('/'))
            val ticket = Ticket("ABCDEFGHJK", "t", Side.WHITE, Variant.STANDARD, timelineLimit = 2, modes = modes)
            platform.values("online").edit { put("game", ticket.encode()) }
        }

        /** Passes on the friend's [event], the game's event number [index]. */
        fun pass(index: Int, event: JSONObject) {
            assertNotNull(socket).send(JSONObject(event.toString()).put("type", "event").put("index", index).toString())
        }

        override fun close() = server.close()
    }

    private fun onMain(action: suspend () -> Unit) = runBlocking { withContext(Dispatchers.Main) { withTimeout(20_000) { action() } } }

    private suspend fun until(condition: () -> Boolean) {
        while (!condition()) delay(10)
    }

    /** White has lost a knight, which takes two trials, and it's White's turn; [then] says what follows. */
    private fun knightTaken(then: Played.() -> Unit) =
        Played(setOf(Mode.INFERNO)).turn("b1", "c3").turn("d7", "d5").turn("c3", "e4").turn("d5", "e4").apply(then)

    @Test
    fun `trials passed are still there after rejoining, beside a piece that has returned`() = onMain {
        val played = knightTaken { free(0).turn("g1", "f3").turn("e4", "f3").turn("e2", "f3").turn("a7", "a6") }
        assertEquals(3, played.game.souls.size)
        Relay(setOf(Mode.INFERNO), played.events).use { relay ->
            relay.platform.values("online").edit { put("trials:ABCDEFGHJK", "0 2\n1 1") }
            val game = games.open(relay.platform)
            game.continueOnline()
            until { game.online?.connected == true && game.session!!.souls.size == 3 }
            assertEquals(listOf(WaitingSoul(1, Soul(PieceType.KNIGHT, Side.WHITE), solved = 1)), game.hellSouls())
            assertEquals(false, game.online?.sending)
        }
    }

    @Test
    fun `a piece won back before leaving returns after rejoining`() = onMain {
        // Turns were played since, so the replay passes a position the piece could have returned to.
        val played = knightTaken { turn("a2", "a3").turn("a7", "a6") }
        Relay(setOf(Mode.INFERNO), played.events).use { relay ->
            relay.platform.values("online").edit { put("trials:ABCDEFGHJK", "0 2") }
            val game = games.open(relay.platform)
            game.continueOnline()
            until { game.session?.souls?.singleOrNull()?.freed == true }
            val sent = relay.received.single()
            assertEquals(played.events.size, sent.getInt("index"))
            assertEquals(OnlineEvent.encode(OnlineEvent.Free(0, assertNotNull(game.session!!.returned))), sent.getString("event"))
        }
    }

    @Test
    fun `a puzzle still being designed doesn't take the place of an online game`() = onMain {
        val played = Played(emptySet()).turn("e2", "e4")
        val answer = CountDownLatch(1)
        MockWebServer().use { model ->
            model.dispatcher = object : RelayDispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    answer.await(20, TimeUnit.SECONDS)
                    val message = JSONObject().put("content", DRAFT)
                    return MockResponse(body = JSONObject().put("choices", JSONArray().put(JSONObject().put("message", message))).toString())
                }
            }
            model.start()
            Relay(emptySet(), played.events).use { relay ->
                relay.platform.values("ai").edit {
                    put("provider", "SERVER")
                    put("server_url", model.url("/").toString())
                    put("server_model", "m")
                }
                val game = games.open(relay.platform)
                game.openPuzzles()
                game.designPuzzle(null)
                until { model.requestCount == 1 }
                game.joinFriend("ABCDEFGHJK")
                until { game.online?.connected == true && game.session!!.log.size == 1 }
                answer.countDown()
                until { game.designing == null }

                relay.pass(1, played.turn("e7", "e5").events.last())
                until { game.session?.log?.size != 1 }
                assertEquals(played.game.log, game.session?.log)
                assertNull(game.online?.problem)
                assertEquals("ABCDEFGHJK", game.resumableOnline?.code)
            }
        }
    }

    private fun subsets(): List<Set<Mode>> =
        Mode.entries.fold(listOf(emptySet())) { sets, mode -> sets + sets.map { it + mode } }

    private companion object {
        /** The puzzle "Crossing over", as a model would write it. */
        const val DRAFT = """TITLE: Crossing over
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
    }
}
