package com.andreaserick.multiversechess

import com.andreaserick.multiversechess.engine.Mode
import com.andreaserick.multiversechess.engine.Side
import com.andreaserick.multiversechess.engine.Variant
import com.andreaserick.multiversechess.online.RelayException
import com.andreaserick.multiversechess.online.Ticket
import com.andreaserick.multiversechess.online.requireModes
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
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

    private fun subsets(): List<Set<Mode>> =
        Mode.entries.fold(listOf(emptySet())) { sets, mode -> sets + sets.map { it + mode } }
}
