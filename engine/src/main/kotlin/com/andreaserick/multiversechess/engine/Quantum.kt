package com.andreaserick.multiversechess.engine

import kotlin.math.abs

/**
 * The Quantum rule ([GameMode.quantum]). A piece can split into two halves on its board
 * ([Move.split]), each with the same [Piece.pair] number, of which only one is really there. Halves
 * move, block and give check like whole pieces. One is measured when it's attacked, when it
 * captures and when it leaves its board: a real one becomes whole and its twin vanishes; otherwise
 * it vanishes and its twin becomes whole.
 *
 * What a move measures stays open until the turn is submitted, as a [Measurement] with each result
 * it can have. Nothing else in the turn depends on it: a turn's moves only add boards where the
 * opponent moves next, which the same side's other moves can neither reach nor pass through. Only
 * the test for check looks at the results, since the king must be safe whichever way they fall.
 *
 * Which half is real follows from a seed, the board and the pair ([Tested.isReal]), so playing the
 * same turn again gives the same result, and attacking the other half gives the matching one.
 */
internal object Quantum {
    /** The square of the other half of the pair the piece on [square] belongs to. */
    fun twin(board: Board, square: Square): Square {
        val half = requireNotNull(board[square]) { "No piece on $square" }
        return board.pieces().first { (at, piece) -> at != square && piece.pair == half.pair }.first
    }

    /** The smallest number no pair on [board] has. */
    fun freePair(board: Board): Int {
        val used = HashSet<Int>()
        board.forEachPiece { _, _, piece -> used += piece.pair }
        var pair = 1
        while (pair in used) pair++
        return pair
    }

    /** Whether each pair on [board] is two pieces of one kind and side that can be halves. */
    fun isConsistent(board: Board): Boolean =
        board.pieces().map { it.second }.filter { it.isHalf }.groupBy { it.pair }.values.all { halves ->
            halves.size == 2 && halves[0].type == halves[1].type && halves[0].side == halves[1].side && halves[0].type.canSplit
        }

    /**
     * What [move], played from [source] to [destination] (the same board if it stays there), can
     * turn out to do, or null if it measures nothing. [left] and [reached] are the boards it makes
     * (the same one if it stays). The mover lands as [arrived] if nothing is taken, and as [changed]
     * if the capture happens; its twin, if that's the real half, was the piece all along and never changes.
     */
    fun measure(
        move: Move, source: Board, destination: Board, left: BoardId, reached: BoardId, arrived: Piece, changed: Piece,
    ): Measurement? {
        // Splitting makes halves, and measures none.
        if (move.split != null) return null
        val target = destination[move.to.square]
        val moverTwin = if (arrived.isHalf) twin(source, move.from.square) else null
        val targetTwin = if (target != null && target.isHalf) twin(destination, move.to.square) else null
        // A half that moves to an empty square of its own board isn't disturbed.
        if (targetTwin == null && (moverTwin == null || (move.isSpatial && target == null))) return null

        val whole = arrived.copy(pair = 0)
        val before = source[move.from.square]!!.copy(moved = true, pair = 0)
        fun result(moverReal: Boolean, targetReal: Boolean): Measurement.Result {
            val onSource = ArrayList<Pair<Square, Piece?>>()
            val onDestination = ArrayList<Pair<Square, Piece?>>()
            val collapses = ArrayList<Collapse>()
            onSource += move.from.square to null
            if (moverTwin != null) {
                onSource += moverTwin to if (moverReal) null else before
                collapses += Collapse(before, move.from, moverReal, moverTwin, listOf(at(reached, move.to.square), at(left, moverTwin)))
            }
            if (moverReal) onDestination += move.to.square to if (targetReal) changed.copy(pair = 0) else whole
            if (moverReal && targetTwin != null) {
                val found = target!!.copy(pair = 0)
                onDestination += targetTwin to if (targetReal) null else found
                collapses += Collapse(found, move.to, targetReal, targetTwin, listOf(at(reached, move.to.square), at(reached, targetTwin)))
            }
            val boards = if (move.isSpatial) {
                mapOf(left to source.with(onSource + onDestination))
            } else {
                mapOf(left to source.with(onSource), reached to destination.with(onDestination))
            }
            return Measurement.Result(moverReal, targetReal, boards, collapses, target?.takeIf { moverReal && targetReal }?.copy(pair = 0))
        }

        val results = buildList {
            if (moverTwin != null) add(result(moverReal = false, targetReal = true))
            if (targetTwin != null) add(result(moverReal = true, targetReal = false))
            add(result(moverReal = true, targetReal = true))
        }
        return Measurement(
            move = move,
            mover = moverTwin?.let { Tested(left, arrived.pair, first = isFirst(move.from.square, it)) },
            target = targetTwin?.let { Tested(reached, target!!.pair, first = isFirst(move.to.square, it)) },
            results = results,
        )
    }

