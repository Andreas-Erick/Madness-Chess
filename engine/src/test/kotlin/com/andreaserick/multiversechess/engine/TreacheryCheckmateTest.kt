package com.andreaserick.multiversechess.engine

import kotlin.random.Random
import kotlin.test.Test

/** [CheckmateTest]'s comparisons with brute force, where pieces change sides. */
class TreacheryCheckmateTest {
    private val others = listOf(
        emptySet(), setOf(Mode.POSSESSION, Mode.LOOKING_GLASS), setOf(Mode.CRUMBLING), setOf(Mode.QUANTUM), setOf(Mode.QUANTUM, Mode.CRUMBLING, Mode.POSSESSION),
    )

    private fun turns(state: GameState, move: Move) = state.betrayedBy(move).isNotEmpty()

    @Test
    fun `the search agrees with brute force as pieces turn`() {
        val games = Parallel.map((0 until 2_000).toList(), Parallel.threads) { seed ->
            val random = Random(seed)
            val modes = others[seed % others.size] + Mode.TREACHERY
            var state = randomPosition(random, modes).let { if (Mode.CRUMBLING in modes) it.later(beforeAFall(random)) else it }
            val seen = ArrayList<Compared>()
            for (step in 0 until 12) {
                compareWithBruteForce(state, "$modes, seed $seed step $step", ::turns)?.let(seen::add)
                state = quantumTurn(state, random)?.fold(state, GameState::apply)?.settle(random.nextLong())?.state ?: break
            }
            seen
        }.flatten()
        report(games, settled = 8_000, without = 150, needSeveral = 0, moves = 5_000)
    }

    @Test
    fun `the search agrees with brute force where extra moves are needed, as pieces turn`() {
        val positions = Parallel.map((60_000 until 72_000).toList(), Parallel.threads) { seed ->
            val random = Random(seed)
            val modes = others[seed % others.size] + Mode.TREACHERY
            compareWithBruteForce(matedPresent(random, modes).let { if (Mode.CRUMBLING in modes) it.later(14) else it }, "$modes, seed $seed", ::turns)
        }.filterNotNull()
        report(positions, settled = 5_000, without = 200, needSeveral = 10, moves = 1_000)
    }
}
