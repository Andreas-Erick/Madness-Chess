package com.andreaserick.multiversechess.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the Looking Glass swaps, written down apart from the engine's own [PieceType.reflection]. */
internal val REFLECTIONS = mapOf(
    PieceType.KNIGHT to PieceType.UNICORN, PieceType.UNICORN to PieceType.KNIGHT,
    PieceType.ROOK to PieceType.DRAGON, PieceType.DRAGON to PieceType.ROOK,
)

/** With Looking Glass, a piece that lands on another board is swapped: knight and unicorn, rook and dragon. */
class LookingGlassTest {
    private fun board(vararg pieces: String) = Board.parse(*Array(8) { "........" }).with(
        pieces.map { p ->
            val side = if (p[0].isUpperCase()) Side.WHITE else Side.BLACK
            Square.parse(p.drop(1)) to Piece(PieceType.entries.first { it.letter == p[0].uppercaseChar() }, side)
        },
    )

    private val glass = setOf(Mode.LOOKING_GLASS)
    private val both = setOf(Mode.LOOKING_GLASS, Mode.POSSESSION)

    /** L0 and L+1, at turn 2 with White to move. [latest] is L0's board, [other] L+1's, and [past] both timelines' at turn 1. */
    private fun position(latest: Board, other: Board = board(), past: Board = board(), modes: Set<Mode> = glass): GameState {
        fun line(l: Int, last: Board) = l to Timeline(l, 0, listOf(past, board(), last))
        return GameState(mapOf(line(0, latest), line(1, other)), Side.WHITE, modes = modes)
    }

    private fun withKings(vararg pieces: String) = board("Kh1", "kh8", *pieces)

    private fun here(square: String) = Pos.of(0, 2, square)
    private fun across(square: String) = Pos.of(1, 2, square)
    private fun back(square: String) = Pos.of(0, 0, square)

    private fun GameState.crossing(from: Pos, to: Pos): Move = legalMovesFrom(from).single { it.to == to }

    /** The piece that lands when the one on a1 goes [to], with everything it measures there. */
    private fun GameState.lands(to: Pos): Piece = arrived(crossing(here("a1"), to))

    private fun moved(type: PieceType, side: Side = Side.WHITE) = Piece(type, side, moved = true)
    private fun half(type: PieceType, side: Side) = Piece(type, side, moved = true, pair = 1)

    @Test
    fun `a piece that lands on another timeline or in the past is swapped`() {
        for ((letter, to, type) in listOf(
            Triple("N", across("a3"), PieceType.UNICORN), Triple("N", back("a3"), PieceType.UNICORN),
            Triple("U", across("b2"), PieceType.KNIGHT), Triple("U", back("b2"), PieceType.KNIGHT),
            Triple("R", across("a1"), PieceType.DRAGON), Triple("R", back("a1"), PieceType.DRAGON),
            // Along all four dimensions at once: back in time on the other timeline.
            Triple("D", Pos.of(1, 0, "b2"), PieceType.ROOK),
        )) {
            // Moved, so a rook made of a dragon can't castle.
            assertEquals(moved(type), position(withKings(letter + "a1")).lands(to), "$letter to $to")
        }
    }

    @Test
    fun `every other piece stays what it is`() {
        for ((letter, to) in listOf("Q" to across("b2"), "B" to across("b1"), "S" to across("a1"), "K" to across("a1"), "C" to across("a1"), "Y" to across("a1"))) {
            assertEquals(PieceType.entries.first { it.letter == letter[0] }, position(withKings(letter + "a1")).lands(to).type, letter)
        }
        // White's pawns go toward Black's timelines.
        for (type in listOf(PieceType.PAWN, PieceType.BRAWN)) {
            val state = position(withKings(), board("${type.letter}a2"))
            assertEquals(type, state.arrived(state.crossing(across("a2"), here("a2"))).type)
        }
    }

    @Test
    fun `on its own board a piece stays what it is, and without the mode everywhere`() {
        assertEquals(PieceType.KNIGHT, position(withKings("Na1")).lands(here("b3")).type)
        assertEquals(PieceType.ROOK, position(withKings("Ra1")).lands(here("a5")).type)
        assertEquals(PieceType.ROOK, position(withKings("Ra1"), modes = emptySet()).lands(back("a1")).type)
    }

    @Test
    fun `the past isn't changed, and a taken piece is what it was`() {
        val state = position(withKings("Ra1"), past = withKings("ra1"))
        val move = state.crossing(here("a1"), back("a1"))
        assertEquals(PieceType.ROOK, state.capturedBy(move)?.type)
        assertEquals(Piece(PieceType.ROOK, Side.BLACK), state.apply(move).boardAt(0, 0)?.get(Square.parse("a1")))
        assertEquals(PieceType.DRAGON, state.arrived(move).type)
    }

