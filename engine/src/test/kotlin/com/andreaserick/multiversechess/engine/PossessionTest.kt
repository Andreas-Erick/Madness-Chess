package com.andreaserick.multiversechess.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** With Possession, a piece that captures becomes the type it took. */
class PossessionTest {
    /** Pieces such as "Pd4" (White) and "qe5" (Black), none of which has moved. */
    private fun board(vararg pieces: String) = Board.parse(*Array(8) { "........" }).with(
        pieces.map { p ->
            val side = if (p[0].isUpperCase()) Side.WHITE else Side.BLACK
            Square.parse(p.drop(1)) to Piece(PieceType.entries.first { it.letter == p[0].uppercaseChar() }, side)
        },
    )

    private fun position(board: Board, side: Side = Side.WHITE, modes: Set<Mode> = setOf(Mode.POSSESSION)) =
        GameState(mapOf(0 to Timeline(0, side.ordinal, listOf(board))), side, modes = modes)

    private fun withKings(vararg pieces: String) = position(board("Kh1", "kh8", *pieces))

    private operator fun GameState.get(square: String): Piece? = timelines.getValue(0).last[Square.parse(square)]

    private fun moved(type: PieceType, side: Side = Side.WHITE) = Piece(type, side, moved = true)

    @Test
    fun `a pawn that takes a queen is a queen`() {
        val after = withKings("Pd4", "qe5").move("d4", "e5")
        assertEquals(moved(PieceType.QUEEN), after["e5"])
        assertNull(after["d4"])
    }

    @Test
    fun `a queen that takes a pawn is a pawn, and can promote again`() {
        val after = withKings("Qd1", "pd7").move("d1", "d7")
        assertEquals(moved(PieceType.PAWN), after["d7"])
        val later = after.submit().turns("h8h7").move("d7", "d8")
        assertEquals(moved(PieceType.QUEEN), later["d8"])
    }

    @Test
    fun `a king never changes`() {
        assertEquals(moved(PieceType.KING), withKings("rh2").move("h1", "h2")["h2"])
    }

    @Test
    fun `a royal queen never changes, a common king does`() {
        val state = position(board("Yd1", "Ce1", "rd7", "re2", "yh8"))
        assertEquals(moved(PieceType.ROYAL_QUEEN), state.move("d1", "d7")["d7"])
        assertEquals(moved(PieceType.ROOK), state.move("e1", "e2")["e2"])
    }

    @Test
    fun `capturing beats promoting`() {
        val state = withKings("Pa7", "nb8")
        assertEquals(moved(PieceType.KNIGHT), state.move("a7", "b8")["b8"])
        assertEquals(moved(PieceType.QUEEN), state.move("a7", "a8")["a8"])
    }

    @Test
    fun `en passant counts as a capture`() {
        val after = position(board("Kh1", "kh8", "Pe5", "wd7"), Side.BLACK).turns("d7d5").move("e5", "d6")
        assertEquals(moved(PieceType.BRAWN), after["d6"])
        assertNull(after["d5"])
    }

    @Test
    fun `a rook made by possession can't castle`() {
        val state = position(board("Ke1", "Rh1", "Nb3", "ra1", "ke8")).move("b3", "a1").submit().turns("e8e7")
        assertEquals(moved(PieceType.ROOK), state["a1"])
        val castles = state.legalMovesFrom(Pos.of(0, 2, "e1")).filter { it.castleRook != null }
        assertEquals(listOf(Pos.of(0, 2, "g1")), castles.map { it.to })
    }

    @Test
    fun `the past isn't changed`() {
        val past = board("Kh1", "kh8", "na1")
        val state = GameState(
            mapOf(0 to Timeline(0, 0, listOf(past, board("Kh1", "kh8"), board("Kh1", "kh8", "Ra1")))),
            Side.WHITE, modes = setOf(Mode.POSSESSION),
        )
        val after = state.travel(Pos.of(0, 2, "a1"), Pos.of(0, 0, "a1"))
        assertEquals(moved(PieceType.KNIGHT), after.boardAt(1, 1)?.get(Square.parse("a1")))
        assertSame(past, after.boardAt(0, 0))
        assertEquals(Piece(PieceType.KNIGHT, Side.BLACK), past[Square.parse("a1")])
    }

    @Test
    fun `without the mode nothing changes`() {
        val state = position(board("Kh1", "kh8", "Pd4", "qe5"), modes = emptySet())
        assertEquals(moved(PieceType.PAWN), state.move("d4", "e5")["e5"])
    }

