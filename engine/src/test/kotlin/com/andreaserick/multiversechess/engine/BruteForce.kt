package com.andreaserick.multiversechess.engine

import kotlin.random.Random

/**
 * Looks for a legal turn the slow way, to compare the real search with: every move of
 * [GameState.allMoves] in every order, any number of them, leaving nothing out because it couldn't
 * help. Whether a turn is legal is only asked once it's finished, with the full check.
 * Throws [BudgetExceeded] past [cap] positions.
 */
internal class BruteForce(private val cap: Int) {
    fun hasLegalTurn(state: GameState): Boolean {
        val seen = HashSet<Set<List<Long>>>()

        fun search(at: GameState): Boolean {
            if (!seen.add(at.touchedSince(state))) return false
            if (seen.size > cap) throw BudgetExceeded()
            if (at.canSubmit && !at.isInCheck(at.sideToMove)) return true
            return at.allMoves().any { search(at.apply(it)) }
        }
        return search(state)
    }

    /** The timelines this turn's moves changed, which tell its positions apart. */
    private fun GameState.touchedSince(start: GameState): Set<List<Long>> =
        timelines.values.filter { start.timelines[it.index] !== it }.mapTo(HashSet()) { timeline ->
            listOf(timeline.index.toLong(), timeline.start.toLong(), timeline.boards.size.toLong()) +
                timeline.boards.takeLast(2).map { it.fingerprint() }
        }
}

/** One board with a king and two or three other pieces a side, few enough for [BruteForce] to settle what follows. */
internal fun randomPosition(random: Random): GameState {
    val free = (0 until 64).map { Square(it % 8, it / 8) }.shuffled(random).toMutableList()
    val pieces = ArrayList<Pair<Square, Piece>>()
    for (side in Side.entries) {
        pieces += free.removeAt(0) to Piece(PieceType.KING, side, moved = true)
        repeat(2 + random.nextInt(2)) {
            val type = RANDOM_PIECES.random(random)
            val square = free.first { type != PieceType.PAWN || it.y in 1..6 }
            free -= square
            pieces += square to Piece(type, side, moved = true)
        }
    }
    val board = Board.parse(*Array(8) { "........" }).with(pieces)
    return GameState(mapOf(0 to Timeline(0, 0, listOf(board))), Side.WHITE, timelineLimit = random.nextInt(4))
}

private val RANDOM_PIECES =
    listOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT, PieceType.UNICORN, PieceType.DRAGON, PieceType.PAWN)

/** [state] after a random legal turn that leans toward travel and captures, or null if none was found. */
internal fun randomStep(state: GameState, random: Random): GameState? {
    val order = { at: GameState, moves: List<Move> ->
        moves.associateWith { move ->
            (if (move.isSpatial) 0 else 2) + (if (at.capturedBy(move) != null) 1 else 0) + random.nextInt(3)
        }.entries.shuffled(random).sortedByDescending { it.value }.map { it.key }
    }
    return try {
        TurnWalker(3_000, maxOptionalMoves = 1, order = order).walk(state) { true }?.submit()
    } catch (_: BudgetExceeded) {
        null
    }
}
