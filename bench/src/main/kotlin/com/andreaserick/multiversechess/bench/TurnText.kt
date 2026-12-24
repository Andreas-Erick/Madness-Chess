package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.Move
import com.andreaserick.multiversechess.engine.Notation
import com.andreaserick.multiversechess.engine.Pos

/** Writes turns the way models are asked to, so [TurnReader] can read them back. */
object TurnText {
    fun write(moves: List<Move>): String = moves.joinToString(", ") { move ->
        if (move.isSpatial) {
            "L${Notation.timelineLabel(move.from.l)} ${move.from.square}${move.to.square}"
        } else {
            "${place(move.from)} > ${place(move.to)}"
        }
    }

    private fun place(pos: Pos) = "L${Notation.timelineLabel(pos.l)} T${Notation.turnNumber(pos.t)} ${pos.square}"
}
