package com.andreaserick.multiversechess.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** With Amnesia a player sees their own pieces and what those can reach, and nothing about the game itself changes. */
class AmnesiaTest {
    private val amnesia = GameMode(modes = setOf(Mode.AMNESIA))

    private fun session(vararg rows: String, mode: GameMode = amnesia, t: Int = 0) =
        GameSession(mode, GameState(mapOf(0 to Timeline(0, t, listOf(Board.parse(*rows)))), Side.toMoveAt(t), modes = mode.modes))

    private fun GameSession.move(from: String, to: String): GameSession = state.present.let { tap(Pos.of(0, it, from)).tap(Pos.of(0, it, to)) }

    private fun GameSession.shown(l: Int = 0, t: Int): Set<String> =
        sight!!.board(BoardId(l, t))!!.pieces().map { (square, piece) -> "${if (piece.side == Side.WHITE) piece.type.letter else piece.type.letter.lowercaseChar()}$square" }.toSet()

    @Test
    fun `a player sees their own pieces and what those can reach`() {
        val start = GameSession(amnesia)
        assertEquals(16, start.shown(t = 0).size)
        for (seen in listOf("e1", "e2", "e4", "f3")) assertTrue(start.sight!!.sees(Pos.of(0, 0, seen)), seen)
        for (hidden in listOf("e5", "e8", "d7")) assertFalse(start.sight!!.sees(Pos.of(0, 0, hidden)), hidden)
        // The rook sees as far as the pawn, and nothing past it or beside it.
        val game = session("...k...r", "........", "....p..n", "........", "........", "........", "........", "....R..K")
        assertEquals(setOf("Re1", "Kh1", "pe6"), game.shown(t = 0))
    }

    @Test
    fun `without Amnesia, and once the game is over, everything is seen`() {
        assertNull(GameSession(GameMode()).sight)
        assertNull(GameSession(amnesia).resign().sight)
    }

    @Test
    fun `trying a move shows nothing new, until the turn has ended`() {
        // From e1 the rook would see the queen on e8.
        val open = session("k...q...", "........", "........", "........", "........", "........", "P.......", "K.....R.", mode = GameMode(onlineSide = Side.WHITE, modes = amnesia.modes))
        val tried = open.move("g1", "e1")
        assertEquals(1, tried.state.turnMoves.size)
        assertEquals(setOf("Re1", "Ka1", "Pa2"), tried.shown(t = 1))
        assertEquals(setOf("Re1", "Ka1", "Pa2", "qe8"), tried.submit().shown(t = 1))
        assertEquals(open.shown(t = 0), tried.undo().shown(t = 0))
    }

    @Test
    fun `a pawn that can be taken in passing is seen`() {
        val board = Board.parse("k.......", "...p....", "........", "....P...", "........", "........", "........", "K.......")
        val state = GameState(mapOf(0 to Timeline(0, 1, listOf(board))), Side.BLACK, modes = amnesia.modes)
        val after = state.apply(assertNotNull(state.moveTo(Pos.of(0, 1, "d7"), Pos.of(0, 1, "d5")))).submit()
        assertTrue("pd5" in GameSession(amnesia, after).shown(t = 2))
    }

    @Test
    fun `the king is known to be in danger, but an attacker out of reach isn't shown`() {
        val game = session("....r..k", "........", "........", "........", "........", "........", "........", "R...K...")
        val sight = game.sight!!
        // The king sees one square up its file, and nobody else looks at e8.
        val threat = game.threatsSeen(sight).single()
        assertEquals("e1" to "e8", threat.to.square.toString() to threat.from.square.toString())
        assertFalse(sight.sees(threat.from))
        // That Black's king is attacked is only told where it's seen.
        val other = session("....k...", "........", "........", "........", "........", "........", "........", "....R..K", mode = GameMode(onlineSide = Side.BLACK, modes = amnesia.modes), t = 1)
        assertEquals(1, other.threatsSeen(other.sight).size)
        val white = GameSession(GameMode(onlineSide = Side.WHITE, modes = amnesia.modes), other.state)
        assertEquals(1, white.threatsSeen(white.sight).size)
    }

    @Test
    fun `the move list forgets the other side`() {
        val game = GameSession(amnesia).move("e2", "e4").submit().move("e7", "e5").submit()
        assertEquals(listOf("White: (L0 T1) e2-e4", null), game.remembered(game.sight))
        assertEquals(game.log, game.remembered(null))
        val black = GameSession(amnesia).move("e2", "e4").submit()
        assertEquals(Side.BLACK, black.sight!!.side)
        assertEquals(listOf<String?>(null), black.remembered(black.sight))
    }

    /** Random games with every other mode, from both sides. */
    @Test
    fun `every move is to a square that's seen, nothing else of the other side's is shown, and the game is the same`() {
        var hidden = 0
        var moves = 0
        for (variant in Variant.entries) for (seed in 0 until 32) {
            val random = Random(variant.ordinal * 100 + seed)
            val others = (Mode.entries - Mode.AMNESIA).filterIndexedTo(mutableSetOf()) { i, _ -> seed * 37 shr i and 1 == 0 }
            fun start(modes: Set<Mode>) = GameSession(GameMode(variant = variant, timelineLimit = 4, modes = modes), seed = 5)
            var game = start(others + Mode.AMNESIA)
            var plain = start(others)
            for (turn in 0 until 16) {
                val at = "$variant $seed turn $turn, $others"
                val turnMoves = quantumTurn(game.state, random) ?: break
                for (move in listOf(null) + turnMoves) {
                    if (move != null) {
                        game = game.play(move)
                        plain = plain.play(move)
                    }
                    val sight = assertNotNull(game.sight, at)
                    for (legal in game.state.allMoves()) {
                        moves++
                        assertTrue(sight.sees(legal.from), at)
                        if (game.state.turnMoves.isEmpty()) assertTrue(sight.sees(legal.to), "$at: $legal")
                    }
                    for (timeline in game.state.timelines.values) for ((i, board) in timeline.boards.withIndex()) {
                        val id = BoardId(timeline.index, timeline.start + i)
                        val shown = sight.board(id)!!.pieces().toMap()
                        for ((square, piece) in board.pieces()) {
                            val seen = piece.side == sight.side || sight.sees(Pos(id.l, id.t, square.x, square.y))
                            assertEquals(piece.takeIf { seen }, shown[square], "$at: $id $square")
                            if (!seen) hidden++
                        }
                    }
                }
                game = game.submit()
                plain = plain.submit()
                assertEquals(plain.state.timelines.mapValues { it.value.boards }, game.state.timelines.mapValues { it.value.boards }, at)
                assertEquals(plain.outcome to plain.log, game.outcome to game.log, at)
                if (game.outcome != Outcome.Ongoing) break
            }
        }
        assertTrue(hidden > 100_000 && moves > 50_000, "$hidden hidden, $moves moves")
    }
}
