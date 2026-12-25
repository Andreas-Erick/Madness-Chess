package com.andreaserick.multiversechess

import com.andreaserick.multiversechess.engine.Side
import com.andreaserick.multiversechess.engine.Variant
import com.andreaserick.multiversechess.online.Ticket
import kotlin.test.Test
import kotlin.test.assertEquals

class OnlineTicketTest {
    /** A game reopened under other rules than it was started with would refuse the friend's moves. */
    @Test
    fun `an online game is reopened with the rules it was started with`() {
        for (inferno in listOf(false, true)) for (quantum in listOf(false, true)) {
            val ticket = Ticket(
                code = "2FHZJSHSF6", token = "token", side = Side.BLACK, variant = Variant.STANDARD, timelineLimit = 4,
                opponentName = "Bo", inferno = inferno, quantum = quantum,
            )
            val reopened = Ticket.decode(ticket.encode())
            assertEquals(ticket, reopened)
            assertEquals(quantum, reopened?.mode?.quantum)
            assertEquals(inferno, reopened?.mode?.inferno)
        }
    }
}
