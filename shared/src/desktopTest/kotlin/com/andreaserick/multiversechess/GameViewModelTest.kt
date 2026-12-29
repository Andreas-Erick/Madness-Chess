package com.andreaserick.multiversechess

import com.andreaserick.multiversechess.ai.AiException
import com.andreaserick.multiversechess.ai.AiProvider
import com.andreaserick.multiversechess.engine.Board
import com.andreaserick.multiversechess.engine.GameMode
import com.andreaserick.multiversechess.engine.GameSession
import com.andreaserick.multiversechess.engine.GameState
import com.andreaserick.multiversechess.engine.InfernoProgress
import com.andreaserick.multiversechess.engine.Mode
import com.andreaserick.multiversechess.engine.Outcome
import com.andreaserick.multiversechess.engine.Piece
import com.andreaserick.multiversechess.engine.PieceType
import com.andreaserick.multiversechess.engine.Pos
import com.andreaserick.multiversechess.engine.Puzzles
import com.andreaserick.multiversechess.engine.SavedGame
import com.andreaserick.multiversechess.engine.Side
import com.andreaserick.multiversechess.engine.Soul
import com.andreaserick.multiversechess.engine.Timeline
import com.andreaserick.multiversechess.engine.Variant
import com.andreaserick.multiversechess.ui.Appearance
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import mockwebserver3.MockWebServer
import org.junit.jupiter.api.io.TempDir

/** What the game keeps on the device, and finds again the next time it's opened. */
class GameViewModelTest {
    @TempDir
    lateinit var dir: File
    private val games = Games()

    @AfterTest
    fun close() = games.close()

    /** Runs [action] where the app does: on the main thread. */
    private fun onMain(action: suspend () -> Unit) = runBlocking { withContext(Dispatchers.Main) { withTimeout(20_000) { action() } } }

    private suspend fun until(condition: () -> Boolean) {
        while (!condition()) delay(10)
    }

    /** Does [action] while every search it starts has yet to begin. */
    private fun beforeSearching(action: () -> Unit) {
        val searches = holdSearches()
        try {
            action()
        } finally {
            searches.countDown()
        }
    }

    private fun square(name: String, t: Int) = Pos.of(0, t, name)

    @Test
    fun `a turn is saved and offered under Continue game`() = onMain {
        val platform = FakePlatform(dir)
        val first = games.open(platform)
        first.startGame(GameMode())
        val start = first.session!!.state
        val t = start.present
        first.tap(square("e2", t))
        first.tap(square("e4", t))
        first.submit()
        until { !first.thinking && first.session!!.state.turnMoves.isEmpty() && first.session!!.state.sideToMove != start.sideToMove }
        until { File(dir, "game.txt").exists() && File(dir, "game.txt").readText().contains("e4", ignoreCase = true) }

        val next = games.open(platform)
        until { next.resumable != null }
        next.continueGame()
        assertEquals(first.session!!.state.sideToMove, next.session!!.state.sideToMove)
        assertEquals(first.session!!.state.present, next.session!!.state.present)
    }

    @Test
    fun `a move is on disk before the app closes right after it`() = onMain {
        for (round in 1..20) {
            val folder = File(dir, "$round").apply { mkdirs() }
            val game = games.open(FakePlatform(folder))
            game.startGame(GameMode())
            val t = game.session!!.state.present
            game.tap(square("e2", t))
            game.tap(square("e4", t))
            game.finishSaving()
            assertTrue(SavedGame.load(File(folder, "game.txt").readText())!!.game.state.turnMoves.isNotEmpty())
        }
    }