    @Test
    fun `with Possession a capture makes a piece what it took, and isn't swapped as well`() {
        assertEquals(PieceType.KNIGHT, position(withKings("Ra1"), board("na1"), modes = both).lands(across("a1")).type)
        assertEquals(PieceType.ROOK, position(withKings("Ra1"), board("ra1"), modes = both).lands(across("a1")).type)
        assertEquals(PieceType.DRAGON, position(withKings("Ra1"), modes = both).lands(across("a1")).type)
    }

    /** What is on L0 and L+1 besides kings after a1 goes [to] on L+1, over many seeds. */
    private fun results(latest: Board, other: Board, to: String, modes: Set<Mode>): Set<List<Map<String, Piece>>> {
        val start = position(latest, other, modes = modes + Mode.QUANTUM)
        val open = start.apply(start.crossing(here("a1"), across(to)))
        return (0L until 200L).mapTo(HashSet()) { seed ->
            val settled = open.settle(seed).state
            listOf(0, 1).map { l ->
                settled.timelines.getValue(l).last.pieces().filter { !it.second.type.isRoyal }.associate { (at, piece) -> at.toString() to piece }
            }
        }
    }

    @Test
    fun `a half that crosses is swapped if it was there, and its twin never is`() {
        val halves = withKings().with(listOf("a1", "e4").map { Square.parse(it) to half(PieceType.KNIGHT, Side.WHITE) })
        for (modes in listOf(glass, both)) {
            assertEquals(
                setOf(
                    listOf(emptyMap(), mapOf("a3" to moved(PieceType.UNICORN))),
                    listOf(mapOf("e4" to moved(PieceType.KNIGHT)), emptyMap()),
                ),
                results(halves, board(), "a3", modes),
            )
        }
    }

    @Test
    fun `taking a half on another board makes the piece what it took, or its reflection if nothing was there`() {
        val halves = board().with(listOf("a1", "e4").map { Square.parse(it) to half(PieceType.QUEEN, Side.BLACK) })
        val missed = listOf(emptyMap(), mapOf("a1" to moved(PieceType.DRAGON), "e4" to moved(PieceType.QUEEN, Side.BLACK)))
        assertEquals(setOf(listOf(emptyMap(), mapOf("a1" to moved(PieceType.QUEEN))), missed), results(withKings("Ra1"), halves, "a1", both))
        assertEquals(setOf(listOf(emptyMap(), mapOf("a1" to moved(PieceType.DRAGON))), missed), results(withKings("Ra1"), halves, "a1", glass))
    }

    @Test
    fun `a measured half is reported as what stood there`() {
        val halves = withKings().with(listOf("a1", "e4").map { Square.parse(it) to half(PieceType.KNIGHT, Side.WHITE) })
        val start = position(halves, modes = glass + Mode.QUANTUM)
        val open = start.apply(start.crossing(here("a1"), across("a3")))
        val reports = (0L until 200L).mapTo(HashSet()) { seed -> Notation.describe(open.settle(seed).collapses.single()) }
        assertEquals(setOf("Measured (L0 T2) Na1: it was there", "Measured (L0 T2) Na1: not there, so it's on e4"), reports)
    }

    private fun GameState.describe(to: Pos) = Notation.describe(this, crossing(here("a1"), to))

    @Test
    fun `the log shows what a crossing made of the piece`() {
        assertEquals("(L0 T2) Na1 → (L0 T1) a3=U", position(withKings("Na1")).describe(back("a3")))
        assertEquals("(L0 T2) Ra1 → (L+1 T2) xa1=D", position(withKings("Ra1"), board("pa1")).describe(across("a1")))
        assertEquals("(L0 T2) Ra1 → (L+1 T2) xa1", position(withKings("Ra1"), board("ra1"), modes = both).describe(across("a1")))
        assertEquals("(L0 T2) Na1-b3", position(withKings("Na1")).describe(here("b3")))
        assertEquals("(L0 T2) Ba1 → (L+1 T2) b1", position(withKings("Ba1")).describe(across("b1")))
    }

    @Test
    fun `the log doesn't say what a piece will be while that depends on a measurement`() {
        val mover = withKings().with(listOf("a1", "e4").map { Square.parse(it) to half(PieceType.KNIGHT, Side.WHITE) })
        assertEquals("(L0 T2) Na1 → (L+1 T2) a3", position(mover, modes = glass + Mode.QUANTUM).describe(across("a3")))
        val target = board().with(listOf("a1", "e4").map { Square.parse(it) to half(PieceType.QUEEN, Side.BLACK) })
        assertEquals("(L0 T2) Ra1 → (L+1 T2) xa1", position(withKings("Ra1"), target, modes = both + Mode.QUANTUM).describe(across("a1")))
        // Without Possession, it's a dragon either way.
        assertEquals("(L0 T2) Ra1 → (L+1 T2) xa1=D", position(withKings("Ra1"), target, modes = glass + Mode.QUANTUM).describe(across("a1")))
    }

