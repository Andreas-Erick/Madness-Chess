package com.andreaserick.multiversechess.engine

object Notation {
    fun timelineLabel(l: Int): String = if (l > 0) "+$l" else "$l"

    /** Full-turn number shown to players (boards at half-moves 0 and 1 are turn 1). */
    fun turnNumber(t: Int): Int = t / 2 + 1

    fun boardLabel(l: Int, t: Int): String = "(L${timelineLabel(l)} T${turnNumber(t)})"

    /** What measuring a half found, e.g. `Measured (L0 T3) Nf6: not there, so it's on d5`. */
    fun describe(collapse: Collapse): String {
        val half = "${boardLabel(collapse.tested.l, collapse.tested.t)} ${collapse.piece.type.letter}${collapse.tested.square}"
        return "Measured $half: " + if (collapse.found) "it was there" else "not there, so it's on ${collapse.twin}"
    }

    /**
     * Describes [move] as played in [before], e.g. `(L0 T1) Ng1-f3` or `(L0 T3) Nb1 → (L0 T2) c3`.
     * A promotion ends in what it makes, as `=Q`; so does a capture or a crossing that changes the piece.
     */
    fun describe(before: GameState, move: Move): String {
        val piece = before.pieceAt(move.from) ?: return "?"
        val origin = boardLabel(move.from.l, move.from.t)
        if (move.castleRook != null) return "$origin " + if (move.to.x == 6) "O-O" else "O-O-O"
        val letter = if (piece.type == PieceType.PAWN) "" else piece.type.letter.toString()
        if (move.split != null) return "$origin $letter${move.from.square} splits to ${move.to.square} and ${move.split}"
        val taken = before.capturedBy(move)
        val captures = taken != null
        // A half still to be measured may not be there, so what becomes of the piece isn't known yet.
        val open = piece.isHalf || (Mode.POSSESSION in before.modes && taken != null && taken.isHalf)
        val becomes = before.typeAfter(piece, taken, move.promotion, crosses = !move.isSpatial, before.landsOnLastRank(move)).takeIf { it != piece.type && !open }
        val suffix = becomes?.let { "=${it.letter}" } ?: ""
        return if (move.isSpatial) {
            "$origin $letter${move.from.square}${if (captures) "x" else "-"}${move.to.square}$suffix"
        } else {
            val target = boardLabel(move.to.l, move.to.t)
            "$origin $letter${move.from.square} → $target ${if (captures) "x" else ""}${move.to.square}$suffix"
        }
    }
}