    @Test
    fun `with every mode on, a capture changes the piece, can be taken back, and is still there next time`() = onMain {
        val platform = FakePlatform(dir)
        val game = games.open(platform)
        game.startGame(GameMode(modes = Mode.entries.toSet()))
        fun move(from: String, to: String) {
            val t = game.session!!.state.present
            game.tap(square(from, t))
            game.tap(square(to, t))
        }
        suspend fun turn(from: String, to: String) {
            val side = game.session!!.state.sideToMove
            move(from, to)
            game.submit()
            until { !game.thinking && game.session!!.state.sideToMove != side }
        }
        fun GameViewModel.at(square: String) = session!!.state.let { it.pieceAt(square(square, it.timelines.getValue(0).end)) }
        turn("b1", "c3")
        turn("d7", "d5")

        move("c3", "d5")
        assertEquals(Piece(PieceType.PAWN, Side.WHITE, moved = true), game.at("d5"))
        game.undo()
        assertEquals(PieceType.KNIGHT, game.at("c3")?.type)
        assertEquals(Piece(PieceType.PAWN, Side.BLACK, moved = true), game.at("d5"))

        turn("c3", "d5")
        assertTrue("Nc3xd5=P" in game.session!!.log.last(), "${game.session!!.log}")
        game.finishSaving()

        val next = games.open(platform)
        until { next.resumable != null }
        next.continueGame()
        assertEquals(Mode.entries.toSet(), next.session!!.mode.modes)
        assertEquals(Piece(PieceType.PAWN, Side.WHITE, moved = true), next.at("d5"))
        assertEquals(game.session!!.log, next.session!!.log)
    }

    /** What a power cut would leave behind. */
    @Test
    fun `at every moment of saving there is a whole game on disk`() = onMain {
        val game = games.open(FakePlatform(dir))
        game.startGame(GameMode())
        game.finishSaving()
        val file = File(dir, "game.txt").toPath()
        val t = game.session!!.state.present
        var broken = 0
        var reads = 0
        val stop = AtomicBoolean()
        val reader = thread {
            while (!stop.get()) {
                val text = runCatching { Files.readString(file) }.getOrNull() ?: continue
                reads++
                if (runCatching { SavedGame.load(text) }.getOrNull() == null) broken++
            }
        }
        repeat(60) {
            game.tap(square("e2", t))
            game.tap(square("e4", t))
            game.undo()
            game.finishSaving()
        }
        stop.set(true)
        reader.join()
        assertTrue(reads > 0)
        assertEquals(0, broken, "of $reads reads")
    }

    @Test
    fun `the board stays as it is while a position is checked`() = onMain {
        val game = games.open(FakePlatform(dir))
        game.startGame(GameMode(modes = setOf(Mode.QUANTUM)))
        game.tap(square("b1", 0))
        val checked = game.session
        beforeSearching {
            game.claimNoLegalTurn()
            game.tap(square("e2", 0))
            assertSame(checked, game.session)
            game.toggleSplit()
            assertSame(checked, game.session)
            game.deselect()
            assertSame(checked, game.session)
        }
        until { !game.thinking }
        assertTrue(game.session!!.message!!.startsWith("There is a legal turn"), "${game.session!!.message}")
        // And then it's the player's again.
        game.tap(square("e2", 0))
        assertEquals(square("e2", 0), game.session!!.selected)
    }

    @Test
    fun `a check of a position that's gone doesn't leave the game waiting`() = onMain {
        val game = games.open(FakePlatform(dir))
        val puzzle = Puzzles.all.first()
        game.startPuzzle(puzzle)
        game.claimNoLegalTurn()
        game.showSolution()
        until { !game.thinking }
        assertTrue(game.session!!.solutionShown)
    }

    @Test
    fun `undo abandons a check, and another can follow it`() = onMain {
        val game = games.open(FakePlatform(dir))
        game.startGame(GameMode())
        val start = game.session!!.state
        game.tap(square("e2", 0))
        game.tap(square("e4", 0))
        beforeSearching {
            game.submit()
            game.undo()
            assertFalse(game.thinking)
            assertEquals(start, game.session!!.state)
            game.claimNoLegalTurn()
            assertTrue(game.thinking)
        }
        until { !game.thinking }
        assertEquals(start, game.session!!.state)
        assertTrue(game.session!!.message!!.startsWith("There is a legal turn"), "${game.session!!.message}")
    }

