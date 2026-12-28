package com.andreaserick.multiversechess.engine

import kotlin.random.Random
import kotlin.test.Test

/** [CheckmateTest]'s comparisons with brute force, on boards around the falls of The Crumbling. */
class CrumblingCheckmateTest {
    private val others = listOf(emptySet(), setOf(Mode.POSSESSION), setOf(Mode.LOOKING_GLASS), setOf(Mode.QUANTUM), setOf(Mode.QUANTUM, Mode.POSSESSION, Mode.LOOKING_GLASS))

    private fun falls(state: GameState, move: Move) = state.fallsWith(move) > 0

    @Test
    fun `the search agrees with brute force as boards crumble`() {
        val games = Parallel.map((0 until 2_000).toList(), Parallel.threads) { seed ->
            val random = Random(seed)
            val modes = others[seed % others.size] + Mode.CRUMBLING
            var state = randomPosition(random, modes).later(beforeAFall(random))
            val seen = ArrayList<Compared>()
            for (step in 0 until 12) {
                compareWithBruteForce(state, "$modes, seed $seed step $step", ::falls)?.let(seen::add)
                state = quantumTurn(state, random)?.fold(state, GameState::apply)?.settle(random.nextLong())?.state ?: break
            }
            seen
        }.flatten()
        report(games, settled = 8_000, without = 150, needSeveral = 0, moves = 5_000)
    }

    @Test
    fun `the search agrees with brute force where extra moves are needed, as boards crumble`() {
        val positions = Parallel.map((40_000 until 52_000).toList(), Parallel.threads) { seed ->
            val random = Random(seed)
            val modes = others[seed % others.size] + Mode.CRUMBLING
            // The mated king's board is at 4 half-moves: at 16 or 18 its mate still has the edge to stand on.
            compareWithBruteForce(matedPresent(random, modes).later(listOf(12, 14, 14, 34).random(random)), "$modes, seed $seed", ::falls)
        }.filterNotNull()
        report(positions, settled = 5_000, without = 200, needSeveral = 10, moves = 5_000)
    }
}
