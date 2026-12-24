package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.GameState
import com.andreaserick.multiversechess.engine.TurnSearch
import com.andreaserick.multiversechess.engine.TurnSearchResult

/** [UNJUDGED] if the engine couldn't settle it within its budget. */
enum class Verdict { MATE, NOT_MATE, UNJUDGED }

object Judge {
    /** Positions the search may look at: far more than the app's, since nobody is waiting. */
    private const val BUDGET = 500_000

    /** Whether [turn], a legal turn that isn't submitted yet, checkmates. */
    fun mate(turn: GameState): Verdict {
        val after = turn.submit()
        // Without a threat it can't be mate, and that's much quicker to see than a search.
        if (after.threats().isEmpty()) return Verdict.NOT_MATE
        return when (legalTurn(after)) {
            is TurnSearchResult.Found -> Verdict.NOT_MATE
            TurnSearchResult.NoLegalTurn -> Verdict.MATE
            TurnSearchResult.Inconclusive -> Verdict.UNJUDGED
        }
    }

    /** Whether the side to move in [state] has a legal turn. */
    fun legalTurn(state: GameState): TurnSearchResult = TurnSearch(BUDGET, maxOptionalMoves = 2).findLegalTurn(state)
}
