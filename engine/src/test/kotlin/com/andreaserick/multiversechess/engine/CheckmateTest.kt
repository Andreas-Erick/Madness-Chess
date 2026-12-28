package com.andreaserick.multiversechess.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A game may only be ended when there really is no legal turn. */
class CheckmateTest {
    private fun board(vararg pieces: String) = Board.parse(*Array(8) { "........" }).with(
        pieces.map { p ->
            Square.parse(p.drop(1)) to Piece(
                PieceType.entries.first { it.letter == p[0].uppercaseChar() },
                if (p[0].isUpperCase()) Side.WHITE else Side.BLACK,
                moved = true,
            )
        },
    )

    /** White's only legal turns make two extra moves: the first wakes a timeline, the second pulls the present back. */
    private val needsTwoExtra: GameState = board().let { empty ->
        val pawns = arrayOf("Pa1", "Pa2", "Pb1", "Pb2")
        GameState(
            mapOf(
                0 to Timeline(0, 4, listOf(board("Ka1", "ra8", "rb8", "kh8"))),
                -1 to Timeline(-1, 3, listOf(empty, board(*pawns), empty, board("Rd4", *pawns)), 0),
                -2 to Timeline(-2, 3, listOf(empty, empty, empty, board("Rf5")), 0),
                -3 to Timeline(-3, 1, listOf(empty), 0),
            ),
            Side.WHITE,
            timelineLimit = 4,
        )
    }

    @Test
    fun `a turn that needs two extra moves is found`() {
        assertTrue(BruteForce(2_000_000).hasLegalTurn(needsTwoExtra))
        assertIs<TurnSearchResult.Found>(TurnSearch(2_000_000).findLegalTurn(needsTwoExtra))
        val claimed = GameSession(GameMode(timelineLimit = 4), state = needsTwoExtra).claimNoLegalTurn()
        assertEquals(Outcome.Ongoing, claimed.outcome)
    }

    /**
     * White's king can only leave its board for b2 on a new timeline, and Black's knight and bishop
     * or unicorn take it there if that's the first or the second. So the rooks on L-2 and L-3 have
     * to travel first, though neither changes what has to be played. In the first position the
     * king's timeline starts before the present, in the second after it.
     */
    @Test
    fun `a king that is only safe on the third new timeline is found`() {
        val empty = board()
        val pawns = board("Pa1", "Pa2", "Pb1")
        fun rook(l: Int) = l to Timeline(l, 4, listOf(empty, empty, board("Ra5")), 0)
        val before = mapOf(
            0 to Timeline(0, 2, listOf(pawns, empty, board("Ka1", "ra8", "rh1", "rh2", "nb2", "ub3"))),
            -1 to Timeline(-1, 5, listOf(empty), 0),
        )
        val after = mapOf(
            0 to Timeline(0, 4, listOf(board("Ka1", "ra8", "rb8", "rh1", "na2", "bc2"))),
            -1 to Timeline(-1, 4, listOf(pawns, empty, board("Pa1", "Pa2", "Pb1", "Pb2")), 0),
        )
        for ((timelines, start) in listOf(before to 3, after to 5)) {
            val state = GameState(timelines + rook(-2) + rook(-3), Side.WHITE)
            assertTrue(BruteForce(100_000).hasLegalTurn(state))
            assertFalse(BruteForce(100_000).hasLegalTurn(state, extraMoves = 1))
            val found = assertIs<TurnSearchResult.Found>(TurnSearch(100_000).findLegalTurn(state)).result
            assertEquals(PieceType.KING, found.pieceAt(Pos.of(3, start, "b2"))?.type)
            assertLegal(state, found, "starting at $start")
        }
    }

