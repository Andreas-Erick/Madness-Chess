package com.andreaserick.multiversechess.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** With The Crumbling, boards lose their outer ring of squares at turn 11 (half-move 20) and the next at turn 21 (half-move 40). */
class CrumblingTest {
    private fun board(vararg pieces: String) = Board.parse(*Array(8) { "........" }).with(
        pieces.map { p ->
            val side = if (p[0].isUpperCase()) Side.WHITE else Side.BLACK
            Square.parse(p.drop(1)) to Piece(PieceType.entries.first { it.letter == p[0].uppercaseChar() }, side)
        },
    )

    private fun position(t: Int, board: Board, vararg modes: Mode, limit: Int? = null) =
        GameState(mapOf(0 to Timeline(0, t, listOf(board))), Side.toMoveAt(t), timelineLimit = limit, modes = setOf(Mode.CRUMBLING, *modes))

    private fun GameState.play(from: String, to: String): GameState {
        val end = timelines.getValue(0).end
        return apply(assertNotNull(moveTo(Pos.of(0, end, from), Pos.of(0, end, to)), "$from-$to"))
    }

    private fun GameState.targets(from: String): Set<String> {
        val end = timelines.getValue(0).end
        return legalMovesFrom(Pos.of(0, end, from)).filter { it.isSpatial }.mapTo(HashSet()) { it.to.square.toString() }
    }

    private fun GameState.latest() = timelines.getValue(0).last
    private fun GameState.on(square: String) = latest()[Square.parse(square)]

    @Test
    fun `the outer ring is gone from turn 11, the next from turn 21, and the middle stays`() {
        fun there(t: Int) = (0 until 64).count { Crumbling.isThere(it % 8, it / 8, t) }
        assertEquals(listOf(64, 64, 36, 36, 16, 16, 16), listOf(0, 19, 20, 39, 40, 41, 400).map(::there))
        assertEquals(listOf(11, 11, 21), listOf(20, 21, 40).map(Notation::turnNumber))
        assertTrue(Crumbling.isThere(1, 1, 20) && !Crumbling.isThere(0, 4, 20) && !Crumbling.isThere(4, 7, 20))
    }

    @Test
    fun `squares are cracked on the two turns before they go`() {
        val a1 = (0..45).filter { Crumbling.isCracked(0, 0, it) }
        assertEquals(listOf(16, 17, 18, 19), a1)
        assertEquals(listOf(36, 37, 38, 39), (0..45).filter { Crumbling.isCracked(1, 6, it) })
        assertTrue((0..45).none { Crumbling.isCracked(3, 3, it) })
    }

    @Test
    fun `pieces on squares that go fall, on every timeline, and royal ones don't`() {
        val before = position(19, board("Ke1", "ke8", "Ra1", "Nb2", "pc7", "qh5", "Yd1", "Ca4", "nc6"))
        val after = before.play("c6", "d4")
        assertEquals(setOf("K e1", "Y d1", "N b2", "p c7", "k e8", "n d4"), after.latest().pieces().mapTo(HashSet()) { (square, piece) ->
            "${if (piece.side == Side.WHITE) piece.type.letter else piece.type.letter.lowercaseChar()} $square"
        })
        // The board it was played from is as it was.
        assertEquals(9, after.boardAt(0, 19)!!.pieces().size)
        assertNull(before.capturedBy(before.moveTo(Pos.of(0, 19, "c6"), Pos.of(0, 19, "d4"))!!))
    }

    @Test
    fun `nothing falls without the mode`() {
        val state = GameState(mapOf(0 to Timeline(0, 19, listOf(board("Ke1", "ke8", "Ra1", "nc6")))), Side.BLACK)
        assertEquals(4, state.play("c6", "a5").latest().pieces().size)
    }

    @Test
    fun `nothing moves to a square that will be gone, though it can still cross one that's there`() {
        // Black's last move before the ring goes: the queen can't stay on the edge, nor go along it.
        assertEquals(
            // The king on the edge is another matter: the ground holds under it, so it can be taken.
            setOf("b2", "c3", "d4", "e5", "f6", "g7", "h1"),
            position(19, board("qa1", "Kh1", "ke8")).targets("a1"),
        )
        // A move earlier the whole edge is open.
        assertTrue(position(18, board("Qa1", "Kh1", "kh8")).targets("a1").containsAll(listOf("a8", "b1", "b2")))
        // Afterwards the edge isn't there at all.
        assertEquals(setOf("b2", "b4", "b5", "b6", "b7", "c3", "d3", "e3", "f3", "g3"), position(20, board("Rb3", "Kd1", "kd8")).targets("b3"))
    }

