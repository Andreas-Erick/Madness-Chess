package com.andreaserick.multiversechess.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * What must hold in a game with any modes, from any starting position and with any limit on
 * timelines, tried on random games. The modes meet in ways no test of one of them sees: a half that
 * may have become a queen, saved before the turn that measures it has ended.
 */
class ModeMixPropertyTest {
    /** How often what makes these games interesting came up, so a run that had none of it can't pass. */
    private var saves = 0
    private var measured = 0
    private var changed = 0
    private var freed = 0
    private var branched = 0
    private var ended = 0

    @Test
    fun `in every mix, a save in the middle of a turn is the same game, and both devices play the same`() {
        for ((seed, setup) in List(GAMES_EACH) { setups() }.flatten().withIndex()) play(seed, setup)
        val seen = "$saves saves, $measured measurements, $changed changed pieces, $freed freed, $branched new timelines, $ended ended"
        assertTrue(saves > 8_000 && measured > 400 && changed > 400 && freed > 150 && branched > 1_500 && ended > 0, seen)
    }

    private fun setups(): List<GameMode> {
        val mixes = Mode.entries.fold(listOf(emptySet<Mode>())) { sets, mode -> sets + sets.map { it + mode } }
        return mixes.flatMap { modes ->
            Variant.entries.flatMap { variant ->
                listOf(null, 1, 4, 99).map { GameMode(variant = variant, timelineLimit = it, modes = modes) }
            }
        }
    }

    /** One game as it's played online, each turn on its mover's device, with that device's game saved after every move. */
    private fun play(seed: Int, setup: GameMode) {
        val random = Random(seed)
        // Each device has a seed of its own; only the rolls they're both sent may count.
        var white = GameSession(setup.copy(onlineSide = Side.WHITE), seed = 1)
        var black = GameSession(setup.copy(onlineSide = Side.BLACK), seed = 2)
        for (turn in 0 until TURNS) {
            val at = "seed $seed, ${setup.modes}, ${setup.variant}, limit ${setup.timelineLimit}, turn $turn"
            val side = white.state.sideToMove

            fun mover() = if (side == Side.WHITE) white else black

            fun send(event: OnlineEvent) {
                val received = assertNotNull(OnlineEvent.decode(OnlineEvent.encode(event)), "$at: $event can't be read back")
                assertEquals(event, received, "$at: the event as text")
                val roll = random.nextLong()
                white = assertNotNull(white.applyEvent(received, side, roll), "$at: White's device refuses $event")
                black = assertNotNull(black.applyEvent(received, side, roll), "$at: Black's device refuses $event")
                assertSame(white, black, "$at: the devices after $event")
            }

            val soul = mover().souls.indices.filter(mover()::canFree).randomOrNull(random)?.takeIf { random.nextBoolean() }
            soul?.let { mover().free(it) }?.let { returned ->
                send(OnlineEvent.Free(soul, assertNotNull(returned.returned)))
                freed++
            }

            var game = mover()
            val moves = turnFrom(game.state, random)
            if (moves == null) {
                if (TurnSearch(SEARCH_BUDGET).findLegalTurn(game.state) == TurnSearchResult.NoLegalTurn) {
                    send(OnlineEvent.End(if (game.state.threats().isEmpty()) Outcome.Stalemate else Outcome.Checkmate(side.opponent)))
                    ended++
                }
                return
            }
            assertSaved(game, random, "$at, before it")
            for ((i, move) in moves.withIndex()) {
                val before = game.state
                game = game.tapped(move)
                assertEquals(moves.take(i + 1), game.state.turnMoves, "$at: tapping $move")
                assertSaved(game, random, "$at, after $move")
                branched += game.state.timelines.size - before.timelines.size
                if (before.changesPiece(move)) changed++
            }
            measured += game.state.measurements.size
            // How a turn ended is left open: that search stops after a time, so it may differ from run to run.
            send(assertNotNull(OnlineEvent.between(game, game.copy(state = game.state.settle(game.seed).state)), at))
        }
    }

