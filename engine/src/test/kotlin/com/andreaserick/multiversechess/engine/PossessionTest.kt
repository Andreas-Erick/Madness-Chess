package com.andreaserick.multiversechess.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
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
            assertEquals(PieceType.ROOK, state.typeAfter(moved(PieceType.ROOK), taken, promotion = null, crosses = false))
            assertEquals(PieceType.PAWN, state.typeAfter(moved(PieceType.PAWN), taken, promotion = null, crosses = false))
        }
    }

    private fun GameState.worth(from: String, to: String): Double =
        captureWorth(legalMovesFrom(Pos.of(0, 0, from)).first { it.to == Pos.of(0, 0, to) })

    @Test
    fun `a capture is worth what it takes and what it makes of the piece`() {
        for ((pieces, move, worth) in listOf(
            Triple(listOf("Pd4", "qe5"), "d4" to "e5", 17.0 to 9.0),
            Triple(listOf("Qd1", "pd7"), "d1" to "d7", -7.0 to 1.0),
            Triple(listOf("rh2"), "h1" to "h2", 5.0 to 5.0),
            Triple(listOf("Qd1"), "d1" to "d2", 0.0 to 0.0),
        )) {
            val state = withKings(*pieces.toTypedArray())
            assertEquals(worth.first, state.worth(move.first, move.second), "with: $move")
            val without = position(state.boardAt(0, 0)!!, modes = emptySet())
            assertEquals(worth.second, without.worth(move.first, move.second), "without: $move")
        }
    }

    @Test
    fun `en passant is worth the pawn taken, and one without the mode`() {
        for ((modes, worth) in listOf(setOf(Mode.POSSESSION) to 3.0, emptySet<Mode>() to 1.0)) {
            val state = position(board("Kh1", "kh8", "Pe5", "wd7"), Side.BLACK, modes).turns("d7d5")
            val capture = state.legalMovesFrom(Pos.of(0, 2, "e5")).first { it.enPassantCapture != null }
            assertEquals(worth, state.captureWorth(capture), "$modes")
        }
    }

    @Test
    fun `a half is worth half, both in what it takes and in what it becomes`() {
        val target = half(PieceType.QUEEN, Side.BLACK)
        val mover = half(PieceType.BISHOP, Side.WHITE)
        val board = board("Kh1", "kh8", "Pa7", "rg5")
            .with(listOf("b8", "d5").map { Square.parse(it) to target })
            .with(listOf("c1", "f1").map { Square.parse(it) to mover })
        val state = position(board, modes = setOf(Mode.QUANTUM, Mode.POSSESSION))
        assertEquals(8.5, state.worth("a7", "b8"))
        // The bishop taking is the half: the rook and becoming one both count only if it's there.
        assertEquals(3.5, state.worth("c1", "g5"))
    }

    private fun computer(candidates: Int = 120) = ComputerPlayer(Random(1), thinkMillis = 60_000, candidates = candidates)

    private fun GameState.chosen(player: ComputerPlayer) =
        checkNotNull(player.chooseTurn(this)).map { "${it.from.square}${it.to.square}" }

    @Test
    fun `the computer takes a free rook with its knight, not a protected pawn with its queen`() {
        val state = withKings("Qd1", "Nb3", "pd5", "pe6", "ra5")
        assertEquals(listOf("b3a5"), state.chosen(computer()))
    }

    @Test
    fun `the computer looks first at the capture that leaves it the most`() {
        // The queen would take the bigger piece, but become it.
        val state = withKings("Qd1", "rd5", "Pg4", "nh5")
        assertEquals(listOf("g4h5"), state.chosen(computer(candidates = 1)))
    }

    @Test
    fun `the computer looks at a capture that loses before a quiet move`() {
        val state = withKings("Qd1", "pd7")
        assertEquals(listOf("d1d7"), state.chosen(computer(candidates = 1)))
    }

    @Test
    fun `the best capture counts what it makes of the piece, and is never below nothing`() {
        assertEquals(17.0, computer().bestCaptureValue(withKings("Pd4", "qe5"), Side.WHITE))
        assertEquals(0.0, computer().bestCaptureValue(withKings("Qd1", "pd7"), Side.WHITE))
    }

    private fun GameState.describe(from: String, to: String): String =
        Notation.describe(this, legalMovesFrom(Pos.of(0, 0, from)).first { it.to == Pos.of(0, 0, to) })

    @Test
    fun `the log shows what a capture made of the piece`() {
        assertEquals("(L0 T1) d4xe5=Q", withKings("Pd4", "qe5").describe("d4", "e5"))
        assertEquals("(L0 T1) Qd1xd7=P", withKings("Qd1", "pd7").describe("d1", "d7"))
        assertEquals("(L0 T1) a7xb8=N", withKings("Pa7", "nb8").describe("a7", "b8"))
        assertEquals("(L0 T1) a7-a8=Q", withKings("Pa7").describe("a7", "a8"))
        assertEquals("(L0 T1) Rd1xd7", withKings("Rd1", "rd7").describe("d1", "d7"))
        assertEquals("(L0 T1) Kh1xh2", withKings("rh2").describe("h1", "h2"))
    }

    @Test
    fun `the log doesn't say what a capture will make while a half is still to be measured`() {
        val target = half(PieceType.KNIGHT, Side.BLACK)
        val mover = half(PieceType.BISHOP, Side.WHITE)
        val board = board("Kh1", "kh8", "Pa7", "qg5")
            .with(listOf("b8", "d5").map { Square.parse(it) to target })
            .with(listOf("c1", "f1").map { Square.parse(it) to mover })
        val state = position(board, modes = setOf(Mode.QUANTUM, Mode.POSSESSION))
        assertEquals("(L0 T1) a7xb8", state.describe("a7", "b8"))
        assertEquals("(L0 T1) Bc1xg5", state.describe("c1", "g5"))
    }

    @Test
    fun `a capture can be read back as the log writes it`() {
        for ((state, written) in listOf(
            withKings("Pd4", "qe5") to "d4xe5=Q",
            withKings("Qd1", "pd7") to "Qd1xd7=P",
            withKings("Qd1", "wd7") to "Qd1xd7=W",
            withKings("Ra1", "ca7") to "Ra1xa7=C",
        )) {
            assertIs<ReadMove.Ok>(MoveText.read(state, written), written)
        }
    }

    @Test
    fun `a mark that only Possession can make is refused without it`() {
        for ((pieces, written) in listOf(
            listOf("Pe2") to "e2e4=P",
            listOf("Pe2") to "e4=S",
            listOf("Ng1") to "Nf3=C",
            listOf("Pe2") to "e2e4=U",
            listOf("Pe2") to "e2e4=D",
            listOf("Pe2") to "e2e4=W",
        )) {
            val state = withKings(*pieces.toTypedArray())
            assertIs<ReadMove.Ok>(MoveText.read(state, written), written)
            val without = position(state.boardAt(0, 0)!!, modes = emptySet())
            assertIs<ReadMove.Wrong>(MoveText.read(without, written), written)
        }
    }

    @Test
    fun `an AI opponent is told the rule only in a game that has it`() {
        val rule = "becomes the kind of piece it took"
        assertContains(AiText.choosePrompt(withKings(), emptyList()), rule)
        assertFalse(rule in AiText.choosePrompt(position(board("Kh1", "kh8"), modes = emptySet()), emptyList()))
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
