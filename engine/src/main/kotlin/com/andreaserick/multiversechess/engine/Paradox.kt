package com.andreaserick.multiversechess.engine

/**
 * The Paradox ([Mode.PARADOX]): a piece taken in the past can't have a future. If it has stood on
 * the same square ever since on the timeline it was taken from, it starts to fade there, on the
 * latest board, when the turn ends ([paradoxes]). It's gone from the next board its own side makes
 * by playing that one ([withoutFaded]), unless it's the piece that moves: then it's safe.
 *
 * Until it's gone it stands, blocks, captures and gives check as before. So nothing about the
 * turn that causes it depends on it, and what follows is part of the board ([Piece.fading]).
 */
internal fun GameState.paradoxes(missed: Set<Move> = emptySet()): List<Pos> {
    if (Mode.PARADOX !in modes) return emptyList()
    return turnMoves.filter { !it.isSpatial && it !in missed }.mapNotNull { move ->
        val timeline = timelines.getValue(move.to.l)
        val taken = timeline.boardAt(move.to.t)!![move.to.square] ?: return@mapNotNull null
        // On the board the move made, if that's on this timeline, the piece that took it stands there.
        val since = timeline.boards.drop(move.to.t - timeline.start).map { it[move.to.square] }
        val stayed = since.all { it != null && it.type == taken.type && it.side == taken.side }
        val now = timeline.last[move.to.square]
        if (!stayed || taken.type.isRoyal || now == null || now.isHalf) null else move.to.copy(t = timeline.end)
    }.distinct()
}

/** This position, its turn over, with the pieces its moves erased in the past starting to fade; [missed] are those that turned out to take nothing. */
internal fun GameState.withParadoxes(missed: Set<Move>): GameState = paradoxes(missed).fold(this) { state, pos ->
    state.withPiece(pos, state.pieceAt(pos)!!.copy(fading = true))
}

/** [made] at half-move [t] without the fading pieces of the side that has just played it. One that moved isn't fading any more. */
internal fun withoutFaded(made: Board, t: Int): Board {
    val side = Side.toMoveAt(t - 1)
    val faded = ArrayList<Pair<Square, Piece?>>()
    made.forEachPiece { x, y, piece -> if (piece.fading && piece.side == side) faded += Square(x, y) to null }
    return if (faded.isEmpty()) made else made.with(faded, made.enPassant)
}

/** The fading pieces that [move] leaves behind to vanish, and where they stand on the boards it plays. */
fun GameState.vanishingBy(move: Move): List<Pair<Pos, Piece>> {
    if (Mode.PARADOX !in modes) return emptyList()
    val played = listOf(BoardId(move.from.l, move.from.t), BoardId(move.to.l, move.to.t)).distinct()
    val moved = listOfNotNull(move.from, move.castleRook?.let { move.from.copy(x = it.first.x, y = it.first.y) })
    return played.flatMap { id ->
        boardAt(id.l, id.t)!!.pieces().map { (square, piece) -> Pos(id.l, id.t, square.x, square.y) to piece }
            .filter { (pos, piece) -> piece.fading && piece.side == sideToMove && pos !in moved }
    }
}
