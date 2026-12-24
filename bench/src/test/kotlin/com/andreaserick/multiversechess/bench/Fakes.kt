package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.GameState
import com.andreaserick.multiversechess.engine.Puzzle
import com.andreaserick.multiversechess.engine.TurnSearch
import com.andreaserick.multiversechess.engine.TurnSearchResult

internal fun reply(text: String, stop: Stop = Stop.COMPLETE) = Reply(text, inputTokens = 100, outputTokens = 10, stop = stop)

/** A model that gives [replies] in order, and keeps what it was asked. */
internal class Scripted(private vararg val replies: Reply) : Model {
    val asked = ArrayList<List<Message>>()

    constructor(vararg texts: String) : this(*texts.map { reply(it) }.toTypedArray())

    override fun ask(system: String, messages: List<Message>): Reply {
        asked += messages
        return replies[asked.size - 1]
    }
}

/** The solved position of [this] puzzle, its turn not submitted yet. */
internal fun Puzzle.solved(): GameState =
    solution.fold(start()) { s, (from, to) -> s.apply(s.legalMovesFrom(from).first { it.to == to }) }

/** The answer that plays the first legal turn found in [state]. */
internal fun anyTurn(state: GameState): String =
    "TURN: " + TurnText.write((TurnSearch(100_000).findLegalTurn(state) as TurnSearchResult.Found).result.turnMoves)