    private fun turnFrom(state: GameState, random: Random): List<Move>? =
        quantumTurn(state, random) ?: (TurnSearch(SEARCH_BUDGET).findLegalTurn(state) as? TurnSearchResult.Found)?.result?.turnMoves

    private fun GameSession.tapped(move: Move): GameSession {
        val picked = tap(move.from)
        val split = move.split ?: return picked.tap(move.to)
        return picked.toggleSplit().tap(move.to).tap(move.from.copy(x = split.x, y = split.y))
    }

    /** Saves [online], as a game on one device, and finds it again: how it stands, how it can go on, and what can be taken back. */
    private fun assertSaved(online: GameSession, random: Random, at: String) {
        val game = online.copy(mode = online.mode.copy(onlineSide = null))
        val trials = InfernoProgress(game.souls.indices.filter { random.nextBoolean() }.associateWith { random.nextInt(4) })
        val text = SavedGame.encode(game, trials)
        val saved = assertNotNull(SavedGame.load(text), "$at: the save can't be read:\n$text")
        assertEquals(trials.solved, saved.trials.solved, "$at: trials")
        assertEquals(game.mode, saved.game.mode, "$at: mode")
        if (game.mode.quantum) assertEquals(game.seed, saved.game.seed, "$at: seed")
        assertSame(game, saved.game, "$at: saved")

        if (game.state.canSubmit) {
            val roll = random.nextLong()
            val (expected, actual) = game.state.settle(roll) to saved.game.state.settle(roll)
            assertSame(expected.state, actual.state, "$at: settled with $roll")
            assertEquals(expected.collapses, actual.collapses, "$at: settled with $roll")
            assertEquals(expected.taken, actual.taken, "$at: settled with $roll")
        }

        var (before, after) = game to saved.game
        while (before.state.turnMoves.isNotEmpty()) {
            before = before.undo()
            after = after.undo()
            assertSame(before.state, after.state, "$at: undone")
            assertEquals(before.souls, after.souls, "$at: undone")
        }
        saves++
    }

    /** Everything about the games but whose device they're on. */
    private fun assertSame(expected: GameSession, actual: GameSession, at: String) {
        assertSame(expected.state, actual.state, at)
        assertEquals(expected.souls, actual.souls, "$at: souls")
        assertEquals(expected.returned, actual.returned, "$at: returned")
        assertEquals(expected.outcome, actual.outcome, "$at: outcome")
        assertEquals(expected.undecided, actual.undecided, "$at: undecided")
        // Only its squares, for the highlights: a save keeps no more of it.
        assertEquals(expected.lastTurn.map { Triple(it.from, it.to, it.split) }, actual.lastTurn.map { Triple(it.from, it.to, it.split) }, "$at: last turn")
        assertEquals(expected.log, actual.log, "$at: log")
    }

    private fun assertSame(expected: GameState, actual: GameState, at: String) {
        assertEquals(expected.sideToMove, actual.sideToMove, "$at: side to move")
        assertEquals(expected.turnMoves, actual.turnMoves, "$at: moves")
        assertEquals(expected.modes, actual.modes, "$at: modes")
        assertEquals(expected.timelineLimit, actual.timelineLimit, "$at: limit")
        assertEquals(expected.timelines.keys, actual.timelines.keys, "$at: timelines")
        for ((l, timeline) in expected.timelines) {
            val other = actual.timelines.getValue(l)
            assertEquals(timeline.start to timeline.parent, other.start to other.parent, "$at: L$l")
            assertEquals(timeline.boards, other.boards, "$at: L$l")
        }
        assertEquals(expected.measurements.size, actual.measurements.size, "$at: measurements")
    }

    private companion object {
        /** Games in each mix of modes, position and limit. */
        const val GAMES_EACH = 2
        const val TURNS = 14

        /** Positions looked at for a legal turn when no random one was found. */
        const val SEARCH_BUDGET = 2_000
    }
}
