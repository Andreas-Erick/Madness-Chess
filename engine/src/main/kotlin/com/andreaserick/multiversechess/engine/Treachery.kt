package com.andreaserick.multiversechess.engine

/**
 * Treachery ([Mode.TREACHERY]): a piece that wavers when its side plays its board, and still does
 * on the board that makes, goes over to the other side there. It wavers while a piece of the other
 * side attacks it and none of its own defends it, both on its own board only. Royal pieces never
 * turn, and neither do halves.
 *
 * All pieces are judged at once, before any of them turns. A piece that has turned can give check
 * straight away, so a turn that lets that happen isn't legal.
 */
fun GameState.waverers(board: Board, t: Int): List<Square> {
    if (!treachery) return emptyList()
    val side = Side.toMoveAt(t)
    return board.pieces().filter { (square, piece) -> piece.side == side && wavers(board, square, piece, t) }.map { it.first }
}

private fun GameState.wavers(board: Board, square: Square, piece: Piece, t: Int): Boolean {
    if (piece.type.isRoyal || piece.isHalf) return false
    val gone = if (crumbling) Crumbling.ringsGone(t) else 0
    return board.isAttackedSpatially(square, piece.side.opponent, gone) && !board.isAttackedSpatially(square, piece.side, gone)
}

/** [made] at half-move [t] by playing [before], once the pieces that wavered on both have turned. A pawn that has nowhere to go on its new side is a queen. */
internal fun GameState.betrayed(before: Board, made: Board, t: Int): Board {
    if (!treachery) return made
    val turned = turncoats(before, made, t)
    if (turned.isEmpty()) return made
    return made.with(
        turned.map { square ->
            val piece = made[square]!!
            val side = piece.side.opponent
            val type = if (piece.type.isPawnLike && square.y == lastRank(side, t)) PieceType.QUEEN else piece.type
            square to piece.copy(type = type, side = side, moved = true)
        },
        made.enPassant,
    )
}

/** Where a piece stood still on [before] and [made] and wavered on both. */
private fun GameState.turncoats(before: Board, made: Board, t: Int): List<Square> {
    val side = Side.toMoveAt(t - 1)
    return made.pieces().filter { (square, piece) ->
        piece.side == side && before[square] == piece && wavers(made, square, piece, t) && wavers(before, square, piece, t - 1)
    }.map { it.first }
}

/** The pieces that go over to the other side as [move] is played, as they were, and where they stand on the boards it makes. */
fun GameState.betrayedBy(move: Move): List<Pair<Pos, Piece>> {
    if (!treachery) return emptyList()
    val after = apply(move)
    // What a measurement leaves isn't known yet.
    if (after.measurements.size > measurements.size) return emptyList()
    return after.timelineIndices.map { after.timelines.getValue(it) }.filter { timelines[it.index] !== it }.flatMap { timeline ->
        val before = timelines[timeline.index]?.last ?: boardAt(move.to.l, move.to.t)!!
        timeline.last.pieces().mapNotNull { (square, piece) ->
            val was = before[square]
            // The mover may have landed on a piece of the other side.
            val turned = was != null && was.side == sideToMove && piece.side != sideToMove
            if (turned) Pos(timeline.index, timeline.end, square.x, square.y) to was else null
        }
    }
}