    /**
     * White's king has to leave L0 as the third new timeline, branching from L-1's latest board. The
     * dragon on L-2 can only branch from that board too, and must be the first: the pieces on L+1
     * take the king of any other there. So L-1 has to be played before the first new timeline, not
     * just before the third, and its rook can't make the second.
     */
    @Test
    fun `a board two moves branch from is played before the first of them`() {
        val empty = board()
        val start = GameState(
            mapOf(
                1 to Timeline(1, 5, listOf(board("qb1", "na2", "nb2", "qg8")), 0),
                0 to Timeline(0, 4, listOf(board("Ka1"))),
                -1 to Timeline(-1, 4, listOf(board("Re5")), 0),
                // The rook's new timeline would hold the king on f8.
                -2 to Timeline(-2, 4, listOf(board("Kf8"), empty, board("Dh1")), 0),
                -3 to Timeline(-3, 7, listOf(empty), 0),
                -4 to Timeline(-4, 6, listOf(empty, empty, board("Kh8")), 0),
            ),
            Side.WHITE,
        )
        for (state in listOf(start, start.mirrored())) {
            assertTrue(BruteForce(200_000).hasLegalTurn(state))
            val found = assertIs<TurnSearchResult.Found>(TurnSearch(100_000).exact(state)).result
            assertLegal(state, found, "${state.sideToMove}")
        }
    }

    /** Whether [end] is what its moves make of [start], each allowed when it's played, and can be submitted. */
    private fun assertLegal(start: GameState, end: GameState, message: String) {
        val replayed = end.turnMoves.drop(start.turnMoves.size).fold(start) { at, move ->
            assertEquals(move, at.moveTo(move.from, move.to, move.split), message)
            at.apply(move)
        }
        val side = start.sideToMove
        assertTrue(replayed.canSubmit && !replayed.isInCheck(side), "$message: ${end.turnMoves}")
        assertTrue(end.canSubmit && !end.isInCheck(side), "$message: returned ${end.turnMoves}")
        assertEquals(replayed.timelines.mapValues { it.value.boards }, end.timelines.mapValues { it.value.boards }, "$message: ${end.turnMoves}")
        val created = if (side == Side.WHITE) replayed.whiteTimelines else replayed.blackTimelines
        assertTrue(created <= (start.timelineLimit ?: Int.MAX_VALUE), "$message: past the limit with ${end.turnMoves}")
    }

    @Test
    fun `running out of budget is never an ending`() {
        for (budget in listOf(1, 10, 100, 2_001, 3_000)) {
            assertNotEquals(TurnSearchResult.NoLegalTurn, TurnSearch(budget).findLegalTurn(needsTwoExtra), "budget $budget")
        }
    }

    /**
     * Plays random games of few pieces, without modes and with those that change pieces, comparing each position
     * brute force can settle with every search that can end a game.
     */
    @Test
    fun `the search agrees with brute force`() {
        for (modes in listOf(emptySet(), setOf(Mode.POSSESSION), setOf(Mode.LOOKING_GLASS), setOf(Mode.POSSESSION, Mode.LOOKING_GLASS))) {
            var settled = 0
            var without = 0
            var changed = 0
            val compared = sortedMapOf<String, Int>()
            for (seed in 0 until 400) {
                val random = Random(seed)
                var state = randomPosition(random, modes)
                for (step in 0 until 14) {
                    val expected = settledOrNull { BruteForce(8_000).hasLegalTurn(state) }
                    if (expected != null) {
                        settled++
                        if (!expected) without++
                        val searches = buildMap {
                            put("whole search", TurnSearch(20_000).findLegalTurn(state).settled())
                            put("exact stage", TurnSearch(20_000).exact(state).settled())
                            if (state.atTimelineLimit(state.sideToMove)) {
                                put("fixed boards", settledOrNull { FixedBoardsSearch(20_000) { false }.find(state) != null })
                            }
                        }
                        for ((name, found) in searches) {
                            if (found == null) continue
                            assertEquals(expected, found, "$name, $modes, seed $seed step $step")
                            compared.merge(name, 1, Int::plus)
                        }
                    }
                    val turn = randomStep(state, random) ?: break
                    changed += state.changesIn(turn)
                    state = turn.submit()
                }
            }
            println("Compared $settled positions with $modes, $without of them without a legal turn, $changed moves that changed a piece; settled by each search: $compared")
            assertTrue(settled >= 2_000, "only $settled positions settled with $modes")
            assertTrue(without >= 50, "only $without positions without a legal turn with $modes")
            if (modes.isNotEmpty()) assertTrue(changed >= 200, "only $changed moves changed a piece with $modes")
        }
    }