    @Test
    fun `tapping doesn't keep the computer from its turn`() = onMain {
        val game = games.open(FakePlatform(dir))
        game.startGame(GameMode(computerSide = Side.WHITE))
        while (game.session!!.state.sideToMove != Side.BLACK) {
            game.tap(square("e7", 0))
            yield()
        }
        assertFalse(game.thinking)
    }

    @Test
    fun `resigning during the computer's turn stops its search`() = onMain {
        val game = games.open(FakePlatform(dir))
        beforeSearching {
            game.startGame(GameMode(computerSide = Side.WHITE))
            assertTrue(game.thinking)
            game.resign()
            assertEquals(Outcome.Resignation(Side.WHITE), game.session!!.outcome)
            assertFalse(game.thinking)
        }
    }

    @Test
    fun `an invitation declined during the opponent's turn leaves them to play it`() = onMain {
        InvitingRelay().use { relay ->
            val computer = games.open(FakePlatform(File(dir, "computer").apply { mkdirs() }, relay.url))
            beforeSearching {
                computer.startGame(GameMode(computerSide = Side.WHITE))
                // Left while it's still being looked up.
                computer.joinFriend("ABCDEFGHJK")
                computer.back()
                assertNull(computer.connecting)
                assertTrue(computer.thinking)
            }
            until { computer.session!!.state.sideToMove == Side.BLACK }
            assertFalse(computer.thinking)

            val model = FakeDeviceModel()
            val game = games.open(FakePlatform(File(dir, "ai").apply { mkdirs() }, relay.url, model).also(model::chosenOn))
            game.startGame(GameMode(computerSide = Side.WHITE, aiOpponent = true))
            until { model.asked.size == 1 }
            game.joinFriend("ABCDEFGHJK")
            until { game.invitation != null }
            game.back()
            assertNull(game.invitation)
            assertTrue(game.thinking)
            game.openAiSettings()
            game.back()
            assertFalse(game.showingAiSettings)
            assertTrue(game.thinking)
            model.asked.single().complete("1\nHello")
            until { game.session!!.state.sideToMove == Side.BLACK }
            assertEquals("fake: “Hello”", game.aiRemark)
            assertEquals(1, model.asked.size)
        }
    }

    @Test
    fun `an invitation declined while a turn is checked leaves the check`() = onMain {
        InvitingRelay().use { relay ->
            val game = games.open(FakePlatform(dir, relay.url))
            game.startGame(GameMode())
            game.tap(square("e2", 0))
            game.tap(square("e4", 0))
            game.submit()
            game.joinFriend("ABCDEFGHJK")
            game.back()
            until { game.session!!.state.sideToMove == Side.BLACK }
            assertFalse(game.thinking)

            game.claimNoLegalTurn()
            game.joinFriend("ABCDEFGHJK")
            game.back()
            until { !game.thinking }
            assertTrue(game.session!!.message!!.startsWith("There is a legal turn"), "${game.session!!.message}")
        }
    }

    @Test
    fun `leaving a game or a puzzle stops what it was thinking about`() = onMain {
        val game = games.open(FakePlatform(dir))
        game.finishSaving()
        for (mode in listOf(GameMode(), GameMode(puzzle = Puzzles.all.first()))) {
            game.startGame(mode)
            beforeSearching {
                val check = game.jobOf { claimNoLegalTurn() }
                game.back()
                assertTrue(check.isCancelled, "$mode")
            }
            assertFalse(game.thinking)
            assertNull(game.session)
        }
        game.startGame(GameMode(computerSide = Side.WHITE))
        game.back()
        assertFalse(game.thinking)
        assertNull(game.session)
    }

