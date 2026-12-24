package com.andreaserick.multiversechess.bench

import java.util.Locale

/** What a model did. A puzzle or game that wasn't run is null; a game without a result was interrupted. */
class ModelResults(
    val name: String,
    val inputPrice: Double?,
    val outputPrice: Double?,
    val puzzles: Map<Group, List<PuzzleOutcome?>>,
    val games: List<GameRecord?>,
) {
    internal val outcomes = puzzles.values.flatten()
    internal val finished = games.mapNotNull { it?.result }
    internal val exchanges = outcomes.filterNotNull().flatMap { it.exchanges } + games.filterNotNull().flatMap { it.exchanges }
    internal val points = finished.sumOf { result ->
        when (result) {
            GameResult.WIN -> 1.0
            GameResult.DRAW, GameResult.UNFINISHED -> 0.5
            else -> 0.0
        }
    }

    internal fun judged(outcomes: List<PuzzleOutcome?>) = outcomes.filterNotNull().filter { it.result != null && it.result != PuzzleResult.UNJUDGED }

    internal fun solved(outcomes: List<PuzzleOutcome?>) = outcomes.count { it?.result == PuzzleResult.SOLVED }

    internal val notRun = outcomes.count { it?.result == null } + games.count { it?.result == null }

    internal val solvedShare: Double get() = judged(outcomes).size.let { if (it == 0) 0.0 else solved(outcomes).toDouble() / it }
}

/** The table of results. */
object Report {
    private const val NONE = "–"

    fun markdown(set: PuzzleSet, results: List<ModelResults>): String = buildString {
        appendLine("# Multiverse chess benchmark")
        appendLine()
        appendLine("Puzzle set ${set.hash} (seed ${set.seed}), rules version ${Rules.VERSION}. Games are against the computer, with at most ${GameRun.TIMELINE_LIMIT} timelines created by each side and ${GameRun.MAX_TURNS} turns by the model.")
        appendLine()
        append(table(results))
        appendLine()
        appendLine("- **Puzzles**: solved out of those judged. *Unjudged* ones, where the engine couldn't tell if the turn was mate, and those *not run* are left out.")
        appendLine("- **Game points**: 1 for a win, half for a draw or an unfinished game, out of the games that ended. A game is unfinished at the turn limit, or if the engine can't settle whether it's over.")
        appendLine("- **Illegal**, **cut off** and **refused** count answers. One illegal turn may be corrected; a second one, or an answer cut off or refused, fails the puzzle or loses the game.")
        appendLine("- With this few puzzles and games, small differences between models can be luck.")
    }

    /** One row for each of [results], the most puzzles solved first, but models that aren't done yet last. */
    fun table(results: List<ModelResults>): String {
        val columns = listOf("Model") + Group.entries.map { it.title } +
            listOf("Game points", "Won / drawn / lost / unfinished", "Illegal", "Cut off", "Refused", "Unjudged", "Not run", "Tokens in / out", "Cost")
        val rows = results.sortedWith(compareBy<ModelResults> { it.notRun > 0 }.thenByDescending { it.solvedShare }.thenByDescending { it.points }).map(::row)
        return (listOf(columns, columns.map { "---" }) + rows).joinToString("") { "| ${it.joinToString(" | ")} |\n" }
    }

    private fun row(results: ModelResults): List<String> = with(results) {
        val input = exchanges.sumOf { it.reply.inputTokens }
        val output = exchanges.sumOf { it.reply.outputTokens }
        val won = finished.count { it == GameResult.WIN }
        val drawn = finished.count { it == GameResult.DRAW }
        val unfinished = finished.count { it == GameResult.UNFINISHED }
        val cost = if (inputPrice == null || outputPrice == null) null else (input * inputPrice + output * outputPrice) / 1_000_000
        listOf(name.replace("|", "\\|").replace("\n", " ")) +
            Group.entries.map { group ->
                val all = puzzles[group].orEmpty()
                val judged = judged(all).size
                if (judged == 0) NONE else "${solved(all)}/$judged (${Math.round(100.0 * solved(all) / judged)}%)"
            } +
            listOf(
                if (finished.isEmpty()) NONE else "${number(points)}/${finished.size}",
                if (finished.isEmpty()) NONE else "$won / $drawn / ${finished.size - won - drawn - unfinished} / $unfinished",
                "${exchanges.count { it.problem != null }}",
                "${exchanges.count { it.reply.stop == Stop.CUT_OFF }}",
                "${exchanges.count { it.reply.stop == Stop.REFUSED }}",
                "${outcomes.count { it?.result == PuzzleResult.UNJUDGED }}",
                "$notRun",
                "${tokens(input)} / ${tokens(output)}",
                cost?.let { "$" + String.format(Locale.ROOT, "%.2f", it) } ?: NONE,
            )
    }

    private fun number(value: Double) = if (value % 1.0 == 0.0) "${value.toInt()}" else "$value"

    private fun tokens(count: Long): String = when {
        count >= 1_000_000 -> String.format(Locale.ROOT, "%.2fM", count / 1e6)
        count >= 1_000 -> "${Math.round(count / 1e3)}k"
        else -> "$count"
    }
}
