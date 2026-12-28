package com.andreaserick.multiversechess.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** With Treachery, a piece attacked and undefended when its side plays its board, and still so afterwards, changes sides. */
class TreacheryTest {
    private fun board(vararg pieces: String) = Board.parse(*Array(8) { "........" }).with(
        pieces.map { p ->
            val side = if (p[0].isUpperCase()) Side.WHITE else Side.BLACK
            Square.parse(p.drop(1)) to Piece(PieceType.entries.first { it.letter == p[0].uppercaseChar() }, side)
        },
    )

    private fun position(board: Board, vararg modes: Mode, t: Int = 0) =
        GameState(mapOf(0 to Timeline(0, t, listOf(board))), Side.toMoveAt(t), modes = setOf(Mode.TREACHERY, *modes))

    private fun GameState.play(from: String, to: String): GameState {
        val end = timelines.getValue(0).end
        return apply(assertNotNull(moveTo(Pos.of(0, end, from), Pos.of(0, end, to)), "$from-$to"))
    }

    private fun GameState.latest() = timelines.getValue(0).last
    private fun GameState.on(square: String) = latest()[Square.parse(square)]
    private fun GameState.wavering() = waverers(latest(), timelines.getValue(0).end).map { it.toString() }.toSet()

    @Test
    fun `a piece left attacked and undefended turns, and one that's saved doesn't`() {
        val state = position(board("Kh1", "kh8", "Nc3", "bb4", "Pa2", "Rd1"))
        assertEquals(setOf("c3"), state.wavering())
        val left = state.play("a2", "a3")
        assertEquals(Piece(PieceType.KNIGHT, Side.BLACK, moved = true), left.on("c3"))
        // The board it was left on is as it was.
        assertEquals(Side.WHITE, left.boardAt(0, 0)!![Square.parse("c3")]!!.side)
        // Defended, moved away, or no longer attacked.
        assertEquals(Side.WHITE, state.play("d1", "d3").on("c3")!!.side)
        assertEquals(Side.WHITE, state.play("c3", "b1").on("b1")!!.side)
        assertEquals(Side.WHITE, state.play("c3", "b5").on("b5")!!.side)
        assertEquals(Side.WHITE, position(board("Kh1", "kh8", "Nc3", "bb4", "Ra4")).play("a4", "b4").on("c3")!!.side)
        val other = GameState(state.timelines, Side.WHITE)
        assertEquals(Side.WHITE, other.play("a2", "a3").on("c3")!!.side, "without the mode")
    }

    @Test
    fun `everyone gets a turn to save a piece, and only its own side's play turns it`() {
        // White lets go of the knight with this move: it wavers, but Black plays next, and then White has a turn.
        val let = position(board("Kh1", "kh8", "Nc3", "bb4", "Pb2", "pa7", "qa8")).play("b2", "b3")
        assertEquals(Side.WHITE, let.on("c3")!!.side)
        val after = let.submit().play("a7", "a6")
        assertEquals(Side.WHITE, after.on("c3")!!.side)
        assertEquals(setOf("c3"), after.submit().wavering())
        assertEquals(Side.BLACK, after.submit().play("h1", "g1").on("c3")!!.side)
        // Black's bishop hangs as White plays, and that isn't White's to say.
        assertEquals(Side.BLACK, position(board("Kh1", "kh8", "Ra4", "bb4", "Pg2")).play("g2", "g3").on("b4")!!.side)
    }

    @Test
    fun `all are judged at once, before any turns`() {
        // The knight and the rook hang, and neither defends the other.
        val after = position(board("Kh1", "kh8", "Nc3", "Rd7", "bb4", "bc8", "Pg2")).play("g2", "g3")
        assertEquals(Side.BLACK to Side.BLACK, after.on("c3")!!.side to after.on("d7")!!.side)
        // This one is defended by a piece that turns itself, and so stays.
        val chain = position(board("Kh1", "kh8", "Nd5", "Pc4", "bb3", "rd8", "Pg2")).play("g2", "g3")
        assertEquals(Side.BLACK to Side.WHITE, chain.on("c4")!!.side to chain.on("d5")!!.side)
    }

    @Test
    fun `royal pieces never turn, nor do halves`() {
        val royal = position(board("Kh1", "kh8", "Ya1", "ra8", "Pg2"))
        assertEquals(emptySet(), royal.wavering())
        val half = Piece(PieceType.KNIGHT, Side.WHITE, moved = true, pair = 1)
        val halves = position(board("Kh1", "kh8", "bb4", "Pg2").with(listOf(Square.parse("c3") to half, Square.parse("a7") to half)), Mode.QUANTUM)
        assertEquals(half, halves.play("g2", "g3").on("c3"))
        // Splitting is a way out.
        val whole = position(board("Kh1", "kh8", "bb4", "Nc3"), Mode.QUANTUM)
        val split = whole.apply(assertNotNull(whole.splitMove(Pos.of(0, 0, "c3"), Square.parse("a4"), Square.parse("a2"))))
        assertTrue(split.latest().pieces().filter { it.second.isHalf }.all { it.second.side == Side.WHITE })
    }

    @Test
    fun `a piece that turns can give check, so leaving it isn't legal, and that's told as check`() {
        val state = position(board("Kg1", "kh8", "Nf3", "rf8", "Pa2"))
        val left = state.play("a2", "a3")
        assertTrue(left.isInCheck(Side.WHITE))
        assertEquals(listOf("f3" to "g1"), state.threats().map { it.from.square.toString() to it.to.square.toString() })
        assertFalse(state.play("g1", "g2").isInCheck(Side.WHITE))
        assertFalse(state.play("f3", "d4").isInCheck(Side.WHITE))
    }

