package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.PuzzleSolver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class PuzzleSetTest {
    private companion object {
        /** Made once: finding puzzles takes a while. */
        val set = PuzzleSet.generate(seed = 7, perGroup = 1, threads = 4)
    }

    @Test
    fun `the same seed gives the same set, however many threads make it`() {
        assertEquals(set.hash, PuzzleSet.generate(seed = 7, perGroup = 1, threads = 1).hash)
        assertNotEquals(set.hash, PuzzleSet(7, set.puzzles - Group.ONE_BOARD).hash)
    }

    @Test
    fun `it survives saving, with either kind of line ending`() {
        assertEquals(set.hash, PuzzleSet.decode(set.encode()).hash)
        assertEquals(set.hash, PuzzleSet.decode(set.encode().replace("\n", "\r\n")).hash)
        assertEquals(7, PuzzleSet.decode(set.encode()).seed)
    }

    @Test
    fun `a damaged set is refused`() {
        assertFailsWith<IllegalArgumentException> { PuzzleSet.decode("hello") }
        assertFailsWith<IllegalArgumentException> { PuzzleSet.decode(set.encode().replaceFirst("solution ", "solution x")) }
    }

    @Test
    fun `each puzzle is in the group its mates say`() {
        assertEquals(Group.entries.toSet(), set.puzzles.keys)
        for ((group, puzzles) in set.puzzles) for (puzzle in puzzles) {
            val start = puzzle.start()
            val allTravel = PuzzleSolver.mates(start).all { mate -> mate.any { !it.isSpatial } }
            when (group) {
                Group.ONE_BOARD -> assertEquals(1 to false, start.timelines.size to allTravel)
                Group.THROUGH_TIME -> assertEquals(1 to true, start.timelines.size to allTravel)
                Group.SEVERAL_TIMELINES -> assertEquals(true, start.timelines.size > 1)
            }
        }
    }
}
