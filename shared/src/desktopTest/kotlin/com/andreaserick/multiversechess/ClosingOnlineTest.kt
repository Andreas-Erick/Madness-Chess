package com.andreaserick.multiversechess

import com.andreaserick.multiversechess.engine.Pos
import com.andreaserick.multiversechess.engine.Side
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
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
import org.json.JSONObject
import org.junit.jupiter.api.io.TempDir

/** Closing or leaving an online game, whose turns are kept by the relay and not on the device. */
class ClosingOnlineTest {
    @TempDir
    lateinit var dir: File
    private val games = Games()
    private val relay = MockWebServer()
    private val received = CopyOnWriteArrayList<JSONObject>()

    @AfterTest
    fun close() {
        games.close()
        relay.close()
    }

    /** A game online in which White has just ended the first turn; the relay passes turns on only if it [answers]. */
    private suspend fun gameWithTurnEnded(answers: Boolean): GameViewModel {
        relay.enqueue(MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send("""{"type":"hello","events":[],"joined":true,"opponent":true,"names":{"WHITE":"A","BLACK":"B"}}""")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val event = JSONObject(text)
                received += event
                if (answers) webSocket.send(event.put("side", "WHITE").toString())
            }
        }).build())
        relay.start()
        val platform = FakePlatform(dir, relay.url("/").toString().trimEnd('/'))
        platform.values("online").edit {
            put("game", """{"code":"ABCDEFGHJK","token":"t","side":"WHITE","variant":"STANDARD","limit":2,"opponent":"B"}""")
        }
        val game = games.open(platform)
        game.continueOnline()
        withTimeout(10_000) { while (game.online?.connected != true) delay(10) }
        val present = game.session!!.state.present
        game.tap(Pos.of(0, present, "e2"))
        game.tap(Pos.of(0, present, "e4"))
        game.submit()
        return game
    }

    private fun onMain(action: suspend () -> Unit) = runBlocking { withContext(Dispatchers.Main) { action() } }

    @Test
    fun `a turn ended just before closing still reaches the friend`() = onMain {
        val game = gameWithTurnEnded(answers = true)
        game.finishSaving()
        assertEquals(listOf(0), received.map { it.getInt("index") })
        assertEquals(false, game.online?.sending)
    }

    @Test
    fun `a turn ended just before going back to the menu still reaches the friend`() = onMain {
        val game = gameWithTurnEnded(answers = true)
        game.back()
        withTimeout(8_000) { while (game.online != null) delay(10) }
        assertEquals(listOf(0), received.map { it.getInt("index") })
        assertEquals(null, game.session)
    }

    @Test
    fun `going back twice doesn't wait for the relay`() = onMain {
        val game = gameWithTurnEnded(answers = false)
        game.back()
        game.back()
        assertEquals(null, game.online)
        assertEquals(null, game.session)
    }

    @Test
    fun `an invitation declined while a turn is on its way leaves the turn and the game`() = onMain {
        val game = gameWithTurnEnded(answers = true)
        game.joinFriend("KJHGFEDCBA")
        game.back()
        assertEquals(null, game.connecting)
        withTimeout(8_000) { while (game.session!!.state.sideToMove == Side.WHITE) delay(10) }
        assertEquals(listOf(0), received.map { it.getInt("index") })
        assertEquals(true, game.online?.connected)
    }

    @Test
    fun `an invitation opened while the game waits to be left stays open`() = onMain {
        val game = gameWithTurnEnded(answers = true)
        game.back()
        game.joinFriend("KJHGFEDCBA")
        withTimeout(8_000) { while (game.online != null) delay(10) }
        assertEquals(null, game.session)
        assertEquals("Looking up game KJHGF-EDCBA…", game.connecting?.title)
    }

    @Test
    fun `the app closes even if the relay doesn't answer`() = onMain {
        val game = gameWithTurnEnded(answers = false)
        val started = System.nanoTime()
        game.finishSaving()
        assertTrue((System.nanoTime() - started) / 1_000_000 < 8_000)
        // The test itself needn't wait for it again.
        game.back()
        game.back()
    }
}
