package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.GameState
import com.andreaserick.multiversechess.engine.Notation
import com.andreaserick.multiversechess.engine.PuzzleSetup
import com.andreaserick.multiversechess.engine.Side
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** After 1. Nf3 Nf6, White's knight goes back to turn 1, which makes a second timeline. */
internal fun twoTimelines(limit: Int? = null): GameState {
    val setup = PuzzleSetup().apply {
        position(GameState.initial(timelineLimit = limit))
        turns("g1f3", "g8f6")
    }
    return played(setup.state, "L0 T2 f3 > L0 T1 f5").submit()
}

internal fun played(state: GameState, vararg moves: String): GameState =
    (TurnReader.read(state, "TURN: " + moves.joinToString(", ")) as ReadTurn.Legal).state

class PositionTextTest {
    @Test
    fun `every board is there once, with whose move it is`() {
        val state = twoTimelines()
        val text = PositionText.describe(state)
        for (timeline in state.timelines.values) {
            for (t in timeline.start..timeline.end) {
                val heading = "Board L${Notation.timelineLabel(timeline.index)} T${Notation.turnNumber(t)}, ${Side.toMoveAt(t).displayName} to move"
                assertEquals(2, text.split(heading).size, heading)
            }
        }
        assertEquals(state.timelines.values.sumOf { it.boards.size }, Regex("(?m)^ {2}abcdefgh$").findAll(text).count())
    }

    @Test
    fun `it says what the pieces' letters can't - castling, double steps and en passant`() {
        val state = PuzzleSetup().apply {
            position(GameState.initial())
            turns("e2e4", "a7a6", "e4e5", "d7d5")
        }.state
        val text = PositionText.describe(state)
        assertContains(text, "Not moved yet, White: a1 e1 h1 a2 b2 c2 d2 f2 g2 h2 (pawns")
        assertContains(text, "En passant is possible on d6")
        assertFalse(Regex("Not moved yet, Black: .*(a7|d7|d5|a6)").containsMatchIn(text), text)
    }

    @Test
    fun `it says which boards must and may be played, which timelines are active, and the limit`() {
        val text = PositionText.describe(twoTimelines(limit = 2))
        assertContains(text, "You play Black")
        assertContains(text, "You must move on: L+1 T1")
        assertContains(text, "You may also move on: L0 T2")
        assertContains(text, "Each player may create at most 2 timelines. White has created 1, Black 0.")
        assertContains(text, "Timeline L+1 (created by White, branched from L0, active)")
        assertContains(PositionText.describe(GameState.initial()), "There is no limit on how many timelines")
    }

    @Test
    fun `it lists no legal move`() {
        val state = twoTimelines()
        val text = PositionText.describe(state)
        for (move in state.allMoves()) assertFalse(Notation.describe(state, move) in text)
    }
}
