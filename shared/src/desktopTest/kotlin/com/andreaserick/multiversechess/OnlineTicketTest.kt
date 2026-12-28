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
import com.andreaserick.multiversechess.online.JoinKeys
import com.andreaserick.multiversechess.online.RelayException
import com.andreaserick.multiversechess.online.Ticket
import com.andreaserick.multiversechess.online.requireModes
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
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
                assertEquals("The game server doesn't know Possession, Looking Glass, the Crumbling, Treachery, Paradox and Amnesia yet. Switch them off to play a friend.", game.connecting?.error)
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
    private inner class Relay(modes: Set<Mode>, private val events: List<JSONObject>, deviceModel: FakeDeviceModel? = null) : AutoCloseable {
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
            platform = FakePlatform(dir, server.url("/").toString().trimEnd('/'), deviceModel)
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

    /** They'd be kept for good: the game was forgotten with the trials for it, and no other game has its code. */
    @Test
    fun `a trial checked only after the game is over isn't kept`() = onMain {
        val played = knightTaken { }
        Relay(setOf(Mode.INFERNO), played.events).use { relay ->
            val game = games.open(relay.platform)
            game.continueOnline()
            until { game.online?.connected == true && game.session!!.souls.isNotEmpty() }
            game.enterHell()
            for ((from, to) in game.trial!!.mode.puzzle!!.solution) {
                game.trialTap(from)
                game.trialTap(to)
            }
            val over = OnlineEvent.End(Outcome.Resignation(Side.WHITE))
            relay.pass(played.events.size, JSONObject().put("side", "BLACK").put("event", OnlineEvent.encode(over)))
            until { game.session!!.outcome != Outcome.Ongoing }
            game.submitTrial()
            until { !game.trialChecking }
            assertTrue(game.trial!!.outcome is Outcome.Checkmate)
            assertEquals(emptyMap(), relay.platform.stored["online"].orEmpty().toMap())
        }
    }

    @Test
    fun `a puzzle still being designed doesn't take the place of an online game`() = onMain {
        val played = Played(emptySet()).turn("e2", "e4")
        val model = FakeDeviceModel()
        Relay(emptySet(), played.events, model).use { relay ->
            model.chosenOn(relay.platform)
            val game = games.open(relay.platform)
            game.finishSaving()
            game.openPuzzles()
            val design = game.jobOf { designPuzzle(null) }
            until { model.asked.size == 1 }
            game.joinFriend("ABCDEFGHJK")
            until { game.online?.connected == true && game.session!!.log.size == 1 }
            assertNull(game.designing)

            // The model answers all the same, and nothing comes of it.
            model.asked.single().complete(PUZZLE_DRAFT)
            until { design.isCompleted }
            assertEquals(played.game.log, game.session?.log)
            assertEquals(emptyList(), game.generatedPuzzles)
            game.finishSaving()
            assertFalse(File(dir, "puzzles.txt").exists())
            until { model.releases == 1 }

            relay.pass(1, played.turn("e7", "e5").events.last())
            until { game.session?.log?.size != 1 }
            assertEquals(played.game.log, game.session?.log)
            assertNull(game.online?.problem)
            assertEquals("ABCDEFGHJK", game.resumableOnline?.code)
        }
    }

    /** Opens the invitation to [code] and joins as Bo, once it's there. */
    private suspend fun GameViewModel.acceptInvitationTo(code: String) {
        joinFriend(code)
        until { invitation != null }
        acceptInvitation("Bo")
        until { connecting?.error != null || online?.connected == true }
    }

    /** What this device keeps for online games, as text. */
    private fun FakePlatform.keptOnline() = stored["online"].orEmpty().toString()

    /** It took the friend's seat for good: the relay had given it out, and told everyone after that the game was full. */
    @Test
    fun `a seat whose answer was lost is still there after the app is opened again`() = onMain {
        InvitingRelay().use { relay ->
            // However often the connection itself asks again.
            relay.answersToLose = 100
            val platform = FakePlatform(dir, relay.url)
            val game = games.open(platform)
            game.acceptInvitationTo("ABCDEFGHJK")
            assertEquals("Couldn't reach the server. Check your internet connection.", game.connecting?.error)
            assertNull(game.resumableOnline)

            relay.answersToLose = 0
            val reopened = games.open(platform)
            reopened.acceptInvitationTo("ABCDEFGHJK")
            assertNull(reopened.connecting?.error)
            assertEquals("guest", reopened.resumableOnline?.token)
            assertEquals(Side.BLACK, reopened.online?.ticket?.side)

            val key = relay.posts.map { it.second.getString("key") }.distinct().single()
            assertTrue(RelayKeyRule.takes(key), key)
            assertFalse(key in platform.keptOnline(), "kept after the seat was taken")
            assertFalse(key in assertNotNull(reopened.online).link)
        }
    }

    /** OkHttp does so by itself when a connection it had open turns out to be gone. */
    @Test
    fun `a join the connection sends twice gets the seat`() = onMain {
        InvitingRelay().use { relay ->
            relay.answersToLose = 1
            val game = games.open(FakePlatform(dir, relay.url))
            game.acceptInvitationTo("ABCDEFGHJK")
            assertEquals(2, relay.posts.size)
            assertNull(game.connecting?.error)
            assertEquals("guest", game.resumableOnline?.token)
        }
    }

    @Test
    fun `trying again after a lost answer gets the seat`() = onMain {
        InvitingRelay().use { relay ->
            relay.answersToLose = 100
            val game = games.open(FakePlatform(dir, relay.url))
            game.acceptInvitationTo("ABCDEFGHJK")
            relay.answersToLose = 0
            game.retryConnecting()
            until { game.online?.connected == true }
            assertEquals(1, relay.posts.map { it.second.getString("key") }.distinct().size)
        }
    }

    @Test
    fun `a game someone else joined first is full, and its key is dropped`() = onMain {
        InvitingRelay().use { relay ->
            val platform = FakePlatform(dir, relay.url)
            val game = games.open(platform)
            game.joinFriend("ABCDEFGHJK")
            until { game.invitation != null }
            relay.fill("ABCDEFGHJK")
            game.acceptInvitation("Bo")
            until { game.connecting?.error != null }
            assertEquals("This game already has two players.", game.connecting?.error)
            assertFalse(relay.posts.single().second.getString("key") in platform.keptOnline())

            // From now on that's clear without joining.
            game.back()
            game.joinFriend("ABCDEFGHJK")
            until { game.connecting?.error != null }
            assertEquals("This game already has two players.", game.connecting?.error)
            assertEquals(1, relay.posts.size)
        }
    }

    @Test
    fun `keys for games never joined don't pile up`() = onMain {
        InvitingRelay().use { relay ->
            relay.answersToLose = 1_000
            val platform = FakePlatform(dir, relay.url)
            val game = games.open(platform)
            val codes = "ABCDEFGHJKMN".map { "ABCDEFGHJ$it" }
            for (code in codes) {
                game.acceptInvitationTo(code)
                game.back()
            }
            val keys = relay.posts.map { it.first to it.second.getString("key") }.distinct()
            assertEquals(codes.size, keys.map { it.second }.distinct().size)
            // The last ones asked for are the ones still wanted.
            assertEquals(codes.takeLast(8).map { "/api/rooms/$it/join" }, keys.filter { it.second in platform.keptOnline() }.map { it.first })
        }
    }

    @Test
    fun `a key still being used isn't pushed out by newer ones`() {
        val keys = JoinKeys(FakePlatform(dir).values("online"))
        val retried = keys.of("ABCDEFGHJK")
        val newer = "23456789".map { "ABCDEFGHJ$it" }
        for (code in newer) {
            keys.of(code)
            assertEquals(retried, keys.of("ABCDEFGHJK"))
        }
        assertTrue("ABCDEFGHJK" in keys)
        assertEquals(newer.drop(1), newer.filter { it in keys })
    }

    @Test
    fun `a game replaced by another takes its trials with it`() = onMain {
        InvitingRelay().use { relay ->
            val platform = FakePlatform(dir, relay.url)
            platform.values("online").edit {
                put("game", Ticket("23456789AB", "t", Side.WHITE, Variant.STANDARD, timelineLimit = 2, modes = setOf(Mode.INFERNO)).encode())
                put("trials:23456789AB", "0 1")
                put("trials:ABCDEFGHJK", "0 2")
            }
            val game = games.open(platform)
            game.continueOnline()
            until { game.online?.connected == true }
            assertEquals("0 1", platform.values("online").getString("trials:23456789AB"))

            game.acceptInvitationTo("ABCDEFGHJK")
            until { game.resumableOnline?.code == "ABCDEFGHJK" }
            assertNull(platform.values("online").getString("trials:23456789AB"))
            assertEquals("0 2", platform.values("online").getString("trials:ABCDEFGHJK"))
        }
    }

    private fun subsets(): List<Set<Mode>> =
        Mode.entries.fold(listOf(emptySet())) { sets, mode -> sets + sets.map { it + mode } }
}
