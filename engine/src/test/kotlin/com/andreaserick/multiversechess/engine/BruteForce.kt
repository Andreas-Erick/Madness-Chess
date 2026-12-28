package com.andreaserick.multiversechess.engine

import kotlin.random.Random

/**
 * Looks for a legal turn the slow way, to compare the real search with: every move of
 * [GameState.allMoves] in every order, and with the Quantum rule every split, any number of them,
 * leaving nothing out because it couldn't help. Whether a turn is legal is only asked once it's finished, with the full check.
 * Throws [BudgetExceeded] past [cap] positions.
 */
internal class BruteForce(private val cap: Int) {
    /** Whether there's a legal turn with at most [extraMoves] moves that don't play a present board. */
    fun hasLegalTurn(state: GameState, extraMoves: Int = Int.MAX_VALUE): Boolean {
        val seen = HashSet<Pair<Set<List<Long>>, Int>>()

        fun search(at: GameState, left: Int): Boolean {
            if (!seen.add(at.touchedSince(state) to left)) return false
            if (seen.size > cap) throw BudgetExceeded()
            if (at.canSubmit && !at.isInCheck(at.sideToMove)) return true
            val present = at.mandatoryTimelines.associateWith { at.timelines.getValue(it).end }
            return (at.allMoves() + at.everySplit()).any { move ->
                val extra = extraMoves != Int.MAX_VALUE && move.from.l !in present && present[move.to.l] != move.to.t
                (!extra || left > 0) && search(at.apply(move), if (extra) left - 1 else left)
            }
        }
        return search(state, extraMoves)
    }

    /** The timelines this turn's moves changed and what it measures, which tell its positions apart. */
    private fun GameState.touchedSince(start: GameState): Set<List<Long>> =
        timelines.values.filter { start.timelines[it.index] !== it }.mapTo(HashSet()) { timeline ->
            listOf(timeline.index.toLong(), timeline.start.toLong(), timeline.boards.size.toLong()) +
                timeline.boards.takeLast(2).map { it.fingerprint() }
        }.also { touched -> measurements.mapTo(touched) { it.fingerprints() } }
}

/** Every way the side to move can split a piece. */
internal fun GameState.everySplit(): List<Move> = playableTimelines().flatMap { timeline ->
    timeline.last.pieces().flatMap { (square, _) ->
        val from = Pos(timeline.index, timeline.end, square.x, square.y)
        val squares = splitsFrom(from)
        squares.flatMapIndexed { i, a -> squares.drop(i + 1).map { b -> checkNotNull(splitMove(from, a, b)) } }
    }
}

/** One board with a king and two or three other pieces a side, few enough for [BruteForce] to settle what follows. */
internal fun randomPosition(random: Random, modes: Set<Mode> = emptySet()): GameState {
    val free = (0 until 64).map { Square(it % 8, it / 8) }.shuffled(random).toMutableList()
    val pieces = ArrayList<Pair<Square, Piece>>()
    for (side in Side.entries) {
        pieces += free.removeAt(0) to Piece(PieceType.KING, side, moved = true)
        repeat(2 + random.nextInt(2)) {
            val type = RANDOM_PIECES.random(random)
            val square = free.first { type != PieceType.PAWN || it.y in 1..6 }
            free -= square
            pieces += square to Piece(type, side, moved = true)
        }
    }
    val board = Board.parse(*Array(8) { "........" }).with(pieces)
    return GameState(mapOf(0 to Timeline(0, 0, listOf(board))), Side.WHITE, timelineLimit = random.nextInt(4), modes = modes)
}

/**
 * A position built so that a legal turn, if there is one, takes extra moves: on timeline 0, in the
 * present, the king is mated on its own board. Two to four more timelines of either player, some
 * dormant, some ahead of the present, hold a few pieces to branch with. With the Quantum rule the
 * king has a knight, which often saves it by splitting: from c2, onto a3 and e1. Then some boards
 * also hold two halves. One start in four is a move or two into the turn.
 */
