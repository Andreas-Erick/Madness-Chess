package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.Puzzle

enum class PuzzleResult { SOLVED, NOT_MATE, ILLEGAL, CUT_OFF, REFUSED, UNJUDGED }

class PuzzleOutcome(val result: PuzzleResult, val exchanges: List<Exchange>)

object PuzzleRun {
    /** Has [model] solve [puzzle]. Any checkmate will do. */
    fun play(model: Model, puzzle: Puzzle): PuzzleOutcome {
        val (answer, exchanges) = Asking.turn(model, Rules.PUZZLE_TASK, puzzle.start())
        val result = when (answer) {
            is Answer.Turn -> when (Judge.mate(answer.state)) {
                Verdict.MATE -> PuzzleResult.SOLVED
                Verdict.NOT_MATE -> PuzzleResult.NOT_MATE
                Verdict.UNJUDGED -> PuzzleResult.UNJUDGED
            }
            Answer.Illegal -> PuzzleResult.ILLEGAL
            Answer.CutOff -> PuzzleResult.CUT_OFF
            Answer.Refused -> PuzzleResult.REFUSED
        }
        return PuzzleOutcome(result, exchanges)
    }
}
