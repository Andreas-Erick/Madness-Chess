package com.andreaserick.multiversechess.engine

/**
 * [made], a board just made at half-move [t] by playing [before], as it's added to the game. Every
 * new board goes through here, also those made to see what would happen, and this is the only place
 * where a mode may change what a move leaves: from the two boards and the time alone, and never on
 * a board that exists. The search for a legal turn relies on that ([WholeTurnSearch]).
 *
 * First faded pieces go ([withoutFaded]), then what can't stay falls ([crumbled]), and then pieces left
 * hanging turn on their side ([betrayed]).
 */
internal fun GameState.finished(before: Board, made: Board, t: Int): Board = betrayed(before, crumbled(withoutFaded(made, t), t), t)

/** [timeline] with one more board, as if the player to move there passed. */
internal fun GameState.passed(timeline: Timeline): Timeline =
    timeline.appended(finished(timeline.last, timeline.last.with(emptyList()), timeline.end + 1))
