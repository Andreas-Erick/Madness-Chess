package com.andreaserick.multiversechess.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** [CheckmateTest]'s comparisons with brute force, on boards around the falls of The Crumbling. */
class CrumblingCheckmateTest {
    private class Compared(val settled: Int, val without: Int, val needSeveral: Int, val falling: Int)

    private val others = listOf(emptySet(), setOf(Mode.POSSESSION), setOf(Mode.LOOKING_GLASS), setOf(Mode.QUANTUM), setOf(Mode.QUANTUM, Mode.POSSESSION, Mode.LOOKING_GLASS))

    @Test
    fun `the search agrees with brute force as boards crumble`() {
        val games = Parallel.map((0 until 2_000).toList(), Parallel.threads) { seed ->
            val random = Random(seed)
            val modes = others[seed % others.size] + Mode.CRUMBLING
            var state = randomPosition(random, modes).later(beforeAFall(random))
            val seen = ArrayList<Compared>()
            for (step in 0 until 12) {
                compare(state, "$modes, seed $seed step $step")?.let(seen::add)
                state = quantumTurn(state, random)?.fold(state, GameState::apply)?.settle(random.nextLong())?.state ?: break
            }
            seen
        }.flatten()
        report(games, settled = 8_000, without = 150, needSeveral = 0, falling = 5_000)
    }

    @Test
    fun `the search agrees with brute force where extra moves are needed, as boards crumble`() {
        val positions = Parallel.map((40_000 until 52_000).toList(), Parallel.threads) { seed ->
            val random = Random(seed)
            val modes = others[seed % others.size] + Mode.CRUMBLING
            // The mated king's board is at 4 half-moves: at 16 or 18 its mate still has the edge to stand on.
            compare(matedPresent(random, modes).later(listOf(12, 14, 14, 34).random(random)), "$modes, seed $seed")
        }.filterNotNull()
        report(positions, settled = 5_000, without = 200, needSeveral = 10, falling = 5_000)
    }

    private fun report(all: List<Compared>, settled: Int, without: Int, needSeveral: Int, falling: Int) {
        val seen = "${all.size} settled, ${all.sumOf { it.without }} without a legal turn, ${all.sumOf { it.needSeveral }} needing several extra moves, ${all.sumOf { it.falling }} moves that make something fall"
        println(seen)
        assertTrue(all.size >= settled && all.sumOf { it.without } >= without && all.sumOf { it.needSeveral } >= needSeveral && all.sumOf { it.falling } >= falling, seen)
    }

    private fun compare(state: GameState, at: String): Compared? {
        val expected = settledOrNull { BruteForce(8_000).hasLegalTurn(state) } ?: return null
        val results = buildList {
            add("whole search" to TurnSearch(100_000).findLegalTurn(state))
            add("exact stage" to TurnSearch(100_000).exact(state, state.quantum))
        }
        for ((name, result) in results) {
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
        return Compared(1, if (expected) 0 else 1, if (needsSeveral) 1 else 0, state.allMoves().count { state.fallsWith(it) > 0 })
    }

    private fun settledOrNull(search: () -> Boolean): Boolean? = try {
        search()
    } catch (_: BudgetExceeded) {
        null
    }
}
