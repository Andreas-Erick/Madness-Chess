package com.andreaserick.multiversechess.ui

import androidx.compose.ui.graphics.Color
import com.andreaserick.multiversechess.engine.Mode

/** How each mode is named and shown. */
internal val Mode.label: String
    get() = when (this) {
        Mode.INFERNO -> "Inferno"
        Mode.QUANTUM -> "Quantum"
        Mode.POSSESSION -> "Possession"
        Mode.LOOKING_GLASS -> "Looking Glass"
        Mode.CRUMBLING -> "The Crumbling"
        Mode.TREACHERY -> "Treachery"
        Mode.PARADOX -> "Paradox"
        Mode.AMNESIA -> "Amnesia"
    }

/** What the menu says a mode does. */
internal val Mode.summary: String
    get() = when (this) {
        Mode.INFERNO -> "Taken pieces go to the Inferno. Solve puzzles there, while the game goes on, to win them back."
        Mode.QUANTUM -> "A piece can split and stand in two places at once. Attack one and chance decides which was real."
        Mode.POSSESSION -> "A piece that captures becomes what it took. A pawn that takes a queen is a queen, and a queen that takes a pawn is a pawn."
        Mode.LOOKING_GLASS -> "A piece that moves to another board comes out as its reflection: knights and unicorns swap, and so do rooks and dragons."
        Mode.CRUMBLING -> "Boards lose their outer squares at turns 11 and 21, and what stands there falls. The past stays whole, and the ground holds under a king."
        Mode.TREACHERY -> "A piece you leave attacked and undefended goes over to the other side. Kings are loyal."
        Mode.PARADOX -> "Take a piece in the past and it fades from the present too, unless it's moved on the next turn."
        Mode.AMNESIA -> "You only see the squares your pieces can reach. You're told your king is in danger, but not from where."
    }

internal val Mode.colour: Color
    get() = when (this) {
        Mode.INFERNO -> Palette.inferno
        Mode.QUANTUM -> Palette.quantum
        Mode.POSSESSION -> Palette.possession
        Mode.LOOKING_GLASS -> Palette.lookingGlass
        Mode.CRUMBLING -> Palette.crumbling
        Mode.TREACHERY -> Palette.treachery
        Mode.PARADOX -> Palette.paradox
        Mode.AMNESIA -> Palette.amnesia
    }

/** The modes of a game as they follow its other settings in a line, such as " · Inferno · Quantum". */
internal fun ruleNames(modes: Set<Mode>): String = Mode.entries.filter { it in modes }.joinToString("") { " · ${it.label}" }

/** The modes of a game as a sentence names them, such as "the Inferno, Quantum and Possession". */
internal fun namesInSentence(modes: Set<Mode>): String {
    val names = Mode.entries.filter { it in modes }.map {
        when (it) {
            Mode.INFERNO -> "the Inferno"
            Mode.CRUMBLING -> "the Crumbling"
            else -> it.label
        }
    }
    return if (names.size < 2) names.joinToString() else names.dropLast(1).joinToString() + " and " + names.last()
}

/** What a friend needs to play with [modes] that not every version of the app knows, or null if any will do. */
internal fun friendNeeds(modes: Set<Mode>): String? =
    (modes intersect setOf(Mode.POSSESSION, Mode.LOOKING_GLASS, Mode.CRUMBLING, Mode.TREACHERY, Mode.PARADOX, Mode.AMNESIA)).ifEmpty { null }?.let { "For ${namesInSentence(it)}, your friend needs the latest version of the app." }

/** Why a game with a friend can't start when the relay doesn't know [modes]. */
internal fun unknownToServer(modes: Set<Mode>): String =
    "The game server doesn't know ${namesInSentence(modes)} yet. Switch ${if (modes.size == 1) "it" else "them"} off to play a friend."
