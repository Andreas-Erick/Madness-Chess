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
    const val TRIES = 2

    /**
     * Has [model] do [task] in [state]. A turn that can't be played gets one more try, told only what was
     * wrong. [earlier] is what was already asked and answered before a connection was lost, and [save]
     * keeps it before each further try, so losing the connection never wins a model another one.
     */
    fun turn(model: Model, task: String, state: GameState, earlier: List<Exchange>, save: (List<Exchange>) -> Unit): Pair<Answer, List<Exchange>> {
        val messages = mutableListOf(Message(false, "$task\n\n${PositionText.describe(state)}"))
        val exchanges = ArrayList(earlier)
        fun correct(exchange: Exchange) {
            // Providers refuse empty messages.
            messages += Message(true, exchange.reply.text.ifBlank { "(no answer)" })
            messages += Message(false, Rules.retry(exchange.problem!!))
        }
        earlier.forEach(::correct)
        while (exchanges.size < TRIES) {
            val prompt = messages.last().text
            val reply = model.ask(Rules.SYSTEM, messages.toList())
            val read = if (reply.stop == Stop.COMPLETE) TurnReader.read(state, reply.text) else null
            exchanges += Exchange(prompt, reply, (read as? ReadTurn.Wrong)?.problem)
            when {
                reply.stop == Stop.CUT_OFF -> return Answer.CutOff to exchanges
                reply.stop == Stop.REFUSED -> return Answer.Refused to exchanges
                read is ReadTurn.Legal -> return Answer.Turn(read.state) to exchanges
            }
            if (exchanges.size < TRIES) {
                save(exchanges.toList())
                correct(exchanges.last())
            }
        }
        return Answer.Illegal to exchanges
    }
}
