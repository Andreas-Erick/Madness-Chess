package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.Side
import java.io.IOException
import java.nio.file.Path
import kotlin.concurrent.thread
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    exitProcess(Main({ it.connect(System::getenv) }, ::println).run(args))
}

/** The command line. [connect] makes a model from its settings, and [say] tells the user something. */
internal class Main(private val connect: (ModelConfig) -> Model, private val say: (String) -> Unit) {
    /** Does what [args] ask. Returns 0 if everything was done, 1 if some answers are missing, 2 if it couldn't start. */
    fun run(args: Array<String>): Int = try {
        when (args.firstOrNull()) {
            "puzzles" -> makePuzzles(options(args, "seed", "out", "per-group"))
            "run" -> runModels(options(args, "models", "puzzles", "out", "games"))
            else -> throw IllegalArgumentException("Choose what to do.\n$USAGE")
        }
    } catch (e: IllegalArgumentException) {
        say(e.message ?: "Something in the command is wrong.")
        2
    } catch (e: IOException) {
        say("A file can't be read or written: ${e.message}")
        2
    }

    private fun makePuzzles(options: Map<String, String>): Int {
        val seed = options.number("seed", null)
        val perGroup = options.number("per-group", 20).toInt()
        val file = Path.of(options.needed("out"))
        require(perGroup > 0) { "--per-group must be more than 0." }
        require(!file.exists()) { "$file already exists. Choose another name." }
        say("Making ${perGroup * Group.entries.size} puzzles. This can take a few minutes.")
        val set = PuzzleSet.generate(seed, perGroup, threads = (Runtime.getRuntime().availableProcessors() - 1).coerceAtLeast(1))
        file.toAbsolutePath().parent.toFile().mkdirs()
        file.writeText(set.encode())
        say("Puzzle set ${set.hash} is in $file.")
        return 0
    }

    private fun runModels(options: Map<String, String>): Int {
        val configs = ModelConfig.readAll(read(options.needed("models")))
        val set = PuzzleSet.decode(read(options.needed("puzzles")))
        val path = Path.of(options.needed("out"))
        val games = options.number("games", 10).toInt()
        require(games >= 0) { "--games can't be less than 0." }
        // Before anything is asked or written, so a missing key is noticed at once.
        val models = configs.associateWith(connect)
        val folder = RunFolder.open(path, set, configs)

        val jobs = configs.associateWith { jobs(folder, set, games, it.name) }
        val most = jobs.values.flatten().sumOf { it.questions }
        say("${configs.size} models, ${jobs.values.sumOf { it.size }} puzzles and games to go: at most $most questions.")
        val threads = configs.map { config ->
            thread(name = config.name) {
                work(config.name, models.getValue(config), jobs.getValue(config))
                synchronized(this) { report(folder, set, games) }
            }
        }
        threads.forEach { it.join() }
        report(folder, set, games)
        say("The results are in ${path.resolve("results.md")}.")
        val missing = configs.sumOf { jobs(folder, set, games, it.name).size }
        if (missing == 0) return 0
        say("$missing puzzles and games are still to be run. Run the same command again to continue.")
        return 1
    }

    /** One puzzle or game a model still has to do, taking at most [questions]. [run] returns how it went. */
    private class Job(val label: String, val questions: Int, val run: (Model) -> String)

    private fun jobs(folder: RunFolder, set: PuzzleSet, games: Int, name: String): List<Job> = buildList {
        for ((group, puzzles) in set.puzzles) for ((i, puzzle) in puzzles.withIndex()) {
            val earlier = folder.puzzle(name, group, i)
            if (earlier?.result != null) continue
            add(Job("${group.title} ${i + 1}/${puzzles.size}", Asking.TRIES) { model ->
                PuzzleRun.play(model, puzzle, earlier) { folder.savePuzzle(name, group, i, it) }.also { folder.savePuzzle(name, group, i, it) }.result!!.name
            })
        }
        for (i in 0 until games) {
            val record = folder.game(name, i) ?: GameRecord(if (i % 2 == 0) Side.WHITE else Side.BLACK, i + 1L, emptyList(), emptyList(), null)
            if (record.result != null) continue
            add(Job("Game ${i + 1}/$games", GameRun.MAX_TURNS * Asking.TRIES) { model ->
                GameRun.play(model, record) { folder.saveGame(name, i, it) }.result!!.name
            })
        }
    }

    private fun work(name: String, model: Model, jobs: List<Job>) {
        var failures = 0
        for (job in jobs) {
            try {
                val result = job.run(model)
                failures = 0
                say("$name: ${job.label}: ${result.lowercase().replace('_', ' ')}")
                continue
            } catch (e: ModelUnavailable) {
                say("$name: ${job.label}: not run. ${e.message}")
            } catch (e: IOException) {
                say("$name: ${job.label}: not run. Its file can't be saved: $e")
            } catch (e: IllegalArgumentException) {
                say("$name: ${job.label}: not run. ${e.message}")
            }
            if (++failures == MAX_FAILURES) {
                say("$name: stopped after $MAX_FAILURES failures in a row.")
                return
            }
        }
    }

    private fun report(folder: RunFolder, set: PuzzleSet, games: Int) {
        val results = folder.entries.map { entry ->
            ModelResults(
                entry.name, entry.inputPrice, entry.outputPrice,
                puzzles = set.puzzles.mapValues { (group, puzzles) -> puzzles.indices.map { folder.puzzle(entry.name, group, it) } },
                games = List(maxOf(games, folder.games(entry.name))) { folder.game(entry.name, it) },
            )
        }
        folder.saveReport(Report.markdown(set, results))
    }

    private fun read(file: String): String {
        val path = Path.of(file)
        require(path.exists()) { "There's no file $file." }
        return path.readText()
    }

    private fun options(args: Array<String>, vararg known: String): Map<String, String> = args.drop(1).chunked(2).associate { pair ->
        val name = pair[0].removePrefix("--")
        require(pair[0].startsWith("--") && name in known) { "Unknown option ${pair[0]}.\n$USAGE" }
        name to requireNotNull(pair.getOrNull(1)) { "${pair[0]} needs a value." }
    }

    private fun Map<String, String>.needed(name: String): String = requireNotNull(this[name]) { "--$name is missing.\n$USAGE" }

    private fun Map<String, String>.number(name: String, default: Long?): Long {
        val text = this[name] ?: return requireNotNull(default) { "--$name is missing.\n$USAGE" }
        return requireNotNull(text.toLongOrNull()?.takeIf { it in -MAX_NUMBER..MAX_NUMBER }) { "--$name must be a whole number, not $text." }
    }

    private companion object {
        const val MAX_FAILURES = 3
        const val MAX_NUMBER = 1_000_000_000L
        const val USAGE = "  puzzles --seed 7 --out set.txt [--per-group 20]\n" +
            "  run --models models.json --puzzles set.txt --out results/first [--games 10]"
    }
}
