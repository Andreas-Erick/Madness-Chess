package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.Puzzles
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The whole command, with models that answer from memory. */
class MainTest {
    private val folder: Path = Files.createTempDirectory("bench")
    private val set = PuzzleSet(1, mapOf(Group.ONE_BOARD to Puzzles.all.take(2), Group.THROUGH_TIME to Puzzles.all.drop(2).take(1)))
    private val out = StringBuilder()
    private val asked = AtomicInteger()

    @AfterTest
    fun clean() {
        folder.toFile().deleteRecursively()
    }

    private fun models(vararg extra: String) = folder.resolve("models.json").apply {
        writeText("""{"models": [${(listOf("""{"name": "One", "provider": "gemini", "model": "m"}""") + extra).joinToString()}]}""")
    }

    private fun answering(answer: (Int) -> Reply): (ModelConfig) -> Model = { Model { _, _ -> synchronized(this) { answer(asked.incrementAndGet()) } } }

    private fun run(games: Int = 0, set: PuzzleSet = this.set, connect: (ModelConfig) -> Model): Int {
        out.clear()
        val puzzles = folder.resolve("set.txt").apply { writeText(set.encode()) }
        val args = arrayOf("run", "--models", "$folder/models.json", "--puzzles", "$puzzles", "--out", "$folder/results", "--games", "$games")
        return Main(connect) { synchronized(out) { out.appendLine(it) } }.run(args)
    }

    private val report get() = folder.resolve("results/results.md").readText()

    @Test
    fun `a second run asks nothing that has been answered`() {
        models()
        assertEquals(0, run(games = 1, connect = answering { reply("no idea") }), out.toString())
        // Two tries for each of three puzzles, and for the first turn of the game.
        assertEquals(8, asked.get())
        assertContains(report, "| One | 0/2 (0%) | 0/1 (0%)")
        val first = report
        assertEquals(0, run(games = 1, connect = answering { error("asked again") }))
        assertEquals(first, report)
    }

    @Test
    fun `what a dropped connection left out is asked in the next run`() {
        models()
        assertEquals(1, run(connect = answering { if (it == 1) throw ModelUnavailable("dropped") else reply("no idea") }))
        assertContains(out, "dropped")
        assertContains(report, "| One | 0/1 (0%) |")
        asked.set(0)
        assertEquals(0, run(connect = answering { reply("no idea") }))
        assertEquals(2, asked.get())
        assertContains(report, "| One | 0/2 (0%) |")
    }

    @Test
    fun `a model that can't be reached three times in a row is left for later`() {
        models()
        assertEquals(1, run(games = 5, connect = answering { throw ModelUnavailable("bad key") }))
        assertEquals(3, asked.get())
    }

    @Test
    fun `results from another set or other settings aren't mixed in`() {
        models()
        run(connect = answering { reply("no idea") })
        val before = report
        asked.set(0)
        assertEquals(2, run(set = PuzzleSet(2, set.puzzles), connect = answering { reply("no idea") }))
        assertContains(out, "another puzzle set")
        folder.resolve("models.json").writeText("""{"models": [{"name": "One", "provider": "gemini", "model": "other"}]}""")
        assertEquals(2, run(connect = answering { reply("no idea") }))
        assertContains(out, "One")
        assertEquals(0, asked.get())
        assertEquals(before, report)
    }

    @Test
    fun `models can be added, and the ones there stay in the table`() {
        models()
        run(connect = answering { reply("no idea") })
        // On Windows, folders named "One" and "one" are the same.
        folder.resolve("models.json").writeText("""{"models": [{"name": "one", "provider": "gemini", "model": "m"}, {"name": "a/b", "provider": "gemini", "model": "m"}]}""")
        asked.set(0)
        assertEquals(0, run(connect = answering { reply("no idea") }), out.toString())
        assertEquals(12, asked.get())
        for (name in listOf("One", "one", "a/b")) assertContains(report, "| $name |")
    }

    @Test
    fun `the transcript has the question and the answer`() {
        models()
        run(connect = answering { reply("my thoughts") })
        val files = folder.resolve("results").toFile().walk().filter { it.name.startsWith("puzzle") }.toList()
        assertEquals(3, files.size)
        for (file in files) for (part in listOf("my thoughts", "You play White", "last try")) assertContains(file.readText(), part)
    }

    @Test
    fun `mistakes on the command line are explained`() {
        fun code(vararg args: String): Int = Main({ error("unused") }) { out.appendLine(it) }.run(arrayOf(*args))
        assertEquals(2, code())
        assertContains(out, "--models")
        assertEquals(2, code("run", "--models", "nowhere.json", "--puzzles", "x", "--out", "$folder/r"))
        assertContains(out, "nowhere.json")
        assertEquals(2, code("run", "--modles", "x"))
        assertContains(out, "--modles")
        assertEquals(2, code("puzzles", "--seed", "abc", "--out", "$folder/s"))
        assertFalse(folder.resolve("r").exists())
    }

    @Test
    fun `an existing puzzle set isn't overwritten`() {
        val file = folder.resolve("mine.txt").apply { writeText("mine") }
        assertEquals(2, Main({ error("unused") }) { out.appendLine(it) }.run(arrayOf("puzzles", "--seed", "1", "--per-group", "1", "--out", "$file")))
        assertEquals("mine", file.readText())
        assertTrue("exists" in out)
    }

    @Test
    fun `a connection dropped at the second try keeps the first answer, and gives no third try`() {
        models()
        val one = PuzzleSet(1, mapOf(Group.ONE_BOARD to Puzzles.all.take(1)))
        run(games = 1, set = one, connect = answering { if (it % 2 == 0) throw ModelUnavailable("dropped") else reply("first answer") })
        // The puzzle and the game each had one answer.
        assertContains(report, "| 2 | 0 | 0 | 0 | 2 | 200 / 20 |")
        val questions = ArrayList<List<Message>>()
        assertEquals(0, run(games = 1, set = one) { Model { _, messages -> questions += messages; reply("second answer") } })
        assertEquals(2, questions.size)
        for (question in questions) {
            assertEquals(3, question.size)
            assertEquals("first answer", question[1].text)
            assertContains(question[2].text, "last try")
        }
        assertContains(report, "| 4 | 0 | 0 | 0 | 0 | 400 / 40 |")
    }

    @Test
    fun `asking for fewer games keeps the ones that were played`() {
        models()
        run(games = 2, connect = answering { reply("no idea") })
        assertContains(report, "| 0/2 |")
        assertEquals(0, run(games = 0, connect = answering { error("asked again") }))
        assertContains(report, "| 0/2 |")
    }

    @Test
    fun `an answer that can't be saved is reported, and the rest goes on`() {
        models()
        folder.resolve("results/model-one/puzzle-one-board-1.json.tmp/in-the-way").toFile().mkdirs()
        assertEquals(1, run(connect = answering { reply("no idea") }))
        assertContains(out, "One board 1/2: not run")
        assertContains(report, "| One | 0/1 (0%) | 0/1 (0%) |")
    }
}
