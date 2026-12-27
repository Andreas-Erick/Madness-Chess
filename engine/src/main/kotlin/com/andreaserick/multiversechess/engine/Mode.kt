package com.andreaserick.multiversechess.engine

/** An optional rule that changes the game, each making it one level madder. [key] names it in saves and to the relay. */
enum class Mode {
    /** Taken pieces go to the [Inferno], where their owner can win them back by solving puzzles. */
    INFERNO,

    /** Pieces can split into two halves, only one of which is really there (see [GameState.splitsFrom] and [settle]). */
    QUANTUM,

    /** A piece that captures becomes the type it took (see [typeAfter]). */
    POSSESSION;

    val key: String get() = name.lowercase()
}
