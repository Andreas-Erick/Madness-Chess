package com.andreaserick.multiversechess.engine

import kotlin.test.Test
import kotlin.test.assertEquals

class MadnessTest {
    @Test
    fun `each mode added to a game makes it one madder`() {
        assertEquals(1, GameMode().madness)
        assertEquals(2, GameMode(modes = setOf(Mode.INFERNO)).madness)
        assertEquals(2, GameMode(modes = setOf(Mode.QUANTUM)).madness)
        assertEquals(2, GameMode(modes = setOf(Mode.POSSESSION)).madness)
        assertEquals(3, GameMode(modes = setOf(Mode.INFERNO, Mode.QUANTUM)).madness)
        assertEquals(4, GameMode(modes = setOf(Mode.INFERNO, Mode.QUANTUM, Mode.POSSESSION)).madness)
        assertEquals(9, GameMode(modes = Mode.entries.toSet()).madness)
        assertEquals(9, GameMode.MAX_MADNESS)
    }

    /** The keys name the modes in saved games and tickets, and to the relay: they mustn't change. */
    @Test
    fun `each mode keeps its key`() {
        assertEquals(listOf("inferno", "quantum"), Mode.entries.map { it.key }.take(2))
        assertEquals("possession", Mode.POSSESSION.key)
        assertEquals("looking_glass", Mode.LOOKING_GLASS.key)
        assertEquals("crumbling", Mode.CRUMBLING.key)
        assertEquals("treachery", Mode.TREACHERY.key)
        assertEquals("paradox", Mode.PARADOX.key)
        assertEquals("amnesia", Mode.AMNESIA.key)
    }

    @Test
    fun `who plays and with which pieces doesn't change the madness`() {
        assertEquals(1, GameMode(computerSide = Side.BLACK, variant = Variant.UNICORNS, timelineLimit = 3, aiOpponent = true).madness)
    }
}