    @Test
    fun `a crossing can be read back as the log writes it, and only with the mode`() {
        val board = withKings("Na1")
        for (written in listOf("(L0 T2) Na1 → (L0 T1) a3=U", "L0 T2 Na1 > L+1 T2 a3=U")) {
            val read = assertIs<ReadMove.Ok>(MoveText.read(position(board), written), written)
            assertEquals(PieceType.UNICORN, position(board).arrived(read.move).type)
            assertIs<ReadMove.Wrong>(MoveText.read(position(board, modes = emptySet()), written), written)
        }
        assertIs<ReadMove.Wrong>(MoveText.read(position(board), "L0 T2 Na1 > L0 T1 a3=W"))
    }

    @Test
    fun `a capture that crosses is worth what it takes and what the swap makes of the piece`() {
        val queen = board().with(listOf("a1", "e4").map { Square.parse(it) to half(PieceType.QUEEN, Side.BLACK) })
        for ((state, worth) in listOf(
            position(withKings("Ra1"), board("pa1")) to -2.0,
            position(withKings("Ra1"), board("pa1"), modes = emptySet()) to 1.0,
            position(withKings("Ra1"), board("qa1"), modes = both) to 13.0,
            // Swapped whether or not the half was there.
            position(withKings("Ra1"), queen, modes = glass + Mode.QUANTUM) to 1.5,
            position(withKings("Ra1"), queen, modes = both + Mode.QUANTUM) to 5.0,
        )) {
            assertEquals(worth, state.captureWorth(state.crossing(here("a1"), across("a1"))), "${state.modes}")
        }
        val dragon = position(withKings("Da1"), past = board("pb2"))
        assertEquals(4.0, dragon.captureWorth(dragon.crossing(here("a1"), Pos.of(1, 0, "b2"))))
    }

    @Test
    fun `an AI opponent is told the rule only in a game that has it`() {
        val rule = "is swapped for its reflection"
        val instead = "becomes what it took instead"
        val alone = AiText.choosePrompt(position(withKings()), emptyList())
        assertContains(alone, rule)
        assertFalse(instead in alone)
        assertContains(AiText.choosePrompt(position(withKings(), modes = both), emptyList()), instead)
        assertFalse(rule in AiText.choosePrompt(position(withKings(), modes = setOf(Mode.POSSESSION)), emptyList()))
    }

    @Test
    fun `undo gives the piece back as it was, and a saved game keeps it as it is`() {
        val mode = GameMode(modes = glass)
        val start = GameSession(mode).tap(Pos.of(0, 0, "g1")).tap(back("f3")).submit().tap(Pos.of(0, 1, "g8")).tap(Pos.of(0, 1, "f6")).submit()
        val crossed = start.tap(here("f3")).tap(back("h3"))
        fun GameSession.landed() = state.boardAt(1, 1)?.get(Square.parse("h3"))
        assertEquals(moved(PieceType.UNICORN), crossed.landed())
        val restored = assertNotNull(SavedGame.decode(SavedGame.encode(crossed)))
        assertEquals(mode, restored.mode)
        assertEquals(moved(PieceType.UNICORN), restored.landed())
        for (undone in listOf(crossed.undo(), restored.undo())) {
            assertNull(undone.landed())
            assertEquals(PieceType.KNIGHT, undone.state.boardAt(0, 2)?.get(Square.parse("f3"))?.type)
        }
    }

    @Test
    fun `in random games of every variant, exactly the pieces that cross are swapped`() {
        for (modes in listOf(glass, both)) for (variant in Variant.entries) {
            var swapped = 0
            for (game in 0 until 4) {
                val random = Random(variant.ordinal * 100 + game)
                var state = GameState.initial(variant, timelineLimit = if (game % 2 == 0) null else 2, modes = modes)
                for (turn in 0 until 24) {
                    for (move in state.allMoves()) {
                        val before = checkNotNull(state.pieceAt(move.from)).type
                        val taken = state.capturedBy(move)
                        val expected = when {
                            Mode.POSSESSION in modes && taken != null && !before.isRoyal -> taken.type
                            move.isSpatial -> move.promotion ?: before
                            else -> move.promotion ?: REFLECTIONS[before] ?: before
                        }
                        assertEquals(expected, state.arrived(move).type, "$modes, $variant game $game turn $turn: $move")
                        if (!move.isSpatial && taken == null && expected != before) swapped++
                    }
                    state = randomStep(state, random)?.submit() ?: break
                }
            }
            assertTrue(swapped >= 100, "$modes, $variant: only $swapped pieces swapped")
        }
    }
}
