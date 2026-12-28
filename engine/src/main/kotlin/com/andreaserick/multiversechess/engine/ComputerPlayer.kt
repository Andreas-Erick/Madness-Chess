package com.andreaserick.multiversechess.engine

import kotlin.random.Random

/**
 * The computer opponent. It looks two turns ahead: it collects up to [candidates] legal turns
 * (searching at most [nodeBudget] positions), scores each, and for the [deepened] most promising
 * assumes the opponent answers with whichever of up to [replies] turns is worst for it. It plays a
 * checkmate whenever it sees one, and steers clear of turns that let the opponent mate it. It
 * stops looking after about [thinkMillis] and plays the best turn found by then.
 *
 * The replies to different turns are looked at on [threads] threads at once, [deepened] turns per
 * thread: in big games, where time runs out, it weighs several times as many turns.
 */
class ComputerPlayer(
    private val random: Random = Random.Default,
    private val thinkMillis: Long = 2_000,
    private val candidates: Int = 120,
    private val nodeBudget: Int = 4_000,
    private val deepened: Int = 8,
    private val replies: Int = 200,
    private val replyBudget: Int = 4_000,
    private val threads: Int = Parallel.threads,
) {
    /** A legal turn, the positions it can lead to (one, unless it measures halves), and its [score], averaged over them. */
    private class Candidate(val moves: List<Move>, val outcomes: List<WeightedState>, val score: Double) {
        /** How many timelines it leaves: the same whichever way it falls. */
        val timelines: Int get() = outcomes.first().state.timelines.size

        /** Whether [test] holds however the turn falls. */
        inline fun always(test: (GameState) -> Boolean): Boolean = outcomes.all { test(it.state) }
    }

    /**
     * A legal turn for the side to move, as this player sees it: [score] is how good the position
     * is for the mover after the opponent's best reply among those looked at, and [mates] whether
     * the turn checkmates.
     */
    class RankedTurn(val moves: List<Move>, val score: Double, val mates: Boolean)

    /**
     * Up to [size] of the most promising legal turns for the side to move in [state], best first,
     * for someone else (a language model) to choose from: any checkmates first, then the rest by
     * [RankedTurn.score]. Empty if no legal turn was found.
     */
    fun shortlist(state: GameState, size: Int, stop: () -> Boolean = { false }): List<RankedTurn> {
        val me = state.sideToMove
        val deadline = System.nanoTime() + thinkMillis * 1_000_000
        val late = { stop() || System.nanoTime() > deadline }
        val found = collect(state, late)
        if (found.isEmpty()) {
            val fallback = TurnSearch(FALLBACK_BUDGET, stop = stop).findLegalTurn(state) as? TurnSearchResult.Found ?: return emptyList()
            return listOf(RankedTurn(fallback.result.turnMoves, 0.0, mates = false))
        }
        val top = found.sortedByDescending { it.score }.take(maxOf(size, deepened))
        val seeds = List(top.size) { random.nextLong() }
        val ranked = Parallel.map(top.indices.toList(), threads) { i ->
            val candidate = top[i]
            val branches = candidate.timelines - state.timelines.size
            val mates = candidate.always { it.threats().isNotEmpty() && !late() && isMated(it, MATE_BUDGET, late) }
            val score = if (mates) MATE else if (late()) candidate.score else worstReply(candidate, me, Random(seeds[i]), late) - BRANCH_COST * branches
            RankedTurn(candidate.moves, score, mates)
        }
        return ranked.sortedWith(compareByDescending<RankedTurn> { it.mates }.thenByDescending { it.score }).take(size)
    }

    /** Up to [candidates] legal turns for the side to move, each scored by the position it leads to. */
    private fun collect(state: GameState, late: () -> Boolean): List<Candidate> {
        val me = state.sideToMove
        val found = ArrayList<Candidate>()
        try {
            TurnWalker(
                nodeBudget, maxOptionalMoves = 1, extraMoves = { someSplits(it, random) }, order = { s, moves -> ordered(s, moves, random) }, stop = late,
            ).walk(state) { turn ->
                val outcomes = turn.submitOutcomes()
                val branches = turn.timelines.size - state.timelines.size
                found += Candidate(turn.turnMoves, outcomes, outcomes.average { score(it, me) } - BRANCH_COST * branches)
                found.size >= candidates
            }
        } catch (_: BudgetExceeded) {
            // Work with the turns found so far.
        }
        return found
    }

    /**
     * Moves for the side to move in [state], or null if it found no legal turn (there may be none).
     * [stop] cancels a long search; the result is then meaningless.
     */
    fun chooseTurn(state: GameState, stop: () -> Boolean = { false }): List<Move>? {
        val me = state.sideToMove
        val deadline = System.nanoTime() + thinkMillis * 1_000_000
        val late = { stop() || System.nanoTime() > deadline }
        val found = collect(state, late)
        if (found.isEmpty()) {
            // Nothing within the budget: look much harder for any legal turn at all.
            val fallback = TurnSearch(FALLBACK_BUDGET, stop = stop).findLegalTurn(state)
            return (fallback as? TurnSearchResult.Found)?.result?.turnMoves
        }

        // Take any checkmate on offer.
        for (candidate in found) {
            if (late()) break
            if (candidate.always { it.threats().isNotEmpty() && isMated(it, MATE_BUDGET, late) }) return candidate.moves
        }

        // Look at the opponent's best answer to the most promising turns, a batch at a time (one
        // turn per thread), and beyond them for as long as every turn looked at so far lets the
        // opponent mate. Each turn's look gets its own random numbers, drawn here in order, so the
        // choice doesn't depend on which thread finishes first.
        val sorted = found.sortedByDescending { it.score }
        val noise = List(sorted.size) { random.nextDouble() * 0.05 }
        val seeds = List(sorted.size) { random.nextLong() }
        val batch = threads.coerceAtLeast(1)
        var best = found.maxBy { it.score }
        var bestScore = Double.NEGATIVE_INFINITY
        var next = 0
        while (next < sorted.size && !late() && (next < deepened * batch || bestScore <= -MATE / 2)) {
            val indices = (next until minOf(next + batch, sorted.size)).toList()
            val scores = Parallel.map(indices, threads) { i ->
                val candidate = sorted[i]
                worstReply(candidate, me, Random(seeds[i]), late) - BRANCH_COST * (candidate.timelines - state.timelines.size) + noise[i]
            }
            // A look cut short by the deadline doesn't count.
            if (late() && next > 0) break
            for ((k, i) in indices.withIndex()) {
                if (scores[k] > bestScore) {
                    bestScore = scores[k]
                    best = sorted[i]
                }
            }
            next += batch
        }
        return best.moves
    }

    /** [worstReply] to [turn], averaged over the positions it can lead to. */
    private fun worstReply(turn: Candidate, me: Side, random: Random, stop: () -> Boolean): Double =
        turn.outcomes.average { worstReply(it, me, random, stop) }

    private inline fun List<WeightedState>.average(value: (GameState) -> Double): Double = sumOf { it.chance * value(it.state) }

    /**
     * With the Quantum rule, a few splits to consider on each board to play: there are far too many
     * to look at them all.
     */
    private fun someSplits(state: GameState, random: Random): List<Move> {
        if (!state.quantum) return emptyList()
        return state.mandatoryTimelines.flatMap { l ->
            val timeline = state.timelines.getValue(l)
            timeline.last.pieces().filter { (_, piece) -> piece.side == state.sideToMove && piece.type.canSplit }
                .shuffled(random)
                .mapNotNull { (square, _) ->
                    val from = Pos(l, timeline.end, square.x, square.y)
                    val (a, b) = state.splitsFrom(from).shuffled(random).takeIf { it.size >= 2 } ?: return@mapNotNull null
                    state.splitMove(from, a, b)
                }
                .take(SPLITS_PER_BOARD)
        }
    }

    /**
     * How good [after] (the opponent to move) is for [me] once the opponent has answered as well
     * as it can, among the replies looked at.
     */
    private fun worstReply(after: GameState, me: Side, random: Random, stop: () -> Boolean): Double {
        var worst = Double.POSITIVE_INFINITY
        var seen = 0
        try {
            TurnWalker(replyBudget, maxOptionalMoves = 1, order = { s, moves -> ordered(s, moves, random) }, stop = stop).walk(after) { reply ->
                val score = reply.submitOutcomes().average { back ->
                    if (back.threats().isNotEmpty() && isMated(back, REPLY_MATE_BUDGET, stop)) -MATE else score(back, me)
                }
                if (score < worst) worst = score
                ++seen >= replies
            }
        } catch (_: BudgetExceeded) {
            // Judge by the replies seen.
        }
        if (seen > 0) return worst
        // The opponent has no reply in sight: checkmate, stalemate, or just a hard position to search.
        return when (TurnSearch(replyBudget, stop = stop).findLegalTurn(after)) {
            TurnSearchResult.NoLegalTurn -> if (after.threats().isNotEmpty()) MATE else 0.0
            else -> score(after, me)
        }
    }

    /** Whether the side to move in [state] has no legal turn, as far as [budget] positions (and [stop]) allow. */
    private fun isMated(state: GameState, budget: Int, stop: () -> Boolean): Boolean =
        TurnSearch(budget, stop = stop).findLegalTurn(state) == TurnSearchResult.NoLegalTurn

    /**
     * How good [state] (at the start of a turn) is for [me]: material and position on the
     * timelines' latest boards, averaged so that copying a board into a new timeline gains nothing
     * by itself, plus the best capture available to the side to move.
     */
    private fun score(state: GameState, me: Side): Double {
        var total = 0.0
        var weights = 0.0
        for (timeline in state.timelines.values) {
            val weight = if (state.isActive(timeline.index)) 1.0 else 0.3
            weights += weight
            total -= weight * wavering(state, timeline) * if (state.sideToMove == me) 1 else -1
            timeline.last.forEachPiece { x, y, piece ->
                val value = ((piece.type.value + positional(piece, x, y)) * footing(state, piece, x, y, timeline.end) - stranded(state, piece, x, y, timeline.end)) * piece.presence * (if (piece.fading) FADING else 1.0)
                total += weight * if (piece.side == me) value else -value
            }
        }
        val mover = state.sideToMove
        val capture = bestCaptureValue(state, mover)
        var score = total / weights + if (mover == me) CAPTURE_HOPE * capture else -CAPTURE_FEAR * capture
        if (mover != me && state.threats().isNotEmpty()) score += CHECK_BONUS
        return score
    }

    /** How much of a piece's worth counts where it stands: with The Crumbling, less and less as its square is about to go. */
    private fun footing(state: GameState, piece: Piece, x: Int, y: Int, t: Int): Double {
        if (!state.crumbling || piece.type.isRoyal) return 1.0
        val left = Crumbling.halfMovesLeft(x, y, t) ?: return 1.0
        return minOf(1.0, 0.5 + 0.5 * left / FORESIGHT)
    }

    /** What it costs that a royal piece stands where the ground around it is going, or gone, so that it can hardly move. */
    private fun stranded(state: GameState, piece: Piece, x: Int, y: Int, t: Int): Double {
        if (!state.crumbling || !piece.type.isRoyal) return 0.0
        val left = Crumbling.halfMovesLeft(x, y, t) ?: return 0.0
        return if (left < FORESIGHT) STRANDED else 0.0
    }

    /** What the side to move stands to lose on [timeline] to Treachery: it can save one waverer with a move, but hardly two. */
    private fun wavering(state: GameState, timeline: Timeline): Double {
        if (!state.treachery || Side.toMoveAt(timeline.end) != state.sideToMove) return 0.0
        // A piece that turns counts twice, once for each side; not every other one will.
        return state.waverers(timeline.last, timeline.end).map { timeline.last[it]!!.type.value }.sortedDescending().drop(1).sum().toDouble()
    }

    /** A small bonus for pieces near the centre and pawns that have advanced. */
    private fun positional(piece: Piece, x: Int, y: Int): Double {
        val centre = 3.5 - maxOf(kotlin.math.abs(x - 3.5), kotlin.math.abs(y - 3.5))
        return when {
            piece.type.isPawnLike -> 0.05 * kotlin.math.abs(y - (BOARD_SIZE - 1 - piece.side.promotionRank))
            piece.type == PieceType.KING -> 0.0
            else -> 0.04 * centre
        }
    }

    /**
     * Captures of valuable pieces first, otherwise random order. With Possession, every capture
     * comes before the quiet moves, the ones worth most first: a losing one can still mate.
     */
    private fun ordered(state: GameState, moves: List<Move>, random: Random): List<Move> {
        val shuffled = moves.shuffled(random)
        return if (Mode.POSSESSION in state.modes || Mode.LOOKING_GLASS in state.modes) {
            shuffled.sortedWith(compareByDescending<Move> { state.capturedBy(it) != null }.thenByDescending { state.captureWorth(it) })
        } else {
            shuffled.sortedByDescending { state.pieceAt(it.to)?.type?.value ?: 0 }
        }
    }

    /** The most a capture by [attacker] on its next turn is worth, or 0 if none is worth anything. */
    internal fun bestCaptureValue(state: GameState, attacker: Side): Double {
        var best = 0.0
        for (timeline in state.playableTimelines(attacker)) {
            timeline.last.forEachPiece { x, y, piece ->
                if (piece.side != attacker) return@forEachPiece
                for (move in state.generateMoves(Pos(timeline.index, timeline.end, x, y), capturesOnly = true)) {
                    val value = state.captureWorth(move)
                    if (value > best) best = value
                }
            }
        }
        return best
    }

    private companion object {
        const val MATE = 1_000.0
        const val SPLITS_PER_BOARD = 4
        const val FALLBACK_BUDGET = 200_000
        const val MATE_BUDGET = 5_000
        const val REPLY_MATE_BUDGET = 3_000

        /** Each new timeline makes the game harder to keep track of, so branching needs a reason. */
        const val BRANCH_COST = 0.3

        /** The side to move will probably take something, but not certainly. */
        const val CAPTURE_HOPE = 0.5
        const val CAPTURE_FEAR = 0.7
        const val CHECK_BONUS = 0.3

        /** Half-moves before the ground goes that it starts to count, enough to bring a few pieces in. */
        const val FORESIGHT = 8
        const val STRANDED = 0.5

        /** How much of a fading piece still counts: its side can save it, at the cost of a move. */
        const val FADING = 0.6
    }
}

/**
 * What the capture [move] wins for its side, or 0 if it takes nothing: the piece taken, and with
 * Possession or Looking Glass also what the capturer gains or loses by changing. A half counts for half.
 */
internal fun GameState.captureWorth(move: Move): Double {
    val mover = pieceAt(move.from) ?: return 0.0
    val taken = capturedBy(move) ?: return 0.0
    val crosses = !move.isSpatial
    // What the Looking Glass makes of the capturer, whether or not the piece it takes is really there.
    val swap = typeAfter(mover, taken = null, promotion = null, crosses).value - mover.type.value
    if (Mode.POSSESSION !in modes) {
        // En passant, which lands on an empty square, counts as a pawn's worth.
        return mover.presence * ((pieceAt(move.to)?.let { it.type.value * it.presence } ?: 1.0) + swap)
    }
    // It only becomes what it takes if both pieces are really there.
    val change = typeAfter(mover, taken, move.promotion, crosses, landsOnLastRank(move)).value - mover.type.value
    return mover.presence * (taken.presence * (taken.type.value + change) + (1 - taken.presence) * swap)
}

/** How likely the piece is to really be there. */
private val Piece.presence: Double get() = if (isHalf) 0.5 else 1.0
