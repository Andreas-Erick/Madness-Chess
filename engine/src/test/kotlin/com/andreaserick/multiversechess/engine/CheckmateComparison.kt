package com.andreaserick.multiversechess.engine

import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What comparing one position found: whether it has no legal turn, or needs several extra moves for one, in how many [moves] the mode compared has a say, and whether the exact stage alone ran out of positions. */
internal class Compared(val without: Int, val needSeveral: Int, val moves: Int, val undecided: Int)

/** Prints how much was compared, and fails if it was too little of anything to mean something. */
internal fun report(all: List<Compared>, settled: Int, without: Int, needSeveral: Int, moves: Int) {
    val seen = "${all.size} settled, ${all.sumOf { it.without }} without a legal turn, ${all.sumOf { it.needSeveral }} needing several extra moves, ${all.sumOf { it.moves }} moves the mode has a say in, ${all.sumOf { it.undecided }} too big for the exact stage"
    println(seen)
    assertTrue(all.size >= settled && all.sumOf { it.without } >= without && all.sumOf { it.needSeveral } >= needSeveral && all.sumOf { it.moves } >= moves, seen)
    assertTrue(all.sumOf { it.undecided } <= all.size / 1_000, seen)
}

/** Whether the searches find a legal turn in [state] exactly when [BruteForce] does, and a legal one. Null if it's too big for brute force. */
internal fun compareWithBruteForce(state: GameState, at: String, counts: (GameState, Move) -> Boolean): Compared? {
    val expected = settledOrNull { BruteForce(8_000).hasLegalTurn(state) } ?: return null
    val results = buildList {
        add("whole search" to TurnSearch(100_000).findLegalTurn(state))
        add("exact stage" to TurnSearch(1_000_000).exact(state, state.quantum))
    }
    // On its own the exact stage may run out, as in [CheckmateTest]; the search the game uses may not.
    val undecided = results.last().second == TurnSearchResult.Inconclusive
    for ((name, result) in if (undecided) results.dropLast(1) else results) {
        assertEquals(expected, when (result) {
            is TurnSearchResult.Found -> true
            TurnSearchResult.NoLegalTurn -> false
            TurnSearchResult.Inconclusive -> null
        }, "$name, $at")
        if (result is TurnSearchResult.Found) {
            val end = result.result.turnMoves.drop(state.turnMoves.size).fold(state) { position, move ->
                assertEquals(move, position.moveTo(move.from, move.to, move.split), "$name, $at")
                position.apply(move)
            }
            assertTrue(end.canSubmit && !end.isInCheck(state.sideToMove), "$name, $at")
        }
    }
    if (!state.quantum && state.turnMoves.isEmpty() && state.atTimelineLimit(state.sideToMove)) {
        settledOrNull { FixedBoardsSearch(20_000) { false }.find(state) != null }?.let { assertEquals(expected, it, "fixed boards, $at") }
    }
    val needsSeveral = expected && settledOrNull { BruteForce(8_000).hasLegalTurn(state, extraMoves = 1) } == false
    return Compared(if (expected) 0 else 1, if (needsSeveral) 1 else 0, state.allMoves().count { counts(state, it) }, if (undecided) 1 else 0)
}

private fun settledOrNull(search: () -> Boolean): Boolean? = try {
    search()
} catch (_: BudgetExceeded) {
    null
}
