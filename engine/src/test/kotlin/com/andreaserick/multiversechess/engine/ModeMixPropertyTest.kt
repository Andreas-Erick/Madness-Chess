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
    private var unmeasured = 0
    private var fallen = 0
    private var turned = 0
    private var vanished = 0

    @Test
    fun `in every mix, a save in the middle of a turn is the same game, and both devices play the same`() {
        // Each game counts for itself, so they can be played at once.
        for (game in Parallel.map(List(GAMES_EACH) { setups() }.flatten().withIndex().toList(), Parallel.threads) { (seed, setup) -> ModeMixPropertyTest().also { it.play(seed, setup) } }) {
            saves += game.saves
            measured += game.measured
            changed += game.changed
            freed += game.freed
            branched += game.branched
            ended += game.ended
            unmeasured += game.unmeasured
            fallen += game.fallen
            turned += game.turned
            vanished += game.vanished
        }
        val seen = "$saves saves, $measured measurements, $changed changed pieces, $freed freed, $branched new timelines, $ended ended, $unmeasured turns without a measurement, $fallen fallen, $turned turned, $vanished vanished"
        println(seen)
        assertTrue(saves > 8_000 && measured > 400 && changed > 400 && freed > 150 && branched > 1_500 && ended > 0 && unmeasured > 2_000 && fallen > 2_000 && turned > 500 && vanished > 200, seen)
    }

    private fun setups(): List<GameMode> {
        return MIXES.flatMap { modes ->
            Variant.entries.flatMap { variant ->
                listOf(null, 1, 4, 99).map { GameMode(variant = variant, timelineLimit = it, modes = modes) }
            }
        }
    }

    /** One game as it's played online, each turn on its mover's device, with that device's game saved after every move. */
    private fun play(seed: Int, setup: GameMode) {
        val random = Random(seed)
        // Each device has a seed of its own; only the rolls they're both sent may count.
        val start = GameState.initial(setup.variant, setup.timelineLimit, setup.modes).let { if (Mode.CRUMBLING in setup.modes) it.later(beforeAFall(random)) else it }
        var white = GameSession(setup.copy(onlineSide = Side.WHITE), start, seed = 1)
        var black = GameSession(setup.copy(onlineSide = Side.BLACK), start, seed = 2)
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
                if (Mode.CRUMBLING in setup.modes) fallen += before.fallsWith(move)
                turned += before.betrayedBy(move).size
                vanished += before.vanishingBy(move).size
            }
            measured += game.state.measurements.size
            // How a turn ended is left open: that search stops after a time, so it may differ from run to run.
            send(assertNotNull(OnlineEvent.between(game, game.copy(state = game.state.settle(game.seed).state)), at))
            // With nothing left to chance, what the mover saw while tapping is what the event made of it.
            if (game.state.measurements.isEmpty()) {
                assertEquals(game.souls, mover().souls, "$at: the souls tapped and sent")
                assertEquals(game.log, mover().log, "$at: the log tapped and sent")
                unmeasured++
            }
        }
    }

    /**
     * Compares what each search says of a position with brute force, in games of few pieces of any
     * kind, whose taken pieces come back from the Inferno. [CheckmateTest] does it for longer, but
     * without the Inferno, fairy pieces, royal queens or a computer playing.
     */
    @Test
    fun `in every mix, a game ends only where no turn is left, and every turn found is legal`() {
        val games = Parallel.map(List(ENDING_GAMES) { it }, Parallel.threads) { seed -> judgeEndings(seed, MIXES[seed % MIXES.size]) }
        for ((modes, played) in games.groupBy { it.modes }) {
            val seen = "$modes: ${played.sumOf { it.settled }} settled, ${played.sumOf { it.ended }} over, ${played.sumOf { it.freed }} freed"
            assertTrue(played.sumOf { it.settled } >= 300 && played.sumOf { it.ended } >= 10, seen)
            if (Mode.INFERNO in modes) assertTrue(played.sumOf { it.freed } >= 40, seen)
        }
        assertEquals(MIXES.toSet(), games.map { it.modes }.toSet())
    }

    /** How many positions of a game with [modes] brute force could settle, in how many of them the search found no turn either, and how many pieces came back. */
    private class Judged(val modes: Set<Mode>, val settled: Int, val ended: Int, val freed: Int)

    private fun judgeEndings(seed: Int, modes: Set<Mode>): Judged {
        val random = Random(seed)
        var state = fewPieces(random, modes)
        val taken = ArrayList<Piece>()
        var settled = 0
        var ended = 0
        var freed = 0
        for (step in 0 until ENDING_TURNS) {
            val at = "seed $seed step $step, $modes, limit ${state.timelineLimit}"
            if (Mode.INFERNO in modes) {
                val piece = taken.filter { it.side == state.sideToMove }.randomOrNull(random)?.takeIf { random.nextBoolean() }
                piece?.let { Inferno.returnSquare(state, it) }?.let {
                    state = state.withPiece(it, piece)
                    taken -= piece
                    freed++
                }
            }
            val expected = try {
                BruteForce(BRUTE_FORCE_CAP).hasLegalTurn(state)
            } catch (_: BudgetExceeded) {
                null
            }
            if (expected != null) settled++
            val whole = TurnSearch(ENDING_BUDGET).findLegalTurn(state)
            if (whole == TurnSearchResult.NoLegalTurn && expected == false) ended++
            for ((name, result) in listOf("whole search" to whole, "exact stage" to TurnSearch(ENDING_BUDGET).exact(state, state.quantum))) {
                if (result is TurnSearchResult.Found) {
                    assertLegal(state, result.result.turnMoves, "$at: $name")
                    assertTrue(expected != false, "$at: $name finds ${result.result.turnMoves}, brute force nothing")
                }
                if (result == TurnSearchResult.NoLegalTurn) assertTrue(expected != true, "$at: $name calls it over, and it isn't")
            }
            // Mostly a random turn, and sometimes the computer's, which looks at a few positions and has all the time it needs.
            val moves = (if (random.nextInt(6) == 0) thinker(seed).chooseTurn(state) else quantumTurn(state, random)) ?: break
            assertLegal(state, moves, "$at: played")
            val after = moves.fold(state) { position, move ->
                position.apply(move).also { if (it.measurements.size == position.measurements.size) position.capturedBy(move)?.let(taken::add) }
            }
            val settledTurn = after.settle(random.nextLong())
            taken += settledTurn.taken
            taken.replaceAll { it.copy(moved = true, pair = 0, fading = false) }
            state = settledTurn.state
        }
        return Judged(modes, settled, ended, freed)
    }

    private fun thinker(seed: Int) = ComputerPlayer(Random(seed), thinkMillis = 600_000, candidates = 12, nodeBudget = 300, deepened = 2, replies = 12, replyBudget = 300, threads = 1)

    /** Whether [moves] are a whole legal turn from [start], each of them allowed when it's played. */
    private fun assertLegal(start: GameState, moves: List<Move>, at: String) {
        val end = moves.fold(start) { state, move ->
            assertEquals(move, state.moveTo(move.from, move.to, move.split), "$at $moves")
            state.apply(move)
        }
        assertTrue(end.canSubmit && !end.isInCheck(start.sideToMove), "$at $moves")
    }

    /** One board with a king, or for Black at times a royal queen, and two to four other pieces a side, of any kind. */
    private fun fewPieces(random: Random, modes: Set<Mode>): GameState {
        val free = (0 until 64).map { Square(it % 8, it / 8) }.shuffled(random).toMutableList()
        val pieces = ArrayList<Pair<Square, Piece>>()
        for (side in Side.entries) {
            val royal = if (side == Side.BLACK && random.nextInt(4) == 0) PieceType.ROYAL_QUEEN else PieceType.KING
            pieces += free.removeAt(0) to Piece(royal, side, moved = true)
            repeat(2 + random.nextInt(3)) {
                val type = PieceType.entries.filter { !it.isRoyal }.random(random)
                val square = free.first { !type.isPawnLike || it.y in 1..6 }
                free -= square
                pieces += square to Piece(type, side, moved = !(type.isPawnLike && square.y == if (side == Side.WHITE) 1 else 6))
            }
        }
        val board = Board.parse(*Array(8) { "........" }).with(pieces)
        return GameState(mapOf(0 to Timeline(0, 0, listOf(board))), Side.WHITE, timelineLimit = listOf(null, 0, 1, 2, 3).random(random), modes = modes)
            .let { if (Mode.CRUMBLING in modes) it.later(beforeAFall(random)) else it }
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
        /** All but Amnesia, which changes nothing but what's shown (see [AmnesiaTest]). */
        val MIXES = (Mode.entries - Mode.AMNESIA).fold(listOf(emptySet<Mode>())) { sets, mode -> sets + sets.map { it + mode } }

        /** Games in each mix of modes, position and limit. */
        const val GAMES_EACH = 2
        const val TURNS = 14

        /** Positions looked at for a legal turn when no random one was found. */
        const val SEARCH_BUDGET = 2_000

        /** Games whose endings are judged, how long they get, and how many positions each search may look at. */
        const val ENDING_GAMES = 7_680
        const val ENDING_TURNS = 16
        const val ENDING_BUDGET = 10_000
        const val BRUTE_FORCE_CAP = 4_000
    }
}