    @Test
    fun `the ground holds under a king until it moves, and nothing else can land there`() {
        val king = position(20, board("Ke1", "kd6", "Nd3"))
        assertEquals(setOf("d2", "e2", "f2"), king.targets("e1"))
        val moved = king.play("e1", "e2").submit().play("d6", "d5").submit()
        assertFalse("e1" in moved.targets("e2"))
        // Two rings from the edge, it's out of reach of the ground that's left.
        assertEquals(emptySet(), position(40, board("Ke1", "kd6")).targets("e1"))
    }

    @Test
    fun `a king on missing ground can still be attacked, but not across it`() {
        fun attacked(t: Int, vararg pieces: String) = position(t, board("kd6", *pieces)).kingCaptures(Side.BLACK).isNotEmpty()
        // The rook is on the last board with an edge, and could take the king along it.
        assertTrue(attacked(19, "Ke1", "ra1"))
        assertTrue(attacked(21, "Ke1", "re5"))
        assertTrue(attacked(41, "Ke1", "nd3"))
        // Between the king and the rook the ground is gone.
        assertFalse(attacked(41, "Ke1", "re5"))
    }

    @Test
    fun `pawns promote on the last rank that's still there`() {
        fun promotes(t: Int, pawn: String, to: String) = position(t, board("Kd2", "kd5", pawn)).let { state ->
            val move = assertNotNull(state.moveTo(Pos.of(0, t, pawn.drop(1)), Pos.of(0, t, to)))
            assertEquals(move.promotion, state.apply(move).on(to)!!.type.takeIf { it == PieceType.QUEEN })
            assertEquals(move.promotion != null, Notation.describe(state, move).endsWith("=Q"))
            move.promotion != null
        }
        assertFalse(promotes(16, "Pb6", "b7"))
        assertTrue(promotes(20, "Pb6", "b7"))
        assertTrue(promotes(21, "pb3", "b2"))
        assertTrue(promotes(40, "Pf5", "f6"))
        assertTrue(promotes(41, "pf4", "f3"))
    }

    @Test
    fun `a pawn already on what becomes the last rank becomes a queen, and can give check`() {
        val before = position(19, board("Kd2", "kd7", "Pb7", "pc2", "nf5"))
        assertEquals(PieceType.PAWN, before.on("b7")!!.type)
        // Were Black to pass, the new queen would have its king.
        assertTrue(position(18, board("Kd4", "kd7", "Pb7", "Pc2")).play("c2", "c3").submit().threats().isNotEmpty())
        val after = before.play("f5", "e3")
        assertEquals(Piece(PieceType.QUEEN, Side.WHITE, moved = true), after.on("b7"))
        assertEquals(PieceType.QUEEN, after.on("c2")!!.type)
        assertTrue(after.isInCheck(Side.BLACK))
        assertFalse(before.play("d7", "e6").isInCheck(Side.BLACK))
    }

    @Test
    fun `there's no castling once the back rank is going`() {
        fun castles(t: Int) = position(t, board("Ke1", "Rh1", "Ra1", "ke7")).legalMovesFrom(Pos.of(0, t, "e1")).count { it.castleRook != null }
        assertEquals(2, castles(18))
        assertEquals(0, castles(20))
        val black = position(19, board("Ke2", "rh8", "ra8", "ke8"))
        assertTrue(black.legalMovesFrom(Pos.of(0, 19, "e8")).none { it.castleRook != null })
    }

    @Test
    fun `en passant goes on where the squares are there`() {
        val state = GameState(
            mapOf(0 to Timeline(0, 20, listOf(board("Kd2", "kd8", "Pb5", "Pg5").with(listOf(Square.parse("c5") to Piece(PieceType.PAWN, Side.BLACK, moved = true)), Square.parse("c6"))))),
            Side.WHITE, modes = setOf(Mode.CRUMBLING),
        )
        val after = state.play("b5", "c6")
        assertNull(after.on("c5"))
        assertEquals(PieceType.PAWN, after.on("c6")!!.type)
    }

