package com.andreaserick.multiversechess.engine

import kotlin.random.Random
import kotlin.test.Test

/** [CheckmateTest]'s comparisons with brute force, where pieces fade. */
class ParadoxCheckmateTest {
    private val others = listOf(
        emptySet(), setOf(Mode.POSSESSION, Mode.LOOKING_GLASS), setOf(Mode.CRUMBLING, Mode.TREACHERY), setOf(Mode.QUANTUM), setOf(Mode.QUANTUM, Mode.CRUMBLING, Mode.TREACHERY),
    )

    private fun vanish(state: GameState, move: Move) = state.vanishingBy(move).isNotEmpty()

    @Test
    fun `the search agrees with brute force as pieces fade`() {
        val games = Parallel.map((0 until 2_000).toList(), Parallel.threads) { seed ->
            val random = Random(seed)
            val modes = others[seed % others.size] + Mode.PARADOX
            var state = randomPosition(random, modes).let { if (Mode.CRUMBLING in modes) it.later(beforeAFall(random)) else it }.someFading(random)
            val seen = ArrayList<Compared>()
            for (step in 0 until 12) {
                compareWithBruteForce(state, "$modes, seed $seed step $step", ::vanish)?.let(seen::add)
                state = quantumTurn(state, random)?.fold(state, GameState::apply)?.settle(random.nextLong())?.state ?: break
            }
            seen
        }.flatten()
        report(games, settled = 8_000, without = 150, needSeveral = 0, moves = 5_000)
    }

    @Test
    fun `the search agrees with brute force where extra moves are needed, as pieces fade`() {
        val positions = Parallel.map((80_000 until 92_000).toList(), Parallel.threads) { seed ->
            val random = Random(seed)
            val modes = others[seed % others.size] + Mode.PARADOX
            compareWithBruteForce(matedPresent(random, modes).let { if (Mode.CRUMBLING in modes) it.later(14) else it }.someFading(random), "$modes, seed $seed", ::vanish)
        }.filterNotNull()
        report(positions, settled = 5_000, without = 200, needSeveral = 10, moves = 1_000)
    }
}