internal fun matedPresent(random: Random, modes: Set<Mode>): GameState {
    val quantum = Mode.QUANTUM in modes
    val pieces = if (quantum) RANDOM_PIECES - PieceType.QUEEN - PieceType.ROOK else RANDOM_PIECES
    fun board(count: Int): Board {
        val squares = (0 until 64).map { Square(it % 8, it / 8) }.shuffled(random).iterator()
        return EMPTY.with(List(count) {
            val type = pieces.random(random)
            var square = squares.next()
            while (type == PieceType.PAWN && square.y !in 1..6) square = squares.next()
            square to Piece(type, if (random.nextInt(4) > 0) Side.WHITE else Side.BLACK, moved = true)
        })
    }
    fun Board.withHalves(): Board {
        if (!quantum || random.nextBoolean()) return this
        val half = Piece(listOf(PieceType.KNIGHT, PieceType.BISHOP, PieceType.ROOK).random(random), if (random.nextInt(4) > 0) Side.WHITE else Side.BLACK, moved = true, pair = 1)
        return with((0 until 64).map { Square(it % 8, it / 8) }.filter { this[it] == null }.shuffled(random).take(2).map { it to half })
    }
    fun place(square: String, type: PieceType, side: Side) = Square.parse(square) to Piece(type, side, moved = true)
    val mated = EMPTY.with(
        listOf(place("a1", PieceType.KING, Side.WHITE), place("a8", PieceType.ROOK, Side.BLACK), place("b8", PieceType.ROOK, Side.BLACK)) +
            if (quantum) listOf(place("h1", PieceType.ROOK, Side.BLACK), place(listOf("c2", "f3", "h8").random(random), PieceType.KNIGHT, Side.WHITE)) else emptyList(),
    )
    val others = 4 - random.nextInt(5) / 2
    val ours = maxOf(0, random.nextInt(6) - 4).coerceAtMost(others - 1)
    val timelines = (ours - others..ours).associateWith { l ->
        if (l == 0) return@associateWith Timeline(0, 4, listOf(mated.withHalves()))
        val end = when {
            // A timeline only White's second new one wakes, which would end the turn.
            l < -ours - 2 && random.nextInt(3) > 0 -> listOf(1, 3).random(random)
            // White can play most of the others, mostly ahead of the present.
            random.nextInt(4) > 0 -> listOf(2, 4, 6, 6, 8).random(random)
            else -> 1 + random.nextInt(6)
        }
        val length = 1 + random.nextInt(minOf(3, end + 1))
        Timeline(l, end - length + 1, List(length) { i -> board(if (i == length - 1) 1 + random.nextInt(2) else random.nextInt(2)).withHalves() }, parent = 0)
    }
    val limit = listOf(null, 0, 1, 2, 3, 4).random(random)?.coerceAtLeast(ours)
    val state = GameState(timelines, Side.WHITE, timelineLimit = limit, modes = modes)
    // Every turn starts with a present board to play.
    if (state.mandatoryTimelines.isEmpty()) return matedPresent(random, modes)
    val start = if (random.nextBoolean()) state else state.mirrored()
    if (random.nextInt(4) > 0) return start
    return (0..random.nextInt(2)).fold(start) { at, _ ->
        at.allMoves().map { at.apply(it) }.filter { !it.isInCheck(it.sideToMove) }.randomOrNull(random) ?: at
    }
}

/** The same position with the players swapped. */
internal fun GameState.mirrored() = GameState(
    timelines.values.associate { timeline ->
        val boards = timeline.boards.map { board ->
            EMPTY.with(board.pieces().map { (square, piece) -> Square(square.x, 7 - square.y) to piece.copy(side = piece.side.opponent) })
        }
        -timeline.index to Timeline(-timeline.index, timeline.start + 1, boards, timeline.parent)
    },
    sideToMove.opponent, timelineLimit = timelineLimit, modes = modes,
)

private val EMPTY = Board.parse(*Array(8) { "........" })

private val RANDOM_PIECES =
    listOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT, PieceType.UNICORN, PieceType.DRAGON, PieceType.PAWN)

/** [state] after a random legal turn, still to submit, that leans toward travel and captures, or null if none was found. */
internal fun randomStep(state: GameState, random: Random): GameState? {
    val order = { at: GameState, moves: List<Move> ->
        moves.associateWith { move ->
            (if (move.isSpatial) 0 else 2) + (if (at.capturedBy(move) != null) 1 else 0) + random.nextInt(3)
        }.entries.shuffled(random).sortedByDescending { it.value }.map { it.key }
    }
    return try {
        TurnWalker(3_000, maxOptionalMoves = 1, order = order).walk(state) { true }
    } catch (_: BudgetExceeded) {
        null
    }
}