    @Test
    fun `an invitation opened from the AI settings closes them`() = onMain {
        InvitingRelay().use { relay ->
            val model = FakeDeviceModel()
            val game = games.open(FakePlatform(dir, relay.url, model).also(model::chosenOn))
            game.finishSaving()
            game.openAiSettings()
            val test = game.jobOf { ai.test(ai.settings) }
            until { model.asked.size == 1 }
            game.joinFriend("not a code")
            assertTrue(game.showingAiSettings)
            game.joinFriend("ABCDEFGHJK")
            assertFalse(game.showingAiSettings)
            // As when the player closes them: the test message is given up, and the model unloaded.
            assertFalse(game.ai.testing)
            model.asked[0].complete("Too late")
            until { test.isCompleted }
            until { model.releases == 1 }
            until { game.invitation != null }
            game.acceptInvitation("Bo")
            until { game.online?.connected == true }

            // The link to the seat, from the menu's settings and from those over the game itself.
            game.back()
            game.openAiSettings()
            game.joinFriend("ABCDEFGHJK")
            assertFalse(game.showingAiSettings)
            until { game.online?.connected == true }
            game.openAiSettings()
            game.joinFriend("ABCDEFGHJK")
            assertFalse(game.showingAiSettings)
        }
    }

    /** The check takes a while here, with White's king attacked and 32 more boards to play, but the piece's return doesn't. */
    @Test
    fun `a piece returning from the Inferno ends a check of the position without it`() = onMain {
        val attacked = Board.parse("......k.", "........", "........", "........", "........", "........", "PPn.....", "KR......")
        val timelines = (-16..16).associateWith { l ->
            if (l == 0) Timeline(0, 4, listOf(attacked)) else Timeline(l, 4, listOf(Variant.STANDARD.board()), 0)
        }
        val modes = setOf(Mode.INFERNO)
        val saved = GameSession(GameMode(modes = modes), state = GameState(timelines, Side.WHITE, modes = modes), souls = listOf(Soul(PieceType.PAWN, Side.WHITE)))
        File(dir, "game.txt").writeText(SavedGame.encode(saved, InfernoProgress(mapOf(0 to 1))))
        val game = games.open(FakePlatform(dir))
        until { game.resumable != null }
        // The check is asked for before the piece is back.
        beforeSearching {
            game.continueGame()
            game.claimNoLegalTurn()
            assertTrue(game.thinking)
        }
        until { game.session!!.souls.single().freed }
        assertFalse(game.thinking)
    }

    @Test
    fun `a cancelled design leaves the one after it alone`() = onMain {
        val model = FakeDeviceModel()
        val game = games.open(FakePlatform(dir, deviceModels = model).also(model::chosenOn))
        game.finishSaving()
        game.openPuzzles()
        val cancelled = game.jobOf { designPuzzle(null) }
        until { model.asked.size == 1 }
        game.cancelDesign()
        game.designPuzzle(null)
        until { model.asked.size == 2 }

        model.asked[0].completeExceptionally(AiException("Too late"))
        until { cancelled.isCompleted }
        assertNotNull(game.designing)
        assertNull(game.designFailed)
        assertEquals(0, model.releases, "the second design still needs the model")

        model.asked[1].complete(PUZZLE_DRAFT)
        until { game.designing == null }
        assertEquals("Crossing over", game.session?.mode?.puzzle?.title)
    }

    @Test
    fun `leaving a design unloads the model on the device, unless a game needs it`() = onMain {
        val model = FakeDeviceModel()
        val game = games.open(FakePlatform(dir, deviceModels = model).also(model::chosenOn))
        game.finishSaving()
        suspend fun leaveDesign(): Job {
            game.openPuzzles()
            val design = game.jobOf { designPuzzle(null) }
            until { model.asked.lastOrNull()?.isCompleted == false }
            game.back()
            return design
        }
        val first = leaveDesign()
        model.asked.last().complete(PUZZLE_DRAFT)
        until { first.isCompleted }
        assertEquals(1, model.releases)

        val second = leaveDesign()
        val answer = model.asked.last()
        game.startGame(GameMode(computerSide = Side.WHITE, aiOpponent = true))
        answer.complete(PUZZLE_DRAFT)
        until { second.isCompleted }
        assertEquals(1, model.releases)
    }

    @Test
    fun `a design that fails unloads the model on the device`() = onMain {
        val model = FakeDeviceModel()
        val game = games.open(FakePlatform(dir, deviceModels = model).also(model::chosenOn))
        game.finishSaving()
        game.openPuzzles()
        val design = game.jobOf { designPuzzle(null) }
        until { model.asked.size == 1 }
        model.asked[0].completeExceptionally(AiException("No memory"))
        until { design.isCompleted }
        assertEquals("No memory", game.designFailed)
        assertNull(game.designing)
        game.back()
        until { model.releases == 1 }
        yield()
        assertEquals(1, model.releases)
    }

