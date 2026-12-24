package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.GameState
import com.andreaserick.multiversechess.engine.MoveText
import com.andreaserick.multiversechess.engine.Notation
import com.andreaserick.multiversechess.engine.ReadMove

/** What a model's answer says to play. */
sealed interface ReadTurn {
    /** A complete, legal turn: its moves are played in [state], which isn't submitted yet. */
    class Legal(val state: GameState) : ReadTurn

    /** Why the turn can't be played, in words that name no legal move. */
    class Wrong(val problem: String) : ReadTurn
}

/** Finds the turn in a model's answer and plays it. */
object TurnReader {
    private val TURN = Regex("""(?im)^[^\w\n]*TURN[^\w\n:]*:(.*)$""")

    fun read(state: GameState, reply: String): ReadTurn {
        val line = TURN.findAll(reply.replace("\r", "")).lastOrNull()
        // Some models put the moves on the line below.
        val text = line?.let { it.groupValues[1].plain().ifEmpty { reply.replace("\r", "").substring(it.range.last + 1).trimStart().lineSequence().first().plain() } }
        val moves = text.orEmpty().split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        if (moves.isEmpty()) return ReadTurn.Wrong("the answer has no line that starts with \"TURN:\" and lists the moves.")
        var played = state
        for (move in moves) {
            played = when (val read = MoveText.read(played, move)) {
                is ReadMove.Ok -> read.state
                is ReadMove.Wrong -> return ReadTurn.Wrong(read.problem)
            }
        }
        if (!played.canSubmit) {
            val missing = played.mandatoryTimelines.joinToString(" and ") { "L${Notation.timelineLabel(it)}" }
            return ReadTurn.Wrong("it doesn't move on every board in the present: $missing still needs a move.")
        }
        if (played.isInCheck(state.sideToMove)) return ReadTurn.Wrong("it leaves one of your kings where it can be captured.")
        return ReadTurn.Legal(played)
    }

    private fun String.plain(): String = replace("*", "").replace("`", "").trim().trimEnd('.')
}