    private fun at(board: BoardId, square: Square) = Pos(board.l, board.t, square.x, square.y)

    fun isFirst(square: Square, other: Square): Boolean = square.y * BOARD_SIZE + square.x < other.y * BOARD_SIZE + other.x
}

/** A half being measured, as its move makes [board]: its [pair], and whether it's the [first] of the two on the board. */
data class Tested(val board: BoardId, val pair: Int, val first: Boolean) {
    /** Whether this half is the real one in the game with [seed]: its twin always gives the opposite answer. */
    fun isReal(seed: Long): Boolean {
        var h = seed
        for (v in intArrayOf(board.l, board.t, pair)) {
            // SplitMix64, which spreads every bit of what goes in over the whole result.
            h += v + -0x61c8864680b583ebL
            h = (h xor (h ushr 30)) * -0x40a7b892e31b1a47L
            h = (h xor (h ushr 27)) * -0x6b2fb644ecceee15L
            h = h xor (h ushr 31)
        }
        return (h < 0) == first
    }
}

/** What one [move] measures: the moving half, the half it attacks, or both, and all the [results] that can have. */
class Measurement(val move: Move, val mover: Tested?, val target: Tested?, val results: List<Result>) {
    /**
     * One way it can fall: the [boards] the move makes then, and the piece it takes. With the mover
     * not real, nothing reaches the target, which isn't measured.
     */
    class Result(
        val moverReal: Boolean,
        val targetReal: Boolean,
        val boards: Map<BoardId, Board>,
        val collapses: List<Collapse>,
        val taken: Piece?,
    )

    /** What tells this measurement apart from others: the boards of each result, with their timelines. */
    internal fun fingerprints(): List<Long> = results.flatMap { result -> result.boards.flatMap { (id, board) -> listOf(id.l.toLong(), board.fingerprint()) } }

    /** This measurement with each board it can make finished as the rules of [state] say, [before] giving the one it's made from. */
    internal fun finished(state: GameState, before: (BoardId) -> Board): Measurement = Measurement(
        move, mover, target,
        results.map { result ->
            val boards = result.boards.mapValues { (id, board) -> state.finished(before(id), board, id.t) }
            Result(result.moverReal, result.targetReal, boards, result.collapses, result.taken)
        },
    )

    /** How likely [result] is. */
    fun chance(result: Result): Double =
        (if (mover != null) 0.5 else 1.0) * if (target != null && result.moverReal) 0.5 else 1.0

    fun choose(seed: Long): Result {
        val moverReal = mover?.isReal(seed) ?: true
        val targetReal = !moverReal || target?.isReal(seed) ?: true
        return results.first { it.moverReal == moverReal && it.targetReal == targetReal }
    }
}

/**
 * A half measured: the [piece], the half that was [tested] (where it stood before the move),
 * whether it was [found] there, the square of its [twin], and the squares of the new boards the
 * two halves were or would be on ([shown]).
 */
data class Collapse(val piece: Piece, val tested: Pos, val found: Boolean, val twin: Square, val shown: List<Pos>)

