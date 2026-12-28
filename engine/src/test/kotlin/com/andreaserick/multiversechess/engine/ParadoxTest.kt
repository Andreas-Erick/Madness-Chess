package com.andreaserick.multiversechess.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** With the Paradox, a piece taken in the past fades from the present, and goes unless it moves. */
class ParadoxTest {
    private fun board(vararg pieces: String) = Board.parse(*Array(8) { "........" }).with(
        pieces.map { p ->
            val side = if (p[0].isUpperCase()) Side.WHITE else Side.BLACK
            Square.parse(p.drop(1)) to Piece(PieceType.entries.first { it.letter == p[0].uppercaseChar() }, side)
        },
    )

    private fun game(vararg boards: Board, modes: Set<Mode> = setOf(Mode.PARADOX)) =
        GameState(mapOf(0 to Timeline(0, 0, boards.toList())), Side.toMoveAt(boards.size - 1), modes = modes)

    private fun GameState.play(from: Pos, to: Pos): GameState = apply(assertNotNull(moveTo(from, to), "$from-$to"))
    private fun GameState.play(from: String, to: String): GameState = timelines.getValue(0).end.let { play(Pos.of(0, it, from), Pos.of(0, it, to)) }
    private fun GameState.on(square: String) = timelines.getValue(0).last[Square.parse(square)]
    private fun GameState.fading() = timelines.values.flatMap { line -> line.last.pieces().filter { it.second.fading }.map { "L${line.index} ${it.first}" } }

    private val setup = board("Kh1", "kh8", "Qd4", "rd5", "pa7", "Pa2")

    /** White's queen takes the rook a turn ago, so it stands on in the present only for now. */
    private fun taken(modes: Set<Mode> = setOf(Mode.PARADOX)) = game(setup, setup, setup, modes = modes).play(Pos.of(0, 2, "d4"), Pos.of(0, 0, "d5"))

    @Test
    fun `a piece taken in the past fades once the turn ends, and goes when its side plays that board`() {
        val during = taken()
        assertEquals(emptyList(), during.fading())
        val after = during.submit()
        assertEquals(listOf("L0 d5"), after.fading())
        // The boards before are as they were.
        assertFalse(after.boardAt(0, 2)!![Square.parse("d5")]!!.fading)
        val played = after.play("a7", "a6")
        assertNull(played.on("d5"))
        assertEquals(listOf(Pos.of(0, 3, "d5")), after.vanishingBy(assertNotNull(after.moveTo(Pos.of(0, 3, "a7"), Pos.of(0, 3, "a6")))).map { it.first })
        assertEquals(PieceType.ROOK, taken(emptySet()).submit().play("a7", "a6").on("d5")?.type, "without the mode")
    }

    @Test
    fun `a fading piece that moves is safe`() {
        val after = taken().submit().play("d5", "d7")
        assertEquals(Piece(PieceType.ROOK, Side.BLACK, moved = true), after.on("d7"))
        assertEquals(emptyList(), after.fading())
    }

    @Test
    fun `only a piece that has stood there ever since fades`() {
        fun after(vararg boards: Board) = game(*boards).play(Pos.of(0, 2, "d4"), Pos.of(0, 0, "d5")).submit().fading()
        val without = setup.with(listOf(Square.parse("d5") to null))
        assertEquals(listOf("L0 d5"), after(setup, setup, setup))
        assertEquals(emptyList(), after(setup, setup, without), "it has gone")
        assertEquals(emptyList(), after(setup, without, setup), "it was away")
        assertEquals(emptyList(), after(setup.with(listOf(Square.parse("d5") to Piece(PieceType.KNIGHT, Side.BLACK))), setup, setup), "another piece")
        assertEquals(emptyList(), after(without, setup, setup), "nothing taken")
    }

    @Test
    fun `royal queens don't fade, and nothing taken in the present does`() {
        val royal = setup.with(listOf(Square.parse("d5") to Piece(PieceType.ROYAL_QUEEN, Side.BLACK)))
        assertEquals(emptyList(), game(royal, royal, royal).play(Pos.of(0, 2, "d4"), Pos.of(0, 0, "d5")).submit().fading())
        assertEquals(emptyList(), game(setup, setup, setup).play("d4", "d5").submit().fading())
    }

