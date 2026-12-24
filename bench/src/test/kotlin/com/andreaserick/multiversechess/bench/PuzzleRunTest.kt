package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.PuzzleSolver
import com.andreaserick.multiversechess.engine.Puzzles
import com.andreaserick.multiversechess.engine.Side
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class PuzzleRunTest {
    private val puzzle = Puzzles.all.first()

    @Test
    fun `every mate solves the puzzle, not just the listed one`() {
        for (each in Puzzles.all.take(4)) {
            assertEquals(Verdict.MATE, Judge.mate(each.solved()), each.id)
            for (mate in PuzzleSolver.mates(each.start())) {
                val outcome = PuzzleRun.play(Scripted("TURN: " + TurnText.write(mate)), each)
                assertEquals(PuzzleResult.SOLVED, outcome.result, "${each.id}: ${TurnText.write(mate)}")
            }
        }
    }

    @Test
    fun `a legal turn that isn't mate gets no second try`() {
        val model = Scripted("TURN: g1f1")
        assertEquals(PuzzleResult.NOT_MATE, PuzzleRun.play(model, puzzle).result)
        assertEquals(1, model.asked.size)
    }

    @Test
    fun `an illegal turn gets one more try, in the same conversation`() {
        val model = Scripted("TURN: e1a8", "TURN: e1e8")
        val outcome = PuzzleRun.play(model, puzzle)
        assertEquals(PuzzleResult.SOLVED, outcome.result)
        assertEquals(2, outcome.exchanges.size)
        assertContains(outcome.exchanges[0].problem!!, "'e1a8' isn't legal")
        assertEquals(listOf(false, true, false), model.asked[1].map { it.fromModel })
        assertContains(model.asked[1].last().text, "'e1a8' isn't legal")
        assertFalse("e8" in model.asked[1].last().text)
    }

    @Test
    fun `two turns that can't be played fail it`() {
        assertEquals(PuzzleResult.ILLEGAL, PuzzleRun.play(Scripted("", "TURN: e1a8"), puzzle).result)
    }

    @Test
    fun `an empty answer is never sent back empty`() {
        val model = Scripted("", "TURN: e1e8")
        PuzzleRun.play(model, puzzle)
        assertFalse(model.asked[1].any { it.text.isBlank() })
    }

    @Test
    fun `answers cut off or refused fail it at once`() {
        val cut = Scripted(reply("TURN: e1e8", Stop.CUT_OFF))
        assertEquals(PuzzleResult.CUT_OFF, PuzzleRun.play(cut, puzzle).result)
        assertEquals(1, cut.asked.size)
        assertEquals(PuzzleResult.REFUSED, PuzzleRun.play(Scripted(reply("", Stop.REFUSED)), puzzle).result)
    }

    @Test
    fun `a model that can't be reached isn't a failed puzzle`() {
        assertFailsWith<ModelUnavailable> { PuzzleRun.play({ _, _ -> throw ModelUnavailable("offline") }, puzzle) }
    }

    @Test
    fun `the question has the task and the position but no hint`() {
        val model = Scripted("TURN: e1e8")
        PuzzleRun.play(model, puzzle)
        val asked = model.asked[0].single().text
        assertContains(asked, Rules.PUZZLE_TASK)
        assertContains(asked, "Board L0 T1, White to move")
        assertFalse(puzzle.hint in asked || puzzle.title in asked)
        assertContains(Rules.gameTask(Side.BLACK), "Black")
    }
}
