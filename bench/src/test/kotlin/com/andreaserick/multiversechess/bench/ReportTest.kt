package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.Side
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReportTest {
    private fun exchange(problem: String? = null, stop: Stop = Stop.COMPLETE) = Exchange("q", Reply("a", 1_000_000, 100_000, stop), problem)
    private fun puzzle(result: PuzzleResult, vararg exchanges: Exchange = arrayOf(exchange())) = PuzzleOutcome(result, exchanges.toList())
    private fun game(result: GameResult?, vararg exchanges: Exchange) = GameRecord(Side.WHITE, 1, emptyList(), exchanges.toList(), result)

    private fun row(results: ModelResults): Map<String, String> {
        val lines = Report.table(listOf(results)).lines().filter { it.startsWith("|") }
        fun cells(line: String) = line.trim('|').split('|').map { it.trim() }
        return cells(lines[0]).zip(cells(lines[2])).toMap()
    }

    private val results = ModelResults(
        name = "M", inputPrice = 4.0, outputPrice = 20.0,
        puzzles = mapOf(
            Group.ONE_BOARD to listOf(
                puzzle(PuzzleResult.SOLVED, exchange("illegal"), exchange()), puzzle(PuzzleResult.NOT_MATE),
                puzzle(PuzzleResult.UNJUDGED), null, puzzle(PuzzleResult.CUT_OFF, exchange(stop = Stop.CUT_OFF)),
            ),
            Group.THROUGH_TIME to listOf(null),
        ),
        games = listOf(
            game(GameResult.WIN), game(GameResult.DRAW), game(GameResult.UNFINISHED), game(GameResult.LOSS),
            game(GameResult.LOSS_ILLEGAL, exchange("x"), exchange("y")), game(null, exchange()), null,
        ),
    )

    @Test
    fun `puzzles are scored over those that were judged`() {
        val row = row(results)
        assertEquals("1/3 (33%)", row["One board"])
        assertEquals("–", row["Through time"])
        assertEquals("1", row["Unjudged"])
    }

    @Test
    fun `a draw and an unfinished game are half a point`() {
        val row = row(results)
        assertEquals("2/5", row["Game points"])
        assertEquals("1 / 1 / 2 / 1", row["Won / drawn / lost / unfinished"])
    }

    @Test
    fun `what wasn't run, illegal and cut off answers are counted`() {
        val row = row(results)
        // Two puzzles, a game that was interrupted and one that never started.
        assertEquals("4", row["Not run"])
        assertEquals("3", row["Illegal"])
        assertEquals("1", row["Cut off"])
        assertEquals("0", row["Refused"])
    }

    @Test
    fun `tokens and cost cover every question, even of unfinished games`() {
        val row = row(results)
        assertEquals("8.00M / 800k", row["Tokens in / out"])
        assertEquals("$48.00", row["Cost"])
        val free = ModelResults("M", null, null, results.puzzles, results.games)
        assertEquals("–", row(free)["Cost"])
    }

    @Test
    fun `the best model comes first, and names can't break the table`() {
        val worse = ModelResults("A | b", null, null, mapOf(Group.ONE_BOARD to listOf(puzzle(PuzzleResult.ILLEGAL), null)), emptyList())
        val table = Report.table(listOf(worse, results))
        assertTrue(table.indexOf("| M |") < table.indexOf("A \\| b"))
        assertContains(table, "A \\| b")
    }

    @Test
    fun `a model that has only just started doesn't come first`() {
        val started = ModelResults("Started", null, null, mapOf(Group.ONE_BOARD to listOf(puzzle(PuzzleResult.SOLVED), null)), emptyList())
        val done = ModelResults("Done", null, null, mapOf(Group.ONE_BOARD to listOf(puzzle(PuzzleResult.SOLVED), puzzle(PuzzleResult.NOT_MATE))), emptyList())
        val table = Report.table(listOf(started, done))
        assertTrue(table.indexOf("Done") < table.indexOf("Started"))
    }
}
