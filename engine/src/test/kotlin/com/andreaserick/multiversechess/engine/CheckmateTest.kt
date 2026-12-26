package com.andreaserick.multiversechess.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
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

    @Test
    fun `running out of budget is never an ending`() {
        for (budget in listOf(1, 10, 100, 2_001, 3_000)) {
            assertNotEquals(TurnSearchResult.NoLegalTurn, TurnSearch(budget).findLegalTurn(needsTwoExtra), "budget $budget")
        }
    }

    /** Plays random games of few pieces, comparing each position brute force can settle with every search that can end a game. */
    @Test
    fun `the search agrees with brute force`() {
        var settled = 0
        var without = 0
        val compared = sortedMapOf<String, Int>()
        for (seed in 0 until 400) {
            val random = Random(seed)
            var state = randomPosition(random)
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
                        assertEquals(expected, found, "$name, seed $seed step $step")
                        compared.merge(name, 1, Int::plus)
                    }
                }
                state = randomStep(state, random) ?: break
            }
        }
        println("Compared $settled positions, $without of them without a legal turn; settled by each search: $compared")
        assertTrue(settled >= 2_000, "only $settled positions settled")
        assertTrue(without >= 50, "only $without positions without a legal turn")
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