/** A random legal turn with the Quantum rule that likes to split, to travel, and to give halves something to do, or null if none was found. */
internal fun quantumTurn(state: GameState, random: Random): List<Move>? = try {
    TurnWalker(
        1_500, maxOptionalMoves = 1,
        extraMoves = { s -> if (random.nextInt(3) == 0) s.everySplit().shuffled(random).take(3) else emptyList() },
        order = { s, moves ->
            moves.map { move ->
                val lively = checkNotNull(s.pieceAt(move.from)).isHalf || s.pieceAt(move.to) != null
                move to (if (move.split != null) 2 else 0) + (if (lively) 2 else 0) + (if (move.isSpatial) 0 else 1) + random.nextInt(4)
            }.shuffled(random).sortedByDescending { it.second }.map { it.first }
        },
    ).walk(state) { true }?.turnMoves
} catch (_: BudgetExceeded) {
    null
}

/** The board [move] puts its piece on. */
internal fun GameState.reached(move: Move): BoardId {
    val l = if (move.branches(this)) (apply(move).timelines.keys - timelines.keys).single() else move.to.l
    return BoardId(l, move.to.t + 1)
}

/** The piece [move] puts on its destination, as it stands there afterwards, with every half it measures really there. */
internal fun GameState.arrived(move: Move): Piece {
    val after = apply(move)
    val at = reached(move)
    val measured = after.measurements.drop(measurements.size).singleOrNull()
    val board = if (measured == null) after.boardAt(at.l, at.t) else measured.results.single { it.moverReal && it.targetReal }.boards[at]
    return checkNotNull(checkNotNull(board)[move.to.square])
}

/** Whether [move] makes its piece another type than it would be in a game without modes. */
internal fun GameState.changesPiece(move: Move): Boolean =
    arrived(move).type != (move.promotion ?: pieceAt(move.from)?.type)

/** How many of the moves of [turn], begun from this position, change a piece by a rule of a mode. */
internal fun GameState.changesIn(turn: GameState): Int {
    var at = this
    return turn.turnMoves.count { move -> at.changesPiece(move).also { at = at.apply(move) } }
}

/** The same position with every board [by] half-moves later, finished as its rules say then: for The Crumbling, whose squares go with time. */
internal fun GameState.later(by: Int): GameState = copy(
    timelines = timelines.mapValues { (l, timeline) ->
        Timeline(l, timeline.start + by, timeline.boards.mapIndexed { i, board -> crumbled(board, timeline.start + by + i) }, timeline.parent)
    },
)

/** The same position with about one in four of its pieces fading, but royal ones and halves. */
internal fun GameState.someFading(random: Random): GameState = copy(
    timelines = timelines.mapValues { (l, timeline) ->
        val fading = timeline.last.pieces().filter { (_, piece) -> !piece.type.isRoyal && !piece.isHalf && random.nextInt(4) == 0 }
        Timeline(l, timeline.start, timeline.boards.dropLast(1) + timeline.last.with(fading.map { (square, piece) -> square to piece.copy(fading = true) }, timeline.last.enPassant), timeline.parent)
    },
)

/** A few half-moves before one of the falls of The Crumbling. */
internal fun beforeAFall(random: Random): Int = listOf(14, 16, 18, 34, 36, 38).random(random)

/** How many pieces [move] makes fall, on the boards it adds: those that a game without The Crumbling would still have there. */
internal fun GameState.fallsWith(move: Move): Int {
    fun GameState.count() = apply(move).timelines.values.sumOf { timeline ->
        if (this@fallsWith.timelines[timeline.index]?.end == timeline.end) 0 else timeline.last.pieces().size
    }
    return GameState(timelines, sideToMove, turnMoves, timelineLimit, modes - Mode.CRUMBLING, measurements).count() - count()
}

/** What The Crumbling leaves true of every board: nothing but royal pieces on missing squares, no pawn on the last rank, no half alone. */
internal fun GameState.assertCrumbled(at: String) {
    for (timeline in timelines.values) for ((i, board) in timeline.boards.withIndex()) {
        val t = timeline.start + i
        for ((square, piece) in board.pieces()) {
            // Written down apart from the engine: rings go at half-moves 20 and 40.
            val gone = if (t < 20) 0 else if (t < 40) 1 else 2
            val there = square.x in gone..7 - gone && square.y in gone..7 - gone
            check(there || piece.type.isRoyal) { "$at: $piece on $square, which is gone on L${timeline.index} at $t" }
            val last = if (piece.side == Side.WHITE) 7 - gone else gone
            check(!piece.type.isPawnLike || square.y != last) { "$at: $piece on the last rank at $square on L${timeline.index} at $t" }
        }
        check(measurements.isNotEmpty() || Quantum.isConsistent(board)) { "$at: a half without its twin on L${timeline.index} at $t" }
    }
}
