package com.andreaserick.multiversechess.ui

import androidx.compose.ui.graphics.Color
import com.andreaserick.multiversechess.engine.Mode

/** How each mode is named and shown. */
internal val Mode.label: String
    get() = when (this) {
        Mode.INFERNO -> "Inferno"
        Mode.QUANTUM -> "Quantum"
        Mode.POSSESSION -> "Possession"
    }

/** What the menu says a mode does. */
internal val Mode.summary: String
    get() = when (this) {
        Mode.INFERNO -> "Taken pieces go to the Inferno. Solve puzzles there, while the game goes on, to win them back."
        Mode.QUANTUM -> "A piece can split and stand in two places at once. Attack one and chance decides which was real."
        Mode.POSSESSION -> "A piece that captures becomes what it took. A pawn that takes a queen is a queen, and a queen that takes a pawn is a pawn."
    }

internal val Mode.colour: Color
    get() = when (this) {
        Mode.INFERNO -> Palette.inferno
        Mode.QUANTUM -> Palette.quantum
        Mode.POSSESSION -> Palette.possession
    }

/** The modes of a game as they follow its other settings in a line, such as " · Inferno · Quantum". */
internal fun ruleNames(modes: Set<Mode>): String = Mode.entries.filter { it in modes }.joinToString("") { " · ${it.label}" }

/** The modes of a game as a sentence names them, such as "the Inferno, Quantum and Possession". */
internal fun namesInSentence(modes: Set<Mode>): String {
    val names = Mode.entries.filter { it in modes }.map { if (it == Mode.INFERNO) "the Inferno" else it.label }
    return if (names.size < 2) names.joinToString() else names.dropLast(1).joinToString() + " and " + names.last()
}

/** Why a game with a friend can't start when the relay doesn't know [modes]. */
internal fun unknownToServer(modes: Set<Mode>): String =
    "The game server doesn't know ${namesInSentence(modes)} yet. Switch ${if (modes.size == 1) "it" else "them"} off to play a friend."
