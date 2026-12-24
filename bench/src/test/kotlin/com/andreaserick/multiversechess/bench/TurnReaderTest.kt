package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.GameState
import com.andreaserick.multiversechess.engine.PuzzleSetup
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

class TurnReaderTest {
    private val start = GameState.initial()

    private fun legal(state: GameState, reply: String): List<String> =
        assertIs<ReadTurn.Legal>(TurnReader.read(state, reply), reply).state.turnMoves.map { "${it.from.square}${it.to.square}" }

    private fun problem(state: GameState, reply: String): String = assertIs<ReadTurn.Wrong>(TurnReader.read(state, reply), reply).problem

    @Test
    fun `only the last TURN line counts`() {
        assertEquals(listOf("d2d4"), legal(start, "I could try\nTURN: e2e4\nbut no.\n\nTURN: d2d4"))
    }

    @Test
    fun `the TURN line may be decorated`() {
        for (reply in listOf("**TURN:** e2e4", "**TURN: e2e4**", "`TURN: e2e4`", "turn: e2e4.", "TURN:\ne2e4", "## TURN: `e2e4`")) {
            assertEquals(listOf("e2e4"), legal(start, reply), reply)
        }
    }

    @Test
    fun `a reply without a TURN line can't be read`() {
        assertContains(problem(start, "I play e2e4."), "TURN:")
        assertContains(problem(start, "TURN:"), "TURN:")
    }

    @Test
    fun `an illegal move is named, without a legal one`() {
        val problem = problem(start, "TURN: g1g3")
        assertContains(problem, "'g1g3' isn't legal")
        assertFalse("f3" in problem || "h3" in problem, problem)
    }

    /** Black has to move on both timelines. */
    private val twoBoards = played(played(twoTimelines(), "L+1 a7a6").submit(), "L+1 a2a3").submit()

    @Test
    fun `every board in the present must be played`() {
        assertContains(problem(twoBoards, "TURN: L+1 b7b6"), "L0 still needs a move")
    }

    @Test
    fun `a king can't be left capturable`() {
        val state = PuzzleSetup().apply {
            board("....r..k", "........", "........", "........", "........", "........", "....R...", "....K...")
        }.state
        assertContains(problem(state, "TURN: e2a2"), "king")
        assertEquals(listOf("e2e8"), legal(state, "TURN: e2e8"))
    }

    @Test
    fun `moves are played in the order given`() {
        assertEquals(listOf("b7b6", "a7a6"), legal(twoBoards, "TURN: L+1 b7b6, L0 a7a6"))
        assertEquals(listOf("a7a6", "b7b6"), legal(twoBoards, "TURN: L0 a7a6; L+1 b7b6"))
    }

    @Test
    fun `a clear answer isn't refused for how it's dressed`() {
        val replies = listOf(
            "TURN:\n```\ne2e4\n```", "TURN:\n\n```text\ne2e4\n```", "TURN: [e2e4]", "TURN: \"e2e4\"", "TURN: “e2e4”", "TURN: E2E4",
            "TURN: L0 e2e4 (king's pawn, to open)",
        )
        for (reply in replies) assertEquals(listOf("e2e4"), legal(start, reply), reply)
        assertEquals(listOf("a7a6", "b7b6"), legal(twoBoards, "TURN: [L0 A7A6], [L+1 b7b6]"))
        assertEquals(1, assertIs<ReadTurn.Legal>(TurnReader.read(start, "TURN: (L0 T1) b1 > (L0 T1) c3")).state.turnMoves.size)
    }
}
