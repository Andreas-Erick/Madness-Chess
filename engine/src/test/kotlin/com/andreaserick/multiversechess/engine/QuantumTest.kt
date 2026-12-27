package com.andreaserick.multiversechess.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuantumTest {
    private fun state(vararg rows: String, past: Int = 0): GameState {
        val board = Board.parse(*rows)
        return GameState(mapOf(0 to Timeline(0, 0, List(past * 2 + 1) { board })), Side.WHITE, modes = setOf(Mode.QUANTUM))
    }

    /** Pieces of a board by square, with halves marked. */
    private fun Board.at(square: String): String? = this[Square.parse(square)]?.let { "${it.side.displayName} ${it.type.displayName}${if (it.isHalf) " half" else ""}" }

    private fun GameState.end(l: Int = 0) = timelines.getValue(l).end
    private fun GameState.play(from: String, to: String, l: Int = 0): GameState = apply(assertNotNull(moveTo(Pos.of(l, end(l), from), Pos.of(l, end(l), to)), "$from-$to is legal"))
    private fun GameState.split(from: String, a: String, b: String): GameState =
        apply(assertNotNull(splitMove(Pos.of(0, end(), from), Square.parse(a), Square.parse(b)), "$from can split"))

    /** Every halves' pair on every latest board is whole. */
    private fun GameState.assertConsistent() = timelines.values.forEach { t -> t.boards.forEach { assertTrue(Quantum.isConsistent(it), it.toString()) } }

    /** What submitting leads to for many seeds, by what [describe] makes of it: every outcome that can happen. */
    private fun GameState.results(describe: (Settled) -> List<Any?>): Set<List<Any?>> =
        (0L until 200L).map { seed -> settle(seed).also { it.state.assertConsistent() }.let(describe) }.toSet()

    private val open = arrayOf(
        "....k...",
        "........",
        "...r....",
        "........",
        "........",
        "..N.....",
        "........",
        "....K...",
    )

    @Test
    fun `a piece splits onto two empty squares it could move to`() {
        val start = state(*open)
        val squares = start.splitsFrom(Pos.of(0, 0, "c3")).map { it.toString() }.toSet()
        assertEquals(setOf("a2", "a4", "b1", "b5", "d1", "d5", "e2", "e4"), squares)
        val after = start.split("c3", "e4", "b5").submit()
        val board = after.timelines.getValue(0).last
        assertNull(board.at("c3"))
        assertEquals("White Knight half", board.at("e4"))
        assertEquals("White Knight half", board.at("b5"))
        after.assertConsistent()
        // The order the squares are given in makes no difference.
        assertEquals(start.splitMove(Pos.of(0, 0, "c3"), Square.parse("e4"), Square.parse("b5")), start.splitMove(Pos.of(0, 0, "c3"), Square.parse("b5"), Square.parse("e4")))
    }

    @Test
    fun `kings, pawns and halves can't split, nor anything without the rule`() {
        val start = GameState.initial(modes = setOf(Mode.QUANTUM))
        assertEquals(emptyList(), start.splitsFrom(Pos.of(0, 0, "e2")))
        assertEquals(emptyList(), start.splitsFrom(Pos.of(0, 0, "e1")))
        assertEquals(2, start.splitsFrom(Pos.of(0, 0, "b1")).size)
        assertEquals(emptyList(), GameState.initial().splitsFrom(Pos.of(0, 0, "b1")))
        assertNull(start.splitMove(Pos.of(0, 0, "b1"), Square.parse("a3"), Square.parse("a3")))
        assertNull(start.splitMove(Pos.of(0, 0, "b1"), Square.parse("a3"), Square.parse("d2")))
        val later = start.split("b1", "a3", "c3").submit().play("e7", "e5").submit()
        assertEquals(emptyList(), later.splitsFrom(Pos.of(0, 2, "a3")))
        // A royal piece can never be in doubt.
        assertFalse(PieceType.ROYAL_QUEEN.canSplit)
        assertTrue(PieceType.COMMON_KING.canSplit)
    }

    @Test
    fun `a half that moves to an empty square stays a half`() {
        val moved = state(*open).split("c3", "e4", "b5").submit().play("e8", "e7").submit().play("e4", "g5")
        assertTrue(moved.measurements.isEmpty())
        val board = moved.submit().timelines.getValue(0).last
        assertEquals("White Knight half", board.at("g5"))
        assertEquals("White Knight half", board.at("b5"))
    }

    @Test
    fun `attacking a half finds it there or not`() {
        // Black's rook on d6 takes the half on d5 (the other is on b5).
        val attacked = state(*open).split("c3", "d5", "b5").submit().play("d6", "d5")
        val results = attacked.results { listOf(it.state.timelines.getValue(0).last.at("d5"), it.state.timelines.getValue(0).last.at("b5"), it.taken.map { p -> p.type }) }
        assertEquals(
            setOf(
                listOf("Black Rook", null, listOf(PieceType.KNIGHT)),
                listOf("Black Rook", "White Knight", emptyList<PieceType>()),
            ),
            results,
        )
    }

    @Test
    fun `a capturing half takes the piece or vanishes`() {
        val start = state(*open).split("c3", "e4", "b5").submit().play("e8", "f8").submit()
        val results = start.play("e4", "d6").results { listOf(it.state.timelines.getValue(0).last.at("d6"), it.state.timelines.getValue(0).last.at("b5"), it.state.timelines.getValue(0).last.at("e4")) }
        assertEquals(setOf(listOf("White Knight", null, null), listOf("Black Rook", "White Knight", null)), results)
    }

    @Test
    fun `a half capturing a half has three results`() {
        // White's knight halves on e4 and b5, Black's rook halves on d6 and h5; then e4 takes d6.
        val start = state(
            "....k...",
            "........",
            "........",
            "...r....",
            "........",
            "..N.....",
            "........",
            "....K...",
        ).split("c3", "e4", "b5").submit().split("d5", "d6", "h5").submit()
        val attack = start.play("e4", "d6")
        val results = attack.results { settled -> listOf("d6", "b5", "h5").map { settled.state.timelines.getValue(0).last.at(it) } }
        assertEquals(
            setOf(
                listOf("Black Rook half", "White Knight", "Black Rook half"),
                listOf("White Knight", null, null),
                listOf("White Knight", null, "Black Rook"),
            ),
            results,
        )
        val chances = attack.submitOutcomes().map { it.chance }.sorted()
        assertEquals(listOf(0.25, 0.25, 0.5), chances)
    }

    @Test
    fun `a half that leaves its board arrives whole or not at all, and the new timeline is made either way`() {
        val start = state(*open, past = 1).split("c3", "e4", "b5").submit().play("e8", "f8").submit()
        val from = Pos.of(0, 4, "b5")
        val travel = start.legalMovesFrom(from).first { !it.isSpatial && it.to.t == 2 && start.pieceAt(it.to) == null }
        val results = start.apply(travel).results { settled ->
            val arrived = settled.state.timelines.getValue(1).last[travel.to.square]
            listOf(arrived?.type, arrived?.isHalf, settled.state.timelines.getValue(0).last.at("e4"), settled.state.timelines.getValue(0).last.at("b5"))
        }
        assertEquals(setOf(listOf(PieceType.KNIGHT, false, null, null), listOf(null, null, "White Knight", null)), results)
    }

    @Test
    fun `pairs with the same number on two boards stay apart when one travels to the other`() {
        val start = state(*open, past = 1).split("c3", "e4", "b5").submit().play("e8", "f8").submit().play("e4", "f6").submit().play("f8", "g7").submit()
        // From the latest board back to the one where the same pair stood on e4 and b5.
        val back = start.legalMovesFrom(Pos.of(0, 6, "b5")).filter { it.to.t == 4 }
        assertTrue(back.isNotEmpty())
        for (move in back) {
            for (seed in 0L until 20L) {
                val after = start.apply(move).settle(seed).state
                after.assertConsistent()
                assertEquals(2, after.timelines.getValue(1).last.pieces().count { it.second.isHalf }, "the pair there is untouched")
            }
        }
    }

    @Test
    fun `the same seed always gives the same result, and the other half the opposite one`() {
        val start = state(
            "....k...",
            "........",
            "...r....",
            "........",
            "..N.....",
            "........",
            "........",
            "....K...",
        ).split("c4", "d2", "b6").submit()
        val takes = start.play("d6", "d2")
        val other = start.play("d6", "b6")
        var there = 0
        for (seed in 0L until 1000L) {
            val found = takes.settle(seed).collapses.single().found
            assertEquals(found, takes.settle(seed).collapses.single().found)
            assertEquals(!found, other.settle(seed).collapses.single().found)
            if (found) there++
        }
        assertTrue(there in 420..580, "about half the time, not $there in 1000")
    }

    @Test
    fun `the king must be safe whichever way a measurement falls`() {
        // White's bishop halves stand on e2 (shielding the king from the rook on e8) and b5.
        val start = state(
            "k...r...",
            "........",
            "........",
            "........",
            "........",
            "...B....",
            "........",
            "....K...",
        ).split("d3", "e2", "b5").submit().play("a8", "a7").submit()
        assertTrue(start.threats().isEmpty(), "a half blocks like a whole piece")
        // The half on b5 takes the rook: if it's not real the twin is, and still shields; if it is, the rook is gone.
        val takes = start.play("b5", "e8")
        assertFalse(takes.isInCheck(Side.WHITE))
        // Travelling with b5 could make the shield vanish, with the rook still there.
        val elsewhere = start.legalMovesFrom(Pos.of(0, 2, "b5")).first { !it.isSpatial }
        assertTrue(start.apply(elsewhere).isInCheck(Side.WHITE))
    }

    @Test
    fun `check under open measurements agrees with trying every result`() {
        val random = Random(5)
        var measured = 0
        var checks = 0
        repeat(60) { game ->
            var state = GameState.initial(timelineLimit = 2, modes = setOf(Mode.QUANTUM))
            var turns = 0
            while (turns++ < 24) {
                while (!state.canSubmit) {
                    val l = state.mandatoryTimelines.random(random)
                    val splits = state.timelines.getValue(l).last.pieces().mapNotNull { (square, _) ->
                        val from = Pos(l, state.end(l), square.x, square.y)
                        state.splitsFrom(from).shuffled(random).takeIf { it.size >= 2 }?.let { state.splitMove(from, it[0], it[1]) }
                    }
                    val moves = state.allMoves().filter { it.from.l == l }
                    // Halves and captures first, so there's plenty to measure.
                    val lively = moves.filter { state.pieceAt(it.from)!!.isHalf || state.pieceAt(it.to) != null }
                    val move = when {
                        splits.isNotEmpty() && random.nextInt(3) == 0 -> splits.random(random)
                        lively.isNotEmpty() && random.nextInt(3) > 0 -> lively.random(random)
                        moves.isNotEmpty() -> moves.random(random)
                        else -> return@repeat
                    }
                    state = state.apply(move)
                }
                val side = state.sideToMove
                val outcomes = state.submitOutcomes()
                assertEquals(1.0, outcomes.sumOf { it.chance }, 1e-9)
                outcomes.forEach { it.state.assertConsistent() }
                if (state.measurements.isNotEmpty() && outcomes.size < 8) {
                    measured++
                    val expected = outcomes.any { it.state.kingCaptures(side.opponent).isNotEmpty() }
                    if (expected) checks++
                    assertEquals(expected, state.isInCheck(side), "game $game, turn $turns: ${state.turnMoves}")
                }
                state = outcomes.random(random).state
                // Positions where a king has been taken aren't part of the game.
                if (state.timelines.values.any { t -> Side.entries.any { s -> t.last.pieces().none { it.second.side == s && it.second.type.isRoyal } } }) return@repeat
            }
        }
        assertTrue(measured > 100 && checks > 10, "$measured measured turns, $checks in check")
    }

    /** White's king on a1 is attacked along the file and the rank at once; one queen can only block one with a single move. */
    private fun doubleAttack(quantum: Boolean): GameState {
        // The rooks on b8 and g2 keep the king from stepping out.
        val board = Board.parse(
            "rr..k...",
            "........",
            "........",
            "........",
            "...Q....",
            "........",
            "......r.",
            "K......r",
        )
        return GameState(mapOf(0 to Timeline(0, 0, listOf(board))), Side.WHITE, modes = if (quantum) setOf(Mode.QUANTUM) else emptySet())
    }

    @Test
    fun `it isn't checkmate when a split blocks both attacks`() {
        assertEquals(Outcome.Checkmate(Side.BLACK), doubleAttack(quantum = false).evaluateOutcome())
        val quantum = doubleAttack(quantum = true)
        val found = TurnSearch().findLegalTurn(quantum)
        assertTrue(found is TurnSearchResult.Found, "$found")
        assertNotNull(found.result.turnMoves.single().split)
        assertEquals(Outcome.Ongoing, quantum.evaluateOutcome())
    }

    @Test
    fun `the computer plays legal turns, and splits pieces`() {
        var splits = 0
        var measured = 0
        repeat(2) { game ->
            val computer = ComputerPlayer(Random(game), thinkMillis = 60_000, nodeBudget = 1_000, replies = 40, replyBudget = 500, threads = 2)
            var session = GameSession(GameMode(timelineLimit = 1, modes = setOf(Mode.QUANTUM)), seed = game.toLong())
            var turns = 0
            while (session.outcome == Outcome.Ongoing && turns++ < 36) {
                val moves = computer.chooseTurn(session.state)
                if (moves != null) {
                    var s = session.state
                    for (move in moves) {
                        assertEquals(move, s.moveTo(move.from, move.to, move.split))
                        s = s.apply(move)
                        if (move.split != null) splits++
                    }
                    assertTrue(s.canSubmit && !s.isInCheck(s.sideToMove))
                }
                session = session.applyComputerTurn(moves)
                measured += session.collapses.size
                session.state.assertConsistent()
            }
        }
        assertTrue(splits > 0 && measured > 0, "$splits splits, $measured measured")
    }

    @Test
    fun `an AI reads which pieces are halves, and which turns are a coin toss`() {
        val start = state(*open).split("c3", "d5", "b5").submit()
        val text = AiText.choosePrompt(start, listOf(ComputerPlayer.RankedTurn(listOf(start.moveTo(Pos.of(0, 1, "d6"), Pos.of(0, 1, "d5"))!!), 0.0, mates = false)))
        assertTrue("one White knight, on b5 or d5" in text, text)
        assertTrue("coin toss)" in text, text)
        assertFalse("quantum" in AiText.choosePrompt(GameState.initial(), emptyList()))
    }
}