    /** Real games without a timeline limit, where many boards ahead of the present can still be played. */
    @Test
    fun `mates late in long games are settled`() {
        for (game in listOf(1, 9, 10, 12)) {
            val saved = checkNotNull(javaClass.getResource("/mates/game-$game.txt")).readText()
            val state = assertNotNull(SavedGame.decode(saved)).state
            assertEquals(TurnSearchResult.NoLegalTurn, TurnSearch(2_000_000).findLegalTurn(state), "game $game")
        }
    }

    /** As above, with positions where a legal turn often takes several extra moves, plain and with the Quantum rule. */
    @Test
    fun `the search agrees with brute force where extra moves are needed`() {
        val compared = compareMated(0 until 11_000) { seed -> if (seed % 3 == 0) setOf(Mode.QUANTUM) else emptySet() }
        assertTrue(compared.settled >= 3_000, "only ${compared.settled} positions settled")
        assertTrue(compared.without >= 100, "only ${compared.without} positions without a legal turn")
        assertTrue(compared.needSeveral >= 10, "only ${compared.needSeveral} positions that need several extra moves")
    }

    @Test
    fun `the search agrees with brute force where extra moves are needed, with Possession`() {
        val compared = compareMated(11_000 until 18_000) { setOf(Mode.POSSESSION) }
        assertTrue(compared.settled >= 3_000, "only ${compared.settled} positions settled")
        assertTrue(compared.without >= 100, "only ${compared.without} positions without a legal turn")
        assertTrue(compared.needSeveral >= 10, "only ${compared.needSeveral} positions that need several extra moves")
        assertTrue(compared.changing >= 500, "only ${compared.changing} captures would change a piece")
    }

    @Test
    fun `the search agrees with brute force where extra moves are needed, with Quantum and Possession`() {
        val compared = compareMated(18_000 until 21_000) { setOf(Mode.QUANTUM, Mode.POSSESSION) }
        assertTrue(compared.settled >= 2_000, "only ${compared.settled} positions settled")
        assertTrue(compared.without >= 100, "only ${compared.without} positions without a legal turn")
        assertTrue(compared.changing >= 500, "only ${compared.changing} captures would change a piece")
    }

    @Test
    fun `the search agrees with brute force where extra moves are needed, with Looking Glass`() {
        val compared = compareMated(21_000 until 28_000) { seed -> if (seed % 2 == 0) setOf(Mode.LOOKING_GLASS) else setOf(Mode.LOOKING_GLASS, Mode.POSSESSION) }
        assertTrue(compared.settled >= 3_000, "only ${compared.settled} positions settled")
        assertTrue(compared.without >= 100, "only ${compared.without} positions without a legal turn")
        assertTrue(compared.needSeveral >= 10, "only ${compared.needSeveral} positions that need several extra moves")
        assertTrue(compared.changing >= 500, "only ${compared.changing} moves would change a piece")
    }

    @Test
    fun `the search agrees with brute force where extra moves are needed, with every mode on the boards`() {
        val compared = compareMated(28_000 until 31_000) { seed -> setOfNotNull(Mode.QUANTUM, Mode.LOOKING_GLASS, Mode.POSSESSION.takeIf { seed % 2 == 0 }) }
        assertTrue(compared.settled >= 2_000, "only ${compared.settled} positions settled")
        assertTrue(compared.without >= 100, "only ${compared.without} positions without a legal turn")
        assertTrue(compared.changing >= 500, "only ${compared.changing} moves would change a piece")
    }

