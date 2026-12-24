package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.Side
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The folder a run's answers are kept in: one file for each puzzle and game, with everything that was
 * asked and answered. They can be read by anyone who wants to check a score, and a run that was stopped
 * goes on from them.
 */
class RunFolder private constructor(private val path: Path, private val about: JSONObject) {
    /** Every model with answers here, in this run or an earlier one. */
    class Entry(val name: String, val inputPrice: Double?, val outputPrice: Double?)

    val entries: List<Entry> get() = models(about).map { Entry(it.getString("name"), it.price("inputPrice"), it.price("outputPrice")) }

    fun puzzle(model: String, group: Group, index: Int): PuzzleOutcome? = read(puzzleFile(model, group, index)) { json ->
        PuzzleOutcome(json.optString("result").ifEmpty { null }?.let { PuzzleResult.valueOf(it) }, exchanges(json))
    }

    fun savePuzzle(model: String, group: Group, index: Int, outcome: PuzzleOutcome) =
        write(puzzleFile(model, group, index), JSONObject().put("result", outcome.result?.name).put("exchanges", json(outcome.exchanges)))

    fun game(model: String, index: Int): GameRecord? = read(gameFile(model, index)) { json ->
        GameRecord(
            side = Side.valueOf(json.getString("side")),
            seed = json.getLong("seed"),
            turns = json.getJSONArray("turns").map { it as String },
            exchanges = exchanges(json),
            result = json.optString("result").ifEmpty { null }?.let { GameResult.valueOf(it) },
            open = json.optInt("open"),
        )
    }

    fun saveGame(model: String, index: Int, game: GameRecord) = write(
        gameFile(model, index),
        JSONObject().put("side", game.side.name).put("seed", game.seed).put("result", game.result?.name)
            .put("open", game.open).put("turns", JSONArray(game.turns)).put("exchanges", json(game.exchanges)),
    )

    /** How many games [model] has here, also from a run that asked for more. */
    fun games(model: String): Int = generateSequence(0) { it + 1 }.first { !gameFile(model, it).exists() }

    fun saveReport(markdown: String) = writeSafely(path.resolve("results.md"), markdown)

    private fun puzzleFile(model: String, group: Group, index: Int) =
        folder(model).resolve("puzzle-${group.name.lowercase().replace('_', '-')}-${index + 1}.json")

    private fun gameFile(model: String, index: Int) = folder(model).resolve("game-${index + 1}.json")

    private fun folder(model: String): Path = path.resolve(models(about).first { it.getString("name") == model }.getString("folder"))

    private fun exchanges(json: JSONObject): List<Exchange> = json.getJSONArray("exchanges").map {
        val exchange = it as JSONObject
        Exchange(
            prompt = exchange.getString("prompt"),
            reply = Reply(exchange.getString("answer"), exchange.getLong("inputTokens"), exchange.getLong("outputTokens"), Stop.valueOf(exchange.getString("stop"))),
            problem = exchange.optString("problem").ifEmpty { null },
        )
    }

    private fun json(exchanges: List<Exchange>) = JSONArray(
        exchanges.map {
            JSONObject().put("prompt", it.prompt).put("answer", it.reply.text).put("stop", it.reply.stop.name)
                .put("inputTokens", it.reply.inputTokens).put("outputTokens", it.reply.outputTokens).put("problem", it.problem)
        },
    )

    companion object {
        /**
         * The folder at [path], ready for [configs] to answer [set]. Throws [IllegalArgumentException], and
         * changes nothing, if it has answers that can't be compared with the new ones.
         */
        fun open(path: Path, set: PuzzleSet, configs: List<ModelConfig>): RunFolder {
            val file = path.resolve("run.json")
            val about = read(file) { it } ?: JSONObject().put("puzzleSet", set.hash).put("seed", set.seed).put("rules", Rules.VERSION)
                .put("timelineLimit", GameRun.TIMELINE_LIMIT).put("maxTurns", GameRun.MAX_TURNS).put("models", JSONArray())
            require(about.optString("puzzleSet") == set.hash) { "$path has results for another puzzle set. Choose another folder with --out." }
            val same = about.optInt("rules") == Rules.VERSION && about.optInt("timelineLimit") == GameRun.TIMELINE_LIMIT && about.optInt("maxTurns") == GameRun.MAX_TURNS
            require(same) { "$path has results from another version of the benchmark. Choose another folder with --out." }
            for (config in configs) {
                val known = models(about).firstOrNull { it.getString("name") == config.name }
                require(known == null || known.getString("settings") == config.fingerprint) {
                    "$path has results for ${config.name} with other settings. Give it another name, or choose another folder with --out."
                }
                val entry = known ?: JSONObject().put("name", config.name).put("folder", freeFolder(about, config.name))
                    .put("settings", config.fingerprint).also { about.getJSONArray("models").put(it) }
                entry.put("inputPrice", config.inputPrice).put("outputPrice", config.outputPrice)
            }
            write(file, about)
            return RunFolder(path, about)
        }

        private fun models(about: JSONObject): List<JSONObject> = about.getJSONArray("models").map { it as JSONObject }

        private fun JSONObject.price(field: String): Double? = if (has(field)) getDouble(field) else null

        /** A folder name for [model] that no other model has, also where upper and lower case are the same. */
        private fun freeFolder(about: JSONObject, model: String): String {
            val plain = model.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(60).ifEmpty { "model" }
            val taken = models(about).map { it.getString("folder") }.toSet()
            return generateSequence(1) { it + 1 }.map { if (it == 1) "model-$plain" else "model-$plain-$it" }.first { it !in taken }
        }

        private fun <T> read(file: Path, parse: (JSONObject) -> T): T? {
            if (!file.exists()) return null
            return try {
                parse(JSONObject(file.readText()))
            } catch (e: JSONException) {
                throw IllegalArgumentException("$file is damaged: ${e.message}")
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException("$file is damaged: ${e.message}")
            }
        }

        private fun write(file: Path, json: JSONObject) = writeSafely(file, json.toString(2))

        /** Writes beside [file] first, so stopping midway never leaves half a file. */
        private fun writeSafely(file: Path, text: String) {
            Files.createDirectories(file.parent)
            val temporary = file.resolveSibling("${file.fileName}.tmp")
            temporary.writeText(text)
            for (attempt in 1..MOVES) {
                try {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                    return
                } catch (e: FileSystemException) {
                    // On Windows, another program that has the file open, such as a virus scanner, is in the way.
                    if (attempt == MOVES) throw e
                    Thread.sleep(200)
                }
            }
        }

        private const val MOVES = 10
    }
}
