package com.andreaserick.multiversechess.engine

/** An optional rule that changes the game, each making it one level madder. [key] names it in saves and to the relay. */
enum class Mode {
    /** Taken pieces go to the [Inferno], where their owner can win them back by solving puzzles. */
    INFERNO,

    /** Pieces can split into two halves, only one of which is really there (see [GameState.splitsFrom] and [settle]). */
    QUANTUM,

    /** A piece that captures becomes the type it took (see [typeAfter]). */
    POSSESSION,

    /** A piece that lands on another board is swapped for its [PieceType.reflection] (see [typeAfter]). */
    LOOKING_GLASS,

    /** Boards lose their outer squares as turns go by, and what stands on them falls (see [Crumbling]). */
    CRUMBLING,

    /** A piece left attacked and undefended goes over to the other side (see [waverers]). */
    TREACHERY,

    /** A piece taken in the past fades from the present (see [paradoxes]). */
    PARADOX,

    /** Each player sees only what their pieces can reach (see [Sight]). It changes nothing but that. */
    AMNESIA;

    val key: String get() = name.lowercase()
}