    @Test
    fun `with Quantum, a capture still to be measured shows the piece unchanged`() {
        val half = Piece(PieceType.KNIGHT, Side.BLACK, moved = true, pair = 1)
        val board = board("Kh1", "kh8", "Pa7", "Rd1", "Re1", "qe5")
            .with(listOf("b8", "d5").map { Square.parse(it) to half })
        val state = position(board, modes = setOf(Mode.QUANTUM, Mode.POSSESSION))
        assertEquals(moved(PieceType.ROOK), state.move("d1", "d5")["d5"])
        assertEquals(moved(PieceType.QUEEN), state.move("a7", "b8")["b8"])
        // Nothing is in doubt about this one.
        assertEquals(moved(PieceType.QUEEN), state.move("e1", "e5")["e5"])
    }

    /** What the capture [from]-[to] can leave besides the kings, over many seeds. */
    private fun results(from: String, to: String, halves: Pair<Piece, List<String>>, vararg pieces: String): Set<Map<String, Piece>> {
        val board = board("Kh1", "kh8", *pieces).with(halves.second.map { Square.parse(it) to halves.first })
        val open = position(board, modes = setOf(Mode.QUANTUM, Mode.POSSESSION)).move(from, to)
        return (0L until 200L).mapTo(HashSet()) { seed ->
            open.settle(seed).state.timelines.getValue(0).last.pieces()
                .filter { !it.second.type.isRoyal }.associate { (square, piece) -> square.toString() to piece }
        }
    }

    private fun half(type: PieceType, side: Side) = Piece(type, side, moved = true, pair = 1)

    @Test
    fun `taking a half changes the piece only if it was there`() {
        assertEquals(
            setOf(
                mapOf("d5" to moved(PieceType.QUEEN)),
                mapOf("d5" to moved(PieceType.ROOK), "a5" to moved(PieceType.QUEEN, Side.BLACK)),
            ),
            results("d1", "d5", half(PieceType.QUEEN, Side.BLACK) to listOf("d5", "a5"), "Rd1"),
        )
    }

    @Test
    fun `a half that captures changes only if it was there itself, and its twin never does`() {
        assertEquals(
            setOf(
                mapOf("g5" to moved(PieceType.KNIGHT)),
                mapOf("g5" to Piece(PieceType.KNIGHT, Side.BLACK), "f1" to moved(PieceType.BISHOP)),
            ),
            results("c1", "g5", half(PieceType.BISHOP, Side.WHITE) to listOf("c1", "f1"), "ng5"),
        )
    }

    @Test
    fun `a pawn that takes a half on the last rank promotes if it wasn't there`() {
        assertEquals(
            setOf(
                mapOf("b8" to moved(PieceType.KNIGHT)),
                mapOf("b8" to moved(PieceType.QUEEN), "c6" to moved(PieceType.KNIGHT, Side.BLACK)),
            ),
            results("a7", "b8", half(PieceType.KNIGHT, Side.BLACK) to listOf("b8", "c6"), "Pa7"),
        )
    }

    @Test
    fun `nothing becomes royal by taking a royal piece`() {
        val state = withKings()
        for (royal in listOf(PieceType.KING, PieceType.ROYAL_QUEEN)) {
            val taken = Piece(royal, Side.BLACK)
            assertEquals(PieceType.ROOK, state.typeAfter(moved(PieceType.ROOK), taken, promotion = null))
            assertEquals(PieceType.PAWN, state.typeAfter(moved(PieceType.PAWN), taken, promotion = null))
        }
    }

    @Test
    fun `in random games of every variant, no pawn is stuck and no royal piece comes or goes`() {
        for (variant in Variant.entries) {
            var changed = 0
            for (game in 0 until 6) {
                val random = Random(variant.ordinal * 100 + game)
                var state = GameState.initial(variant, timelineLimit = if (game % 2 == 0) null else 2, modes = setOf(Mode.POSSESSION))
                for (turn in 0 until 30) {
                    for (move in state.allMoves()) {
                        val message = "$variant game $game turn $turn: $move"
                        val before = checkNotNull(state.pieceAt(move.from)).type
                        val arrived = state.arrived(move).type
                        assertEquals(before.isRoyal, arrived.isRoyal, message)
                        if (before.isRoyal) assertEquals(before, arrived, message)
                        val taken = state.capturedBy(move)
                        if (taken != null && !before.isRoyal) assertEquals(taken.type, arrived, message)
                        for ((l, timeline) in state.apply(move).timelines) {
                            if (timeline === state.timelines[l]) continue
                            assertTrue(timeline.last.pieces().none { (at, piece) -> piece.type.isPawnLike && (at.y == 0 || at.y == 7) }, message)
                        }
                        if (state.changesPiece(move)) changed++
                    }
                    state = randomStep(state, random)?.submit() ?: break
                }
            }
            assertTrue(changed >= 200, "$variant: only $changed captures changed a piece")
        }
    }
}