    @Test
    fun `until it goes a fading piece takes and gives check, and when it goes it uncovers its king`() {
        val rook = Piece(PieceType.ROOK, Side.BLACK, fading = true)
        val attacker = GameState(mapOf(0 to Timeline(0, 1, listOf(board("Ke1", "kh8", "pa7").with(listOf(Square.parse("e5") to rook))))), Side.BLACK, modes = setOf(Mode.PARADOX))
        assertTrue(attacker.kingCaptures(Side.BLACK).isNotEmpty())
        val shield = GameState(mapOf(0 to Timeline(0, 1, listOf(board("Kh1", "ke8", "Re1", "pa7").with(listOf(Square.parse("e5") to rook))))), Side.BLACK, modes = setOf(Mode.PARADOX))
        assertTrue(shield.threats().isNotEmpty())
        assertTrue(shield.play("a7", "a6").isInCheck(Side.BLACK))
        assertFalse(shield.play("e5", "e6").isInCheck(Side.BLACK))
        assertFalse(shield.play("e8", "d8").isInCheck(Side.BLACK))
    }

    @Test
    fun `with Quantum only a capture that happened makes a piece fade`() {
        val half = Piece(PieceType.QUEEN, Side.WHITE, moved = true, pair = 1)
        val now = setup.with(listOf(Square.parse("d4") to half, Square.parse("g1") to half))
        val turn = game(setup, setup, now, modes = setOf(Mode.QUANTUM, Mode.PARADOX)).play(Pos.of(0, 2, "d4"), Pos.of(0, 0, "d5"))
        val outcomes = turn.submitOutcomes().map { it.state }
        val happened = outcomes.map { it.boardAt(1, 1)?.get(Square.parse("d5"))?.side == Side.WHITE }
        assertEquals(setOf(true, false), happened.toSet())
        assertEquals(happened, outcomes.map { "L0 d5" in it.fading() })
        for (seed in 0L until 20) turn.settle(seed).state.let { assertEquals(it.boardAt(1, 1)?.get(Square.parse("d5"))?.side == Side.WHITE, "L0 d5" in it.fading()) }
    }

    @Test
    fun `the log, an AI and a save say what fades, and a save without the mode can't`() {
        val state = taken().submit()
        val game = GameSession(GameMode(modes = state.modes), state)
        val move = assertNotNull(state.moveTo(Pos.of(0, 3, "a7"), Pos.of(0, 3, "a6")))
        assertContains(game.play(move).log.last(), "a7-a6, rook on d5 vanishes")
        val prompt = AiText.choosePrompt(state, emptyList())
        assertContains(prompt, "This game has paradoxes")
        assertContains(prompt, "Fading: Black's Rd5")
        assertFalse("paradoxes" in AiText.choosePrompt(GameState.initial(), emptyList()))
        val saved = SavedGame.encode(game)
        assertEquals(state.timelines.mapValues { it.value.boards }, assertNotNull(SavedGame.decode(saved)).state.timelines.mapValues { it.value.boards })
        assertNull(SavedGame.decode(saved.replace("paradox", "")))
    }

    /** Random games in every variant and with every other mode that changes the boards. */
    @Test
    fun `no board that exists changes, and the quick check agrees with the full one`() {
        var compared = 0
        var checks = 0
        var vanished = 0
        for (variant in Variant.entries) for (game in 0 until 32) {
            val random = Random(variant.ordinal * 100 + game)
            val modes = setOfNotNull(
                Mode.PARADOX, Mode.POSSESSION.takeIf { game and 1 != 0 }, Mode.LOOKING_GLASS.takeIf { game and 2 != 0 }, Mode.QUANTUM.takeIf { game and 4 != 0 },
                Mode.CRUMBLING.takeIf { game and 8 != 0 }, Mode.TREACHERY.takeIf { game and 16 != 0 },
            )
            var state = GameState.initial(variant, timelineLimit = listOf(null, 1, 4).random(random), modes = modes)
                .let { if (Mode.CRUMBLING in modes) it.later(beforeAFall(random)) else it }.someFading(random)
            for (turn in 0 until 20) {
                val at = "$variant game $game turn $turn"
                val side = state.sideToMove
                val inCheck = state.isInCheck(side)
                for (move in state.allMoves().shuffled(random).take(20)) {
                    val child = state.apply(move)
                    for ((l, timeline) in state.timelines) {
                        assertEquals(timeline.boards, child.timelines.getValue(l).boards.take(timeline.boards.size), "$at: $move")
                    }
                    vanished += state.vanishingBy(move).size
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
        println("Compared $compared positions, $checks in check, $vanished pieces vanished")
        assertTrue(compared > 20_000 && checks > 500 && vanished > 2_000, "$compared positions, $checks in check, $vanished vanished")
    }
}
