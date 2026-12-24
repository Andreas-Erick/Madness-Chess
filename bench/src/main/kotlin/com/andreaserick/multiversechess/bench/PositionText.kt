package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.BOARD_SIZE
import com.andreaserick.multiversechess.engine.Board
import com.andreaserick.multiversechess.engine.GameState
import com.andreaserick.multiversechess.engine.Notation
import com.andreaserick.multiversechess.engine.PieceType
import com.andreaserick.multiversechess.engine.Side
import com.andreaserick.multiversechess.engine.Timeline

/**
 * A whole position in words, for the side to move. Past boards are in it, since pieces can travel
 * to them, and so is what a board's letters can't show but decides which moves are legal.
 */
object PositionText {
    fun describe(state: GameState): String = buildString {
        val side = state.sideToMove
        val must = state.mandatoryTimelines
        val may = state.playableTimelines().map { it.index } - must.toSet()
        appendLine("You play ${side.displayName}. The present is turn ${Notation.turnNumber(state.present)}, ${Side.toMoveAt(state.present).displayName} to move.")
        appendLine("You must move on: ${boards(state, must)}.")
        appendLine("You may also move on: ${boards(state, may)}.")
        val limit = state.timelineLimit
        if (limit == null) {
            appendLine("There is no limit on how many timelines a player may create.")
        } else {
            appendLine("Each player may create at most $limit timelines. White has created ${state.whiteTimelines}, Black ${state.blackTimelines}.")
        }
        appendLine("On the boards, White's pieces are upper case and Black's lower case: K king, Q queen, R rook, B bishop, N knight, P pawn.")
        for (l in state.timelineIndices) {
            val timeline = state.timelines.getValue(l)
            appendLine()
            appendLine(heading(state, timeline))
            for (t in timeline.start..timeline.end) {
                val latest = if (t == timeline.end) " (latest)" else ""
                appendLine()
                appendLine("Board L${Notation.timelineLabel(l)} T${Notation.turnNumber(t)}, ${Side.toMoveAt(t).displayName} to move$latest:")
                append(rows(timeline.boardAt(t)!!))
            }
            append(unmoved(timeline.last))
            timeline.last.enPassant?.let { appendLine("En passant is possible on $it.") }
        }
    }.trimEnd()

    private fun boards(state: GameState, timelines: List<Int>): String =
        timelines.joinToString { l -> "L${Notation.timelineLabel(l)} T${Notation.turnNumber(state.timelines.getValue(l).end)}" }.ifEmpty { "none" }

    private fun heading(state: GameState, timeline: Timeline): String {
        val parts = buildList {
            if (timeline.index == 0) add("the original") else add("created by ${if (timeline.index > 0) "White" else "Black"}")
            timeline.parent?.let { add("branched from L${Notation.timelineLabel(it)}") }
            add(if (state.isActive(timeline.index)) "active" else "inactive")
        }
        return "Timeline L${Notation.timelineLabel(timeline.index)} (${parts.joinToString()})"
    }

    private fun rows(board: Board): String = buildString {
        for ((i, row) in board.toString().lines().withIndex()) appendLine("${BOARD_SIZE - i} $row")
        appendLine("  abcdefgh")
    }

    /** The pawns that can still take a double step, and the kings and rooks that can still castle. */
    private fun unmoved(board: Board): String = buildString {
        for (side in Side.entries) {
            val squares = board.pieces()
                .filter { (_, piece) -> piece.side == side && !piece.moved && piece.type in CARES }
                .joinToString(" ") { it.first.toString() }
            appendLine("Not moved yet, ${side.displayName}: ${squares.ifEmpty { "none" }} (pawns, kings and rooks)")
        }
    }

    private val CARES = setOf(PieceType.PAWN, PieceType.KING, PieceType.ROOK)
}