    @Test
    fun `a design that fails during a test message leaves the model for the test, until the settings are closed`() = onMain {
        val model = FakeDeviceModel()
        val game = games.open(FakePlatform(dir, deviceModels = model).also(model::chosenOn))
        game.finishSaving()
        game.openPuzzles()
        val design = game.jobOf { designPuzzle(null) }
        until { model.asked.size == 1 }
        game.openAiSettings()
        game.ai.test(game.ai.settings)
        until { model.asked.size == 2 }
        model.asked[0].completeExceptionally(AiException("No memory"))
        until { design.isCompleted }
        yield()
        assertEquals(0, model.releases, "the test still needs the model")
        model.asked[1].complete("Hello")
        until { !game.ai.testing }
        yield()
        assertEquals(0, model.releases, "the settings are still open")
        game.back()
        yield()
        assertEquals(1, model.releases)
    }

    @Test
    fun `closing the settings after a test message unloads the model, unless a game needs it`() = onMain {
        val model = FakeDeviceModel()
        val game = games.open(FakePlatform(dir, deviceModels = model).also(model::chosenOn))
        game.finishSaving()
        suspend fun testAndClose() {
            game.openAiSettings()
            game.ai.test(game.ai.settings)
            until { model.asked.lastOrNull()?.isCompleted == false }
            model.asked.last().complete("Hello")
            until { !game.ai.testing }
            game.back()
            yield()
        }
        testAndClose()
        assertEquals(1, model.releases)
        game.startGame(GameMode(computerSide = Side.WHITE, aiOpponent = true))
        testAndClose()
        assertEquals(1, model.releases)
    }

    @Test
    fun `closing the settings gives up a test message, and unloads the model once it has ended`() = onMain {
        val model = FakeDeviceModel()
        val game = games.open(FakePlatform(dir, deviceModels = model).also(model::chosenOn))
        game.finishSaving()
        game.openAiSettings()
        val test = game.jobOf { ai.test(ai.settings) }
        until { model.asked.size == 1 }
        game.back()
        yield()
        assertFalse(game.ai.testing)
        assertEquals(0, model.releases, "the model is still answering")
        model.asked[0].complete("Too late")
        until { test.isCompleted }
        yield()
        assertNull(game.ai.test)
        assertEquals(1, model.releases)
    }

    @Test
    fun `a replaced test message leaves the one after it waiting`() = onMain {
        val model = FakeDeviceModel()
        val game = games.open(FakePlatform(dir, deviceModels = model).also(model::chosenOn))
        game.finishSaving()
        val replaced = game.jobOf { ai.test(ai.settings) }
        until { model.asked.size == 1 }
        game.ai.test(game.ai.settings)
        until { model.asked.size == 2 }
        model.asked[0].complete("Too late")
        until { replaced.isCompleted }
        assertTrue(game.ai.testing)
        assertNull(game.ai.test)
        model.asked[1].complete("Hello")
        until { !game.ai.testing }
        assertEquals("Hello", game.ai.test?.getOrNull())
    }

    /** Leaves a game with one move in it on the device. */
    private suspend fun leaveSavedGame(platform: Platform) {
        val game = games.open(platform)
        game.startGame(GameMode())
        game.tap(square("e2", 0))
        game.tap(square("e4", 0))
        game.finishSaving()
    }

    @Test
    fun `a saved game is still on offer after an online game was opened first`() = onMain {
        MockWebServer().use { relay ->
            relay.start()
            val platform = FakePlatform(dir, relay.url("/").toString().trimEnd('/'))
            platform.values("online").edit {
                put("game", """{"code":"ABCDEFGHJK","token":"t","side":"WHITE","variant":"STANDARD","limit":2}""")
            }
            leaveSavedGame(platform)
            // Opened by the invitation link, before what's on the device is read.
            val next = games.open(platform)
            next.joinFriend("ABCDEFGHJK")
            assertNotNull(next.online)
            next.finishSaving()
            // If that was over at once, what was read from the device just before is still waiting for its turn here.
            yield()
            next.back()
            assertNull(next.session)
            assertEquals(1, assertNotNull(next.resumable).state.turnMoves.size)
            next.continueGame()
            assertNull(next.resumable)
        }
    }

