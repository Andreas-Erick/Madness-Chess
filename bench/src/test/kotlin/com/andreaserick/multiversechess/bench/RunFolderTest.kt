package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.Side
import java.nio.file.Files
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class RunFolderTest {
    private val path = Files.createTempDirectory("bench")
    private val config = ModelConfig.readAll("""{"models": [{"name": "M", "provider": "gemini", "model": "m"}]}""").single()
    private val set = PuzzleSet(1, mapOf(Group.ONE_BOARD to emptyList()))
    private val exchange = Exchange("q\n\"ü\"", Reply("a", 3, 4, Stop.CUT_OFF), "wrong")

    @AfterTest
    fun clean() {
        path.toFile().deleteRecursively()
    }

    @Test
    fun `puzzles and games come back as they were saved`() {
        RunFolder.open(path, set, listOf(config)).apply {
            savePuzzle("M", Group.ONE_BOARD, 0, PuzzleOutcome(PuzzleResult.ILLEGAL, listOf(exchange)))
            saveGame("M", 2, GameRecord(Side.BLACK, 3, listOf("L0 e2e4"), listOf(exchange), null))
        }
        val folder = RunFolder.open(path, set, listOf(config))
        val puzzle = folder.puzzle("M", Group.ONE_BOARD, 0)!!
        assertEquals(PuzzleResult.ILLEGAL, puzzle.result)
        val back = puzzle.exchanges.single()
        assertEquals(listOf<Any?>(exchange.prompt, "a", 3L, 4L, Stop.CUT_OFF, "wrong"), back.run { listOf(prompt, reply.text, reply.inputTokens, reply.outputTokens, reply.stop, problem) })
        val game = folder.game("M", 2)!!
        assertEquals(listOf<Any?>(Side.BLACK, 3L, listOf("L0 e2e4"), 1, null), game.run { listOf(side, seed, turns, exchanges.size, result) })
        assertNull(folder.puzzle("M", Group.ONE_BOARD, 1))
        assertNull(folder.game("M", 0))
    }

    @Test
    fun `a damaged file is named, not taken for an answer`() {
        val folder = RunFolder.open(path, set, listOf(config))
        folder.saveGame("M", 0, GameRecord(Side.WHITE, 1, emptyList(), emptyList(), null))
        val file = path.toFile().walk().first { it.name.startsWith("game") }
        file.toPath().writeText("{")
        assertContains(assertFailsWith<IllegalArgumentException> { folder.game("M", 0) }.message!!, file.name)
    }
}
