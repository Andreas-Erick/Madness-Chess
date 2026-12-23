package com.andreaserick.multiversechess.engine

import kotlin.test.Test
import kotlin.test.assertEquals

class MadnessTest {
    @Test
    fun `each mode added to a game makes it one madder`() {
        assertEquals(1, GameMode().madness)
        assertEquals(2, GameMode(inferno = true).madness)
        assertEquals(2, GameMode(quantum = true).madness)
        assertEquals(GameMode.MAX_MADNESS, GameMode(inferno = true, quantum = true).madness)
    }

    @Test
    fun `who plays and with which pieces doesn't change the madness`() {
        assertEquals(1, GameMode(computerSide = Side.BLACK, variant = Variant.UNICORNS, timelineLimit = 3, aiOpponent = true).madness)
    }
}
