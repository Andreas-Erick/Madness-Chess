package com.andreaserick.multiversechess.engine

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

class MoveTextTest {
    @Test
    fun `a move can be written in several ways`() {
        val start = GameState.initial()
        val moves = listOf("e2e4", "e4", "L0 e2e4").map { assertIs<ReadMove.Ok>(MoveText.read(start, it), it) }
        for (read in moves) {
            assertEquals(Pos.of(0, 0, "e2") to Pos.of(0, 0, "e4"), read.move.from to read.move.to)
            assertEquals(listOf(read.move), read.state.turnMoves)
        }
    }

    @Test
    fun `an illegal move's problem doesn't say where the piece can go`() {
        val wrong = assertIs<ReadMove.Wrong>(MoveText.read(GameState.initial(), "g1g3"))
        assertEquals("'g1g3' isn't legal.", wrong.problem)
        assertContains(wrong.detail, "f3")
    }

    @Test
    fun `an ambiguous move's problem doesn't say which moves it could be`() {
        val state = PuzzleSetup().apply {
            board("....k...", "........", "........", "........", "........", ".....N..", "........", ".N..K...")
        }.state
        val wrong = assertIs<ReadMove.Wrong>(MoveText.read(state, "Nd2"))
        for (square in listOf("b1", "f3")) {
            assertFalse(square in wrong.problem, wrong.problem)
            assertContains(wrong.detail, square)
        }
    }
}
