package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.GameState

/** One question and its answer. [problem] is why the turn couldn't be played, if it couldn't. */
class Exchange(val prompt: String, val reply: Reply, val problem: String?)

/** What a model played in the end. */
internal sealed interface Answer {
    /** A legal turn, not submitted yet. */
    class Turn(val state: GameState) : Answer
    data object Illegal : Answer
    data object CutOff : Answer
    data object Refused : Answer
}

/** Asks for a turn, the same way for puzzles and games. */
internal object Asking {
    private const val TRIES = 2

    /** Has [model] do [task] in [state]. A turn that can't be played gets one more try, told only what was wrong. */
    fun turn(model: Model, task: String, state: GameState): Pair<Answer, List<Exchange>> {
        val messages = mutableListOf(Message(false, "$task\n\n${PositionText.describe(state)}"))
        val exchanges = ArrayList<Exchange>()
        repeat(TRIES) {
            val prompt = messages.last().text
            val reply = model.ask(Rules.SYSTEM, messages.toList())
            val read = if (reply.stop == Stop.COMPLETE) TurnReader.read(state, reply.text) else null
            exchanges += Exchange(prompt, reply, (read as? ReadTurn.Wrong)?.problem)
            when {
                reply.stop == Stop.CUT_OFF -> return Answer.CutOff to exchanges
                reply.stop == Stop.REFUSED -> return Answer.Refused to exchanges
                read is ReadTurn.Legal -> return Answer.Turn(read.state) to exchanges
                read is ReadTurn.Wrong -> {
                    // Providers refuse empty messages.
                    messages += Message(true, reply.text.ifBlank { "(no answer)" })
                    messages += Message(false, Rules.retry(read.problem))
                }
            }
        }
        return Answer.Illegal to exchanges
    }
}
