package com.andreaserick.multiversechess

import com.andreaserick.multiversechess.engine.Mode
import com.andreaserick.multiversechess.engine.Side
import com.andreaserick.multiversechess.engine.Variant
import com.andreaserick.multiversechess.online.Ticket
import kotlin.test.Test
import kotlin.test.assertEquals
import org.json.JSONObject

class OnlineTicketTest {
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

    private fun subsets(): List<Set<Mode>> =
        Mode.entries.fold(listOf(emptySet())) { sets, mode -> sets + sets.map { it + mode } }
}