    @Test
    fun `a pawn that turns on its new side's last rank is a queen`() {
        val state = position(board("Kg4", "kg7", "Pb2", "rb7"), Mode.CRUMBLING, t = 20)
        assertEquals(Piece(PieceType.QUEEN, Side.BLACK, moved = true), state.play("g4", "g3").on("b2"))
    }

    @Test
    fun `a line of attack or defence ends where the ground is gone`() {
        // The royal queen stands on the edge, which is gone but for the ground under it, and looks along it.
        val state = position(board("Ke4", "kg7", "ya5", "Ya3", "Na4"), Mode.CRUMBLING, t = 20)
        assertFalse(state.latest().isAttackedSpatially(Square.parse("a7"), Side.BLACK, ringsGone = 1))
        assertTrue(state.latest().isAttackedSpatially(Square.parse("a7"), Side.BLACK))
    }

    @Test
    fun `a move into the past leaves what wavered there to turn, on the new timeline only`() {
        val past = board("Kh1", "kh8", "Nc3", "bb4", "Pg2")
        val now = board("Kh1", "kh8", "Bc3", "Pb2", "Pg2", "Ra1")
        val state = GameState(mapOf(0 to Timeline(0, 0, listOf(past, past, now))), Side.WHITE, modes = setOf(Mode.TREACHERY))
        val move = assertNotNull(state.moveTo(Pos.of(0, 2, "g2"), Pos.of(0, 2, "g3")))
        assertTrue(state.betrayedBy(move).isEmpty())
        val back = assertNotNull(state.moveTo(Pos.of(0, 2, "a1"), Pos.of(0, 0, "a1")))
        val after = state.apply(back)
        assertEquals(Side.BLACK, after.boardAt(1, 1)!![Square.parse("c3")]!!.side)
        assertEquals(Side.WHITE, after.boardAt(0, 0)!![Square.parse("c3")]!!.side)
        assertEquals(listOf(Pos.of(1, 1, "c3")), state.betrayedBy(back).map { it.first })
    }

    @Test
    fun `the log says what turns, the computer saves its piece, and an AI is told`() {
        val state = position(board("Kh1", "kh8", "Qc3", "bb4", "Pa2", "Pg2"))
        val game = GameSession(GameMode(modes = state.modes), state)
        assertEquals("White: (L0 T1) a2-a3, queen on c3 turns", game.play(assertNotNull(state.moveTo(Pos.of(0, 0, "a2"), Pos.of(0, 0, "a3")))).log.single())
        val moves = assertNotNull(ComputerPlayer(Random(1), thinkMillis = 60_000, candidates = 60, deepened = 4, replies = 40, threads = 1).chooseTurn(state))
        val after = moves.fold(state, GameState::apply).latest()
        assertEquals(1, after.pieces().count { it.second == Piece(PieceType.QUEEN, Side.WHITE, moved = true) }, "$moves")
        val prompt = AiText.choosePrompt(state, emptyList())
        assertContains(prompt, "This game has treachery")
        assertContains(prompt, "Wavering: Qc3")
        assertFalse("treachery" in AiText.choosePrompt(GameState.initial(), emptyList()))
    }

    /** Random games in every variant and with every other mode that changes the boards. */
    @Test
    fun `no board that exists changes, and the quick check agrees with the full one`() {
        var compared = 0
        var checks = 0
        var turned = 0
        for (variant in Variant.entries) for (game in 0 until 32) {
            val random = Random(variant.ordinal * 100 + game)
            val modes = setOfNotNull(
                Mode.TREACHERY, Mode.POSSESSION.takeIf { game and 1 != 0 }, Mode.LOOKING_GLASS.takeIf { game and 2 != 0 }, Mode.QUANTUM.takeIf { game and 4 != 0 },
                Mode.CRUMBLING.takeIf { game and 8 != 0 },
            )
            var state = GameState.initial(variant, timelineLimit = listOf(null, 1, 4).random(random), modes = modes)
                .let { if (Mode.CRUMBLING in modes) it.later(beforeAFall(random)) else it }
            for (turn in 0 until 20) {
                val at = "$variant game $game turn $turn"
                val side = state.sideToMove
                val inCheck = state.isInCheck(side)
                for (move in state.allMoves().shuffled(random).take(20)) {
                    val child = state.apply(move)
                    for ((l, timeline) in state.timelines) {
                        assertEquals(timeline.boards, child.timelines.getValue(l).boards.take(timeline.boards.size), "$at: $move")
                    }
                    turned += state.betrayedBy(move).size
                    val full = child.isInCheck(side)
                    assertEquals(full, child.isInCheckAfter(state, inCheck), "$at: $move")
                    if (child.measurements.isNotEmpty() && child.canSubmit) {
                        val expected = child.submitOutcomes().flatMapTo(HashSet()) { it.state.kingCaptures(side.opponent).map { m -> m.from to m.to } }
                        assertEquals(expected, child.kingCaptures(side.opponent).mapTo(HashSet()) { it.from to it.to }, "$at: $move")
                    }
                    compared++
                    if (full) checks++
                }
                state = quantumTurn(state, random)?.fold(state, GameState::apply)?.settle(random.nextLong())?.state ?: break
            }
        }
        println("Compared $compared positions, $checks in check, $turned pieces turned")
        assertTrue(compared > 20_000 && checks > 500 && turned > 2_000, "$compared positions, $checks in check, $turned turned")
    }
}
