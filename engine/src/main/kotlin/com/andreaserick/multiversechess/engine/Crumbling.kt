package com.andreaserick.multiversechess.engine

/**
 * The Crumbling ([Mode.CRUMBLING]): boards lose their outermost ring of squares at each of two
 * turns, until the 4 by 4 squares in the middle are left. Which squares are there depends only on a
 * board's own time, so boards in the past stay as they were, and every timeline crumbles alike.
 *
 * What stands on a square that goes falls and is gone, except a royal piece: the ground holds under
 * it until it moves away, but for nothing else. All of this happens as a board is made (see
 * [GameState.finished]), and never to a board that exists.
 */
object Crumbling {
    /** The turns from which one more ring of squares is gone. */
    val TURNS = listOf(11, 21)

    /** Turns during which the squares about to go are shown cracked. */
    private const val WARNING_TURNS = 2

    /** How many rings of squares are gone from boards at half-move [t]. */
    fun ringsGone(t: Int): Int = TURNS.count { t >= firstHalfMove(it) }

    /** Whether the square at file [x] and rank [y] is there on boards at half-move [t]. */
    fun isThere(x: Int, y: Int, t: Int): Boolean = ringOf(x, y) >= ringsGone(t)

    /** Half-moves from [t] until the square is gone: 0 if it is already, or null if it always stays. */
    fun halfMovesLeft(x: Int, y: Int, t: Int): Int? = TURNS.getOrNull(ringOf(x, y))?.let { (firstHalfMove(it) - t).coerceAtLeast(0) }

    /** Whether the square is still there at [t], but shown cracked as it goes soon. */
    fun isCracked(x: Int, y: Int, t: Int): Boolean = halfMovesLeft(x, y, t).let { it != null && it in 1..WARNING_TURNS * 2 }

    private fun firstHalfMove(turn: Int): Int = (turn - 1) * 2

    /** 0 for a square on the board's edge, 1 for one next to those, and so on. */
    private fun ringOf(x: Int, y: Int): Int = minOf(minOf(x, y), BOARD_SIZE - 1 - maxOf(x, y))
}

/** Whether boards at half-move [t] have the square at file [x] and rank [y]. A royal piece may still stand where they don't. */
fun GameState.isThere(x: Int, y: Int, t: Int): Boolean = !crumbling || Crumbling.isThere(x, y, t)

/** The last rank for [side]'s pawns on boards at half-move [t], where they promote. */
fun GameState.lastRank(side: Side, t: Int): Int =
    if (crumbling) side.promotionRank - side.rankForward * Crumbling.ringsGone(t) else side.promotionRank

/**
 * [made], a board just made at half-move [t], as it's added to the game: every new board goes
 * through here, also those made to see what would happen. With The Crumbling, what stands on a
 * square that's gone falls, all but royal pieces, and a pawn that now stands on the last rank
 * becomes a queen. If one half of a split piece falls, the other was the real one. (While a
 * measurement is open, a board can show a half without its twin.)
 */
internal fun GameState.finished(made: Board, t: Int): Board {
    if (!crumbling || Crumbling.ringsGone(t) == 0) return made
    fun falls(square: Square, piece: Piece) = !piece.type.isRoyal && !Crumbling.isThere(square.x, square.y, t)
    val changes = ArrayList<Pair<Square, Piece?>>()
    made.forEachPiece { x, y, piece ->
        val square = Square(x, y)
        when {
            falls(square, piece) -> changes += square to null
            piece.isHalf -> if (made.pieces().any { (at, twin) -> at != square && twin.pair == piece.pair && falls(at, twin) }) changes += square to piece.copy(pair = 0)
            piece.type.isPawnLike && y == lastRank(piece.side, t) -> changes += square to piece.copy(type = PieceType.QUEEN, moved = true)
        }
    }
    return if (changes.isEmpty()) made else made.with(changes, made.enPassant)
}

/** [timeline] with one more board, as if the player to move there passed. */
internal fun GameState.passed(timeline: Timeline): Timeline = timeline.appended(finished(timeline.last.with(emptyList()), timeline.end + 1))