    @Test
    fun `a saved game that's read late doesn't replace a newer one`() = onMain {
        val platform = FakePlatform(dir)
        leaveSavedGame(platform)
        val open = games.open(platform)
        open.startGame(GameMode())
        open.finishSaving()
        assertNull(open.resumable, "the game that's open")

        leaveSavedGame(platform)
        val left = games.open(platform)
        left.startGame(GameMode(timelineLimit = 1))
        left.back()
        left.finishSaving()
        assertEquals(1, assertNotNull(left.resumable).mode.timelineLimit)

        leaveSavedGame(platform)
        val over = games.open(platform)
        over.startGame(GameMode())
        over.resign()
        over.back()
        over.finishSaving()
        assertNull(over.resumable, "it was replaced by one that's over")
        assertFalse(File(dir, "game.txt").exists())
    }

    @Test
    fun `no folder for AI models until one is downloaded`() = onMain {
        games.open(FakePlatform(dir)).finishSaving()
        assertFalse(File(dir, "models").exists())
    }

    @Test
    fun `solved puzzles and the appearance are still there next time`() = onMain {
        val platform = FakePlatform(dir)
        val puzzle = Puzzles.all.first()
        val first = games.open(platform)
        first.chooseAppearance(Appearance.DARK)
        first.startPuzzle(puzzle)
        for ((from, to) in puzzle.solution) {
            first.tap(from)
            first.tap(to)
        }
        first.submit()
        until { puzzle.id in first.solvedPuzzles }

        val next = games.open(platform)
        assertEquals(setOf(puzzle.id), next.solvedPuzzles)
        assertEquals(Appearance.DARK, next.appearance)
    }

    /** The names under which the Android app has kept things since before this code was shared. */
    @Test
    fun `what an earlier version kept is found`() = onMain {
        val platform = FakePlatform(dir)
        platform.values("progress").edit {
            put("solved_puzzles", setOf("one", "two"))
            put("player_name", "Tester")
            put("tip_turns_left", 3)
            put("appearance", "LIGHT")
            put("ended_a_turn", true)
        }
        platform.values("online").edit {
            put("game", """{"code":"ABCDEFGHJK","token":"t","side":"WHITE","variant":"STANDARD","limit":2,"opponent":"Friend"}""")
        }
        platform.values("ai").edit {
            put("provider", "GEMINI")
            put("gemini_key", platform.seal("key"))
            put("gemini_model", "gemini-flash")
            put("server_url", "http://localhost:1234")
            put("server_model", "model")
            put("server_key", platform.seal("other"))
            put("device_model", "a.litertlm")
        }
        val found = games.open(platform)
        assertEquals(setOf("one", "two"), found.solvedPuzzles)
        assertEquals("Tester", found.playerName)
        assertEquals(3, found.tipTurnsLeft)
        assertEquals(Appearance.LIGHT, found.appearance)
        assertEquals(false, found.firstSteps)
        assertEquals("Friend", assertNotNull(found.resumableOnline).opponentName)
        with(found.ai.settings) {
            assertEquals(AiProvider.GEMINI, provider)
            assertEquals(listOf("key", "gemini-flash"), listOf(geminiKey, geminiModel))
            assertEquals(listOf("http://localhost:1234", "model", "other"), listOf(serverUrl, serverModel, serverKey))
            assertEquals("a.litertlm", deviceModel)
        }
        val before = platform.stored.getValue("ai").toMap()
        found.ai.save(found.ai.settings)
        assertEquals(before, platform.stored.getValue("ai").toMap())
        assertTrue(platform.stored.keys == setOf("progress", "online", "ai"))
    }
}