    /**
     * White's only legal turn sends the half on a1 to where a knight stood on its own past board. On
     * the other timeline's, a queen stood there, which takes the king if the half turns out not to
     * be real. Until that's known, the boards look the same after either.
     */
    @Test
    fun `turns that only differ in what a measurement can find are told apart`() {
        val half = Piece(PieceType.KNIGHT, Side.WHITE, moved = true, pair = 1)
        val latest = board("Pb3", "pb4", "Pc2", "pc3", "Pf2", "pf3", "Pg3", "pg4").with(listOf("a1", "h1").map { Square.parse(it) to half })
        // Leaves the knights no squares on these boards, and the pawns none either.
        val full = board("Pa3", "Pb3", "Pc2", "Pc1", "Pf1", "Pf2", "Pg3", "Ph3")
        fun past(piece: String) = listOf(board("Kh1", piece), board(), board(), board(), full, board())
        for (safe in listOf(1, -1)) for (modes in listOf(setOf(Mode.QUANTUM), setOf(Mode.QUANTUM, Mode.POSSESSION), setOf(Mode.QUANTUM, Mode.LOOKING_GLASS))) {
            val state = GameState(
                mapOf(
                    0 to Timeline(0, 6, listOf(latest)),
                    safe to Timeline(safe, 2, past("na1"), 0),
                    -safe to Timeline(-safe, 2, past("qa1"), 0),
                ),
                Side.WHITE, modes = modes,
            )
            val legal = listOf(Move(Pos.of(0, 6, "a1"), Pos.of(safe, 2, "a1")))
            assertEquals(legal, state.allMoves().filter { !state.apply(it).isInCheck(Side.WHITE) }, "L$safe, $modes")
            assertEquals(legal, TurnWalker(1_000, maxOptionalMoves = 1).walk(state) { true }?.turnMoves, "L$safe, $modes")
            assertTrue(BruteForce(1_000).hasLegalTurn(state), "L$safe, $modes")
        }
    }

    /**
     * How many positions [compareMated] settled, how many of those had no legal turn or only ones that
     * need several extra moves, and how many moves that change a piece the searches had to try.
     */
    private class Compared(val settled: Int, val without: Int, val needSeveral: Int, val changing: Int)

    /** Compares the searches with brute force on the [matedPresent] position of each of [seeds], several at once. */
    private fun compareMated(seeds: IntRange, modes: (Int) -> Set<Mode>): Compared {
        val each = Parallel.map(seeds.toList(), Parallel.threads) { seed -> compareMated(seed, modes(seed)) }.filterNotNull()
        val all = Compared(each.size, each.sumOf { it.without }, each.sumOf { it.needSeveral }, each.sumOf { it.changing })
        println("Compared ${all.settled} positions, ${all.without} of them without a legal turn, ${all.needSeveral} needing several extra moves; ${all.changing} moves that change a piece to choose from")
        return all
    }

    /** The same for the position of [seed] alone, or null if brute force can't settle it. */
    private fun compareMated(seed: Int, modes: Set<Mode>): Compared? {
        val state = matedPresent(Random(seed), modes)
        val expected = settledOrNull { BruteForce(8_000).hasLegalTurn(state) } ?: return null
        for ((name, result) in listOf("whole search" to TurnSearch(100_000).findLegalTurn(state), "exact stage" to TurnSearch(100_000).exact(state, state.quantum))) {
            assertEquals(expected, result.settled(), "$name, seed $seed")
            if (result is TurnSearchResult.Found) assertLegal(state, result.result, "$name, seed $seed")
        }
        val needsSeveral = expected && settledOrNull { BruteForce(8_000).hasLegalTurn(state, extraMoves = 1) } == false
        return Compared(1, if (expected) 0 else 1, if (needsSeveral) 1 else 0, state.allMoves().count { state.changesPiece(it) })
    }

    private fun settledOrNull(search: () -> Boolean): Boolean? = try {
        search()
    } catch (_: BudgetExceeded) {
        null
    }

    private fun TurnSearchResult.settled(): Boolean? = when (this) {
        is TurnSearchResult.Found -> true
        TurnSearchResult.NoLegalTurn -> false
        TurnSearchResult.Inconclusive -> null
    }
}