    @Test
    fun `the past keeps its squares, for as long as it's the past`() {
        val state = GameState(
            mapOf(0 to Timeline(0, 16, List(4) { board("Kd2", "kd7") } + board("Kd2", "kd7", "Rb4"))),
            Side.WHITE, modes = setOf(Mode.CRUMBLING),
        )
        // Straight back in time to a board of turn 9 or 10. The first still has a board to be on afterwards; the edge there counts too.
        val back = assertNotNull(state.moveTo(Pos.of(0, 20, "b4"), Pos.of(0, 18, "b4")))
        assertEquals(PieceType.ROOK, state.apply(back).boardAt(1, 19)!![Square.parse("b4")]!!.type)
        val queen = GameState(
            mapOf(0 to Timeline(0, 16, listOf(board("Kd2", "kd7"), board("Kd2", "kd7"), board("Kd2", "kd7"), board("Kd2", "kd7"), board("Kd2", "kd7", "Qb4")))),
            Side.WHITE, modes = setOf(Mode.CRUMBLING),
        )
        val edge = assertNotNull(queen.moveTo(Pos.of(0, 20, "b4"), Pos.of(0, 18, "a4")))
        assertEquals(PieceType.QUEEN, queen.apply(edge).boardAt(1, 19)!![Square.parse("a4")]!!.type)
        // At home the edge is gone.
        assertNull(queen.moveTo(Pos.of(0, 20, "b4"), Pos.of(0, 20, "a4")))
    }

    @Test
    fun `with Possession, taking a pawn on the last rank makes a queen`() {
        val state = position(20, board("Kd2", "kd5", "Rb3", "pb7", "pg6"), Mode.POSSESSION)
        val move = assertNotNull(state.moveTo(Pos.of(0, 20, "b3"), Pos.of(0, 20, "b7")))
        assertEquals("(L0 T11) Rb3xb7=Q", Notation.describe(state, move))
        assertEquals(PieceType.QUEEN, state.apply(move).on("b7")!!.type)
        // Rook gone, queen gained, pawn taken.
        assertEquals(5.0, state.captureWorth(move))
        assertEquals(PieceType.PAWN, position(18, board("Kd2", "kd5", "Rb3", "pb7"), Mode.POSSESSION).play("b3", "b7").on("b7")!!.type)
    }

    @Test
    fun `when one half falls the other becomes whole, and when both do both are gone`() {
        val half = Piece(PieceType.BISHOP, Side.WHITE, moved = true, pair = 1)
        val other = half.copy(pair = 2)
        val start = position(19, board("Kd2", "kd7").with(listOf("a4" to half, "c4" to half, "h1" to other, "h2" to other).map { Square.parse(it.first) to it.second }), Mode.QUANTUM)
        val after = start.play("d7", "d6")
        assertTrue(after.measurements.isEmpty())
        assertEquals(half.copy(pair = 0), after.on("c4"))
        assertEquals(3, after.latest().pieces().size)
        after.assertCrumbled("after")
        // A half that moves away as its twin falls was the real one too.
        val moving = position(19, board("Kd2", "kd7").with(listOf("a4", "c4").map { Square.parse(it) to half.copy(side = Side.BLACK) }), Mode.QUANTUM).play("c4", "d5")
        assertEquals(Piece(PieceType.BISHOP, Side.BLACK, moved = true), moving.on("d5"))
        assertEquals(3, moving.latest().pieces().size)
    }

    @Test
    fun `a half that's measured and falls is found nowhere`() {
        val half = Piece(PieceType.ROOK, Side.WHITE, moved = true, pair = 1)
        val start = position(19, board("Kd2", "kd7", "qc6").with(listOf("a4", "c4").map { Square.parse(it) to half }), Mode.QUANTUM)
        val taken = start.play("c6", "c4")
        val measurement = taken.measurements.single()
        for (result in measurement.results) {
            val board = result.boards.values.single()
            assertEquals(PieceType.QUEEN, board[Square.parse("c4")]!!.type)
            assertEquals(3, board.pieces().size)
            assertEquals(result.targetReal, result.taken != null)
        }
    }