/** A turn submitted: the [state] after it, the halves it measured, and the pieces those took. */
class Settled(val state: GameState, val collapses: List<Collapse>, val taken: List<Piece>)

/** A position a turn can lead to, and how likely it is. */
class WeightedState(val state: GameState, val chance: Double)

/** Most positions [GameState.submitOutcomes] gives for one turn. */
private const val MAX_OUTCOMES = 8

/** The position with each measurement fallen as in [results], ready to submit. */
private fun GameState.with(results: List<Measurement.Result>): GameState {
    val updated = timelines.toMutableMap()
    for (result in results) for ((id, board) in result.boards) {
        val timeline = updated.getValue(id.l)
        updated[id.l] = Timeline(timeline.index, timeline.start, timeline.boards.dropLast(1) + board, timeline.parent)
    }
    return copy(timelines = updated, measurements = emptyList())
}

/** The measured moves that took nothing, as [results] says they fell. */
private fun GameState.missed(results: List<Measurement.Result>): Set<Move> =
    measurements.zip(results).filter { (_, result) -> result.taken == null }.mapTo(HashSet()) { it.first.move }

/** Submits the turn, its measurements falling as [seed] says. */
fun GameState.settle(seed: Long): Settled {
    if (measurements.isEmpty()) return Settled(submit(), emptyList(), emptyList())
    val results = measurements.map { it.choose(seed) }
    return Settled(with(results).passTurn(missed(results)), results.flatMap { it.collapses }, results.mapNotNull { it.taken })
}

/**
 * The positions submitting the turn can lead to, their chances adding up to 1: for a player who
 * can't know how its measurements will fall. With many measurements, only the likeliest.
 */
fun GameState.submitOutcomes(): List<WeightedState> {
    if (measurements.isEmpty()) return listOf(WeightedState(submit(), 1.0))
    var ways = listOf(emptyList<Measurement.Result>() to 1.0)
    for (measurement in measurements) {
        ways = ways.flatMap { (results, chance) -> measurement.results.map { results + it to chance * measurement.chance(it) } }
            .sortedByDescending { it.second }
            .take(MAX_OUTCOMES)
    }
    val total = ways.sumOf { it.second }
    return ways.map { (results, chance) -> WeightedState(with(results).passTurn(missed(results)), chance / total) }
}

/**
 * [GameState.kingCaptures] while measurements are open: every capture of a royal piece that some
 * way they can fall allows. Each line of attack keeps the results it's still possible with, as a
 * set of bits per measurement, and ends when one has none left.
 */
