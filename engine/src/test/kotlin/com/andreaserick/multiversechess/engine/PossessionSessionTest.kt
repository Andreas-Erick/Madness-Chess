package com.andreaserick.multiversechess.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Possession in a whole game: taking moves back, saving, the Inferno and playing online. */
class PossessionSessionTest {
    private fun session(vararg rows: String, modes: Set<Mode> = setOf(Mode.POSSESSION)): GameSession =
        GameSession(GameMode(modes = modes), state = GameState(mapOf(0 to Timeline(0, 0, listOf(Board.parse(*rows)))), Side.WHITE, modes = modes))

    private operator fun GameSession.get(square: String): Piece? = state.timelines.getValue(0).last[Square.parse(square)]

    private fun GameSession.move(from: String, to: String): GameSession {
        val t = state.timelines.getValue(0).end
        val next = tap(Pos.of(0, t, from)).tap(Pos.of(0, t, to))
        assertEquals(state.turnMoves.size + 1, next.state.turnMoves.size, "$from-$to is legal")
        return next
    }

    private fun moved(type: PieceType, side: Side = Side.WHITE) = Piece(type, side, moved = true)

    /** White's pawn on d4 can take the queen on e5. */
    private val pawnTakesQueen = session("k.......", "........", "........", "....q...", "...P....", "........", "........", ".......K")

    @Test
    fun `undoing a capture gives the piece its old type back`() {
        val taken = pawnTakesQueen.move("d4", "e5")
        assertEquals(moved(PieceType.QUEEN), taken["e5"])
        for (undone in listOf(taken.undo(), taken.submit().undo().undo())) {
            assertEquals(moved(PieceType.PAWN), undone["d4"])
            assertEquals(Piece(PieceType.QUEEN, Side.BLACK), undone["e5"])
        }
    }

    @Test
    fun `a game saved after a capture, in the middle of the turn or later, keeps the new type`() {
        val taken = pawnTakesQueen.move("d4", "e5")
        for (session in listOf(taken, taken.submit())) {
            val restored = assertNotNull(SavedGame.decode(SavedGame.encode(session)))
            assertEquals(session.mode, restored.mode)
            assertEquals(moved(PieceType.QUEEN), restored["e5"])
            assertNull(restored["d4"])
        }
        assertEquals(moved(PieceType.PAWN), assertNotNull(SavedGame.decode(SavedGame.encode(taken))).undo()["d4"])
    }

    @Test
    fun `a piece goes to the Inferno as what it was when it was taken`() {
        val start = session("k..r....", "...p....", "........", "........", "........", "........", "........", "...Q...K", modes = setOf(Mode.INFERNO, Mode.POSSESSION))
        val pawn = start.move("d1", "d7").submit()
        assertEquals(moved(PieceType.PAWN), pawn["d7"])
        val taken = pawn.move("d8", "d7")
        assertEquals(listOf(Soul(PieceType.PAWN, Side.BLACK), Soul(PieceType.PAWN, Side.WHITE)), taken.souls)
        assertEquals(1, taken.souls.last().trials)
        assertEquals(moved(PieceType.PAWN, Side.BLACK), taken["d7"])
    }

    @Test
    fun `both devices have the same boards after every event, with all three modes`() {
        var changed = 0
        var measured = 0
        var freed = 0
        for (game in 0 until 20) {
            val random = Random(500 + game)
            val mode = GameMode(variant = Variant.entries[game % Variant.entries.size], timelineLimit = 2, modes = setOf(Mode.INFERNO, Mode.QUANTUM, Mode.POSSESSION))
            // Each device has a seed of its own; only the rolls they're both sent may count.
            var white = GameSession(mode.copy(onlineSide = Side.WHITE), seed = 1)
            var black = GameSession(mode.copy(onlineSide = Side.BLACK), seed = 2)
            fun send(sender: Side, event: OnlineEvent) {
                val received = assertNotNull(OnlineEvent.decode(OnlineEvent.encode(event)))
                val roll = random.nextLong()
                white = assertNotNull(white.applyEvent(received, sender, roll), "game $game: white refuses $received")
                black = assertNotNull(black.applyEvent(received, sender, roll), "game $game: black refuses $received")
                assertEquals(white.state.timelines.mapValues { it.value.boards }, black.state.timelines.mapValues { it.value.boards }, "game $game after $received")
                assertEquals(white.souls, black.souls, "game $game after $received")
            }
            for (turn in 0 until 16) {
                val side = white.state.sideToMove
                fun mover() = if (side == Side.WHITE) white else black
                mover().souls.indices.firstOrNull { mover().canFree(it) }?.takeIf { random.nextBoolean() }?.let { soul ->
                    mover().free(soul)?.let { send(side, OnlineEvent.Free(soul, assertNotNull(it.returned))); freed++ }
                }
                val before = mover().state
                val moves = quantumTurn(before, random) ?: break
                val played = moves.fold(before, GameState::apply)
                changed += before.changesIn(played)
                measured += played.measurements.size
                val splits = moves.withIndex().mapNotNull { (i, move) -> move.split?.let { i to it } }.toMap()
                send(side, OnlineEvent.Turn(moves.map { it.from to it.to }, Outcome.Ongoing, false, splits))
            }
        }
        assertTrue(changed > 20 && measured > 20 && freed > 5, "$changed captures could change a piece, $measured measurements, $freed freed")
    }
}