    @Test
    fun `a freed piece returns only where it won't fall, and a pawn not on the last rank`() {
        val state = position(18, board("Kd2", "kd7"), Mode.INFERNO)
        for (type in listOf(PieceType.ROOK, PieceType.PAWN, PieceType.KNIGHT)) {
            val square = assertNotNull(Inferno.returnSquare(state, Piece(type, Side.WHITE, moved = true))).square
            assertTrue(square.x in 1..6 && square.y in 1..6, "$type on $square")
            if (type == PieceType.PAWN) assertTrue(square.y in 2..5, "$square")
        }
        assertEquals(0, assertNotNull(Inferno.returnSquare(position(16, board("Kd2", "kd7"), Mode.INFERNO), Piece(PieceType.KNIGHT, Side.WHITE))).y)
    }

    @Test
    fun `the computer brings its pieces in from the edge, and its rules are told to an AI`() {
        // The rook is lost unless it moves now.
        val state = position(18, board("Kd2", "ke7", "Rb1", "Pc3", "pf6"))
        val moves = assertNotNull(ComputerPlayer(Random(1), thinkMillis = 60_000, candidates = 60, deepened = 4, replies = 40, threads = 1).chooseTurn(state))
        val landed = moves.fold(state, GameState::apply).latest().pieces().single { it.second.type == PieceType.ROOK }.first
        assertTrue(landed.x in 1..6 && landed.y in 1..6, "$moves")

        val prompt = AiText.choosePrompt(position(20, board("Kd2", "ke7")), emptyList())
        assertContains(prompt, "This game crumbles")
        assertContains(prompt, "8 ########\n7 #...k..#\n")
        assertFalse("crumbles" in AiText.choosePrompt(GameState.initial(), emptyList()))
    }

    @Test
    fun `a save keeps the mode and what has fallen`() {
        val game = GameSession(GameMode(modes = setOf(Mode.CRUMBLING)), state = GameState.initial(modes = setOf(Mode.CRUMBLING)).later(20))
        val loaded = assertNotNull(SavedGame.decode(SavedGame.encode(game)))
        assertEquals(setOf(Mode.CRUMBLING), loaded.state.modes)
        assertEquals(game.state.latest(), loaded.state.latest())
        // The pawns' ranks are all that's left, and the kings.
        assertEquals(12 + 2, loaded.state.latest().pieces().size)
    }

    /** Random games around both falls, in every variant and with every other mode that changes the boards. */
    @Test
    fun `boards crumble alike in every game, none that exists changes, and the quick check agrees with the full one`() {
        var compared = 0
        var checks = 0
        var fallen = 0
        for (variant in Variant.entries) for (game in 0 until 16) {
            val random = Random(variant.ordinal * 100 + game)
            val modes = setOfNotNull(
                Mode.CRUMBLING, Mode.POSSESSION.takeIf { game and 1 != 0 }, Mode.LOOKING_GLASS.takeIf { game and 2 != 0 }, Mode.QUANTUM.takeIf { game and 4 != 0 },
            )
            var state = GameState.initial(variant, timelineLimit = listOf(null, 1, 4).random(random), modes = modes).later(beforeAFall(random))
            for (turn in 0 until 16) {
                val at = "$variant game $game turn $turn"
                state.assertCrumbled(at)
                val side = state.sideToMove
                val inCheck = state.isInCheck(side)
                for (move in state.allMoves().shuffled(random).take(40)) {
                    val child = state.apply(move)
                    for ((l, timeline) in state.timelines) {
                        assertEquals(timeline.boards, child.timelines.getValue(l).boards.take(timeline.boards.size), "$at: $move")
                    }
                    fallen += state.fallsWith(move)
                    val full = child.isInCheck(side)
                    assertEquals(full, child.isInCheckAfter(state, inCheck), "$at: $move")
                    if (child.measurements.isNotEmpty() && child.canSubmit) {
                        val expected = child.submitOutcomes().onEach { it.state.assertCrumbled("$at: $move") }
                            .flatMapTo(HashSet()) { it.state.kingCaptures(side.opponent).map { m -> m.from to m.to } }
                        assertEquals(expected, child.kingCaptures(side.opponent).mapTo(HashSet()) { it.from to it.to }, "$at: $move")
                    } else if (child.measurements.isEmpty()) {
                        child.assertCrumbled("$at: $move")
                    }
                    compared++
                    if (full) checks++
                }
                state = quantumTurn(state, random)?.fold(state, GameState::apply)?.settle(random.nextLong())?.state ?: break
            }
        }
        println("Compared $compared positions, $checks in check, $fallen pieces fallen")
        assertTrue(compared > 20_000 && checks > 500 && fallen > 5_000, "$compared positions, $checks in check, $fallen fallen")
    }
}
