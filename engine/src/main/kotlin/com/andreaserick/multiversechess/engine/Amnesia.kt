package com.andreaserick.multiversechess.engine

/**
 * What the player of [side] sees with Amnesia ([Mode.AMNESIA]): their own pieces, and the squares
 * their pieces could reach as the turn began. The rules know nothing of it: moves, check and
 * endings are about the whole position, and only what's shown to the player is less.
 *
 * It's settled as the turn begins, so trying a move and taking it back shows nothing new. A board
 * made during the turn shows the squares that were seen on the board it was made from.
 */
class Sight internal constructor(val side: Side, private val start: GameState, private val now: GameState) {
    /** For each board some of which can be reached, a bit for each square (file + 8 × rank). */
    private val reached = HashMap<BoardId, Long>()

    init {
        for (timeline in start.timelines.values) timeline.last.forEachPiece { x, y, piece ->
            if (piece.side == side) {
                see(Pos(timeline.index, timeline.end, x, y))
                for (move in start.generateMoves(Pos(timeline.index, timeline.end, x, y), capturesOnly = false)) {
                    see(move.to)
                    // A pawn taken in passing doesn't stand where the move goes.
                    move.enPassantCapture?.let { see(move.to.copy(x = it.x, y = it.y)) }
                }
            }
        }
    }

    private fun see(pos: Pos) {
        reached.merge(pos.boardId, bit(pos.x, pos.y), Long::or)
    }

    private fun bit(x: Int, y: Int): Long = 1L shl (y * BOARD_SIZE + x)

    fun sees(pos: Pos): Boolean = now.pieceAt(pos)?.side == side || (reached[known(pos.boardId)] ?: 0L) and bit(pos.x, pos.y) != 0L

    /** The board that says what's seen on [id]: itself, or for one made during the turn, the one it was made from. */
    private fun known(id: BoardId): BoardId {
        if (start.boardAt(id.l, id.t) != null) return id
        val timeline = now.timelines[id.l] ?: return id
        return BoardId(if (id.t == timeline.start) timeline.parent ?: id.l else id.l, id.t - 1)
    }

    /** The board at [id] without the pieces that aren't seen. */
    fun board(id: BoardId): Board? {
        val board = now.boardAt(id.l, id.t) ?: return null
        val hidden = board.pieces().filter { (square, _) -> !sees(Pos(id.l, id.t, square.x, square.y)) }
        return if (hidden.isEmpty()) board else board.with(hidden.map { it.first to null }, board.enPassant)
    }
}
