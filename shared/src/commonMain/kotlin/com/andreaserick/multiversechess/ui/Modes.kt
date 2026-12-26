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
        Mode.POSSESSION -> "A piece that captures becomes what it took. Kings never change."
    }

internal val Mode.colour: Color
    get() = when (this) {
        Mode.INFERNO -> Palette.inferno
        Mode.QUANTUM -> Palette.quantum
        Mode.POSSESSION -> Palette.possession
    }

/** The modes of a game as they follow its other settings in a line, such as " · Inferno · Quantum". */
internal fun ruleNames(modes: Set<Mode>): String = Mode.entries.filter { it in modes }.joinToString("") { " · ${it.label}" }
