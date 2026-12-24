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
        val clean = reply.replace("\r", "")
        // Some models put the moves on the line below, or in a block of code there.
        val text = TURN.findAll(clean).lastOrNull()?.let { turn ->
            (sequenceOf(turn.groupValues[1]) + clean.substring(turn.range.last + 1).lineSequence())
                .filter { !it.trim().startsWith("```") }.map { it.plain() }.firstOrNull { it.isNotEmpty() }
        }
        val moves = text.orEmpty().split(',', ';').map { it.trim(*WRAPPING) }.filter { it.isNotEmpty() }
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

    /** Brackets, quotes and spaces around moves. Round brackets can belong to a move: "(L0 T3) c3". */
    private val WRAPPING = charArrayOf('[', ']', '"', '\'', '“', '”', ' ', '\t', '.')

    /** A comment, such as "(king's pawn)", but not a board like "(L0 T3)". */
    private val ASIDE = Regex("""\((?!\s*L\s*[+-]?\d)[^)]*\)""")
    private val UPPER_SQUARE = Regex("[A-H](?=[1-8])")

    /** This line without decoration or comments, and with squares in lower case. */
    private fun String.plain(): String = replace("*", "").replace("`", "").replace(ASIDE, " ")
        .replace(UPPER_SQUARE) { it.value.lowercase() }.trim(*WRAPPING)
}