internal fun GameState.kingCapturesWhateverFalls(attacker: Side, firstOnly: Boolean): List<Move> {
    val measuredBy = HashMap<BoardId, Int>()
    measurements.forEachIndexed { i, measurement -> for (id in measurement.results.first().boards.keys) measuredBy[id] = i }
    val anything = IntArray(measurements.size) { (1 shl measurements[it].results.size) - 1 }

    /** The results in [open] for which the board [id] passes [test], or null if there are none. */
    fun narrow(open: IntArray, id: BoardId, test: (Board) -> Boolean): IntArray? {
        val m = measuredBy[id] ?: return open.takeIf { test(boardAt(id.l, id.t)!!) }
        var kept = 0
        measurements[m].results.forEachIndexed { r, result ->
            if (open[m] and (1 shl r) != 0 && test(result.boards.getValue(id))) kept = kept or (1 shl r)
        }
        return if (kept == 0) null else if (kept == open[m]) open else open.copyOf().also { it[m] = kept }
    }

    val found = LinkedHashSet<Move>()
    val limited = atTimelineLimit(attacker)
    for (timeline in playableTimelines(attacker)) {
        val here = BoardId(timeline.index, timeline.end)
        val versions = measuredBy[here]?.let { m -> measurements[m].results.map { it.boards.getValue(here) } } ?: listOf(timeline.last)
        for ((square, type) in versions.flatMap { it.pieces() }.filter { it.second.side == attacker }.map { it.first to it.second.type }.distinct()) {
            fun Board.hasAttacker() = this[square].let { it != null && it.side == attacker && it.type == type }
            val from = Pos(here.l, here.t, square.x, square.y)
            val reach = type.reach
            if (reach == null) {
                // A pawn's captures depend on no square in between, and royal pieces are never in doubt.
                val board = versions.first { it.hasAttacker() }
                val shown = Timeline(timeline.index, timeline.start, timeline.boards.dropLast(1) + board, timeline.parent)
                val state = copy(timelines = timelines + (here.l to shown), measurements = emptyList())
                found += state.generateMoves(from, capturesOnly = true).filter { state.pieceAt(it.to)?.type?.isRoyal == true }
            } else {
                val standing = narrow(anything, here) { it.hasAttacker() } ?: continue
                for (v in reach.directions) {
                    var open = standing
                    var k = 1
                    while (true) {
                        val x = square.x + v.dx * k
                        val y = square.y + v.dy * k
                        if (!Square.isOnBoard(x, y)) break
                        val to = Pos(here.l + v.dl * k, here.t + 2 * v.dt * k, x, y)
                        if (boardAt(to.l, to.t) == null) break
                        val royal = narrow(open, to.boardId) { board -> board[x, y].let { it != null && it.side != attacker && it.type.isRoyal } }
                        val move = Move(from, to)
                        if (royal != null && !(limited && move.branches(this))) found += move
                        // Only a royal piece can stand where the ground is gone, and nothing crosses it.
                        if (!reach.slides || !isThere(x, y, to.t)) break
                        open = narrow(open, to.boardId) { it[x, y] == null } ?: break
                        k++
                    }
                }
            }
            if (firstOnly && found.isNotEmpty()) return found.toList()
        }
    }
    return found.toList()
}

/**
 * Splits that could save a king where no single move does: both halves stand in the way of an
 * attack, on a board that still has to be played. The attacks are those there would be with the
 * other present boards passed, so lines that only open once those are played count too.
 */
internal fun GameState.blockingSplits(): List<Move> {
    if (!quantum || mandatoryTimelines.isEmpty()) return emptyList()
    val passed = timelines.toMutableMap()
    for (l in mandatoryTimelines) passed[l] = passed(timelines.getValue(l))
    return buildList {
        for (l in mandatoryTimelines) {
            val timeline = timelines.getValue(l)
            timeline.last.forEachPiece { x, y, piece ->
                if (piece.side != sideToMove) return@forEachPiece
                val from = Pos(l, timeline.end, x, y)
                val squares = splitsFrom(from)
                if (squares.isEmpty()) return@forEachPiece
                val without = passed + (l to timeline.appended(finished(timeline.last, timeline.last.with(listOf(from.square to null)), timeline.end + 1)))
                val blocks = copy(timelines = without)
                    .kingCaptures(sideToMove.opponent)
                    .flatMapTo(HashSet()) { it.squaresBetween(l, timeline.end + 1) }
                val useful = squares.filter { it in blocks }
                for (i in useful.indices) for (j in i + 1 until useful.size) splitMove(from, useful[i], useful[j])?.let { add(it) }
            }
        }
    }
}

/** The squares of the board of timeline [l] at half-move [t] that this move slides across. */
private fun Move.squaresBetween(l: Int, t: Int): List<Square> {
    val steps = intArrayOf(to.x - from.x, to.y - from.y, (to.t - from.t) / 2, to.l - from.l)
    val length = steps.maxOf { abs(it) }
    if (steps.any { it != 0 && abs(it) != length }) return emptyList()
    return (1 until length).mapNotNull { k ->
        val (dx, dy, dt, dl) = steps.map { it / length * k }
        Square(from.x + dx, from.y + dy).takeIf { from.l + dl == l && from.t + 2 * dt == t }
    }
}
