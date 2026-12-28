package com.andreaserick.multiversechess.ui

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.PlatformInsets
import androidx.compose.ui.platform.PlatformWindowInsets
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.viewModelScope
import com.andreaserick.multiversechess.FakeDeviceModel
import com.andreaserick.multiversechess.FakePlatform
import com.andreaserick.multiversechess.GameViewModel
import com.andreaserick.multiversechess.Games
import com.andreaserick.multiversechess.InvitingRelay
import com.andreaserick.multiversechess.MadnessChess
import com.andreaserick.multiversechess.engine.Board
import com.andreaserick.multiversechess.engine.GameMode
import com.andreaserick.multiversechess.engine.GameSession
import com.andreaserick.multiversechess.engine.GameState
import com.andreaserick.multiversechess.engine.Mode
import com.andreaserick.multiversechess.engine.Outcome
import com.andreaserick.multiversechess.engine.PieceType
import com.andreaserick.multiversechess.engine.Pos
import com.andreaserick.multiversechess.engine.SavedGame
import com.andreaserick.multiversechess.engine.Side
import com.andreaserick.multiversechess.engine.Soul
import com.andreaserick.multiversechess.engine.Square
import com.andreaserick.multiversechess.engine.Timeline
import com.andreaserick.multiversechess.engine.Variant
import com.andreaserick.multiversechess.engine.WaitingSoul
import com.andreaserick.multiversechess.online.OnlineStatus
import com.andreaserick.multiversechess.online.Ticket
import java.io.File
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.jetbrains.skia.IRect
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface as SkiaSurface
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

/** Draws the game's screens as the PC shows them, with Windows' fonts. The pictures are in build/screens, to look at. */
@EnabledOnOs(OS.WINDOWS)
class ScreensTest {
    @TempDir
    lateinit var dir: File
    private val games = Games()

    /** The phones' pictures still being written: that takes longer than drawing them, and nothing waits for it. */
    private val pictures = mutableListOf<Deferred<Unit>>()

    /** Their names, for no picture to be written over another. */
    private val pictureNames = mutableSetOf<String>()

    @AfterTest
    fun close() {
        games.close()
        Palette.dark = false
        Palette.heat = 0f
        runBlocking { pictures.awaitAll() }
    }

    /** Draws [content] once each of [presses], the buttons and switches with these names, has been pressed. */
    private suspend fun draw(
        name: String, width: Int, height: Int, presses: List<String> = emptyList(),
        /** Looks at the texts on the screen then. */
        read: (List<String>) -> Unit = {},
        content: @Composable () -> Unit,
    ): Image {
        val scene = ImageComposeScene(width, height, Density(1f), content = content)
        try {
            var time = 0L
            // Three seconds of the screen's time, for what moves in to arrive.
            suspend fun settle() = repeat(61) {
                scene.render(time)
                time += 50_000_000
                delay(2)
            }
            settle()
            for (press in presses) {
                scene.press(press)
                settle()
            }
            read(scene.nodes().flatMap { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } })
            val image = scene.render(time)
            File("build/screens").apply { mkdirs() }.resolve("$name.png").writeBytes(assertNotNull(image.encodeToData()).bytes)
            return image
        } finally {
            scene.close()
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun below(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::below)
        return semanticsOwners.flatMap { below(it.rootSemanticsNode) }
    }

    private fun ImageComposeScene.press(name: String) {
        val button = nodes().firstOrNull { node ->
            SemanticsActions.OnClick in node.config && node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == name }
        }
        assertNotNull(assertNotNull(button, "no $name to press").config[SemanticsActions.OnClick].action)()
    }

    private fun onMain(action: suspend () -> Unit) = runBlocking { withContext(Dispatchers.Main) { action() } }

    /** Draws the game as [prepare] left it, in both sizes and appearances. */
    private fun drawGame(name: String, relayUrl: String = "", presses: List<String> = emptyList(), prepare: suspend (GameViewModel) -> Unit) = onMain {
        for ((size, width, height) in listOf(Triple("wide", 1280, 800), Triple("narrow", 480, 800))) {
            for (dark in listOf(false, true)) {
                val viewModel = games.open(FakePlatform(File(dir, "$size$dark").apply { mkdirs() }, relayUrl))
                prepare(viewModel)
                draw("$name-$size-${if (dark) "dark" else "light"}", width, height, presses) { MadnessChess(viewModel, systemDark = dark, onDark = {}) }
            }
        }
    }

    private suspend fun GameViewModel.play(vararg moves: String) {
        for (move in moves) {
            val t = session!!.state.present
            tap(Pos.of(0, t, move.take(2)))
            tap(Pos.of(0, t, move.drop(2)))
            submit()
            while (thinking) delay(5)
        }
    }

    @Test
    fun menu() = drawGame("menu", relayUrl = "https://relay.invalid") {}

    @Test
    fun `menu with every mode on`() = drawGame("menu-modes", presses = listOf("Singleplayer") + Mode.entries.map { it.label }) {}

    /** The notebook at every level, on a phone, a small one, and a phone with large text. */
    @Test
    fun `the menu at every level of madness`() = onMain {
        val viewModel = games.open(FakePlatform(dir, "https://relay.invalid"))
        for (level in 1..GameMode.MAX_MADNESS) for ((width, height) in listOf(412 to 915, 360 to 640, 1280 to 800)) for (dark in listOf(false, true)) {
            for (page in listOf("Singleplayer", "Multiplayer")) {
                if (page == "Multiplayer" && (dark || width != 412)) continue
                draw("level-$level-$page-$width-${if (dark) "dark" else "light"}", width, height, listOf(page) + Mode.entries.take(level - 1).map { it.label }) {
                    MadnessChess(viewModel, systemDark = dark, onDark = {})
                }
            }
        }
    }

    @Test
    fun `the menu explains the mode pressed last, whether it went on or off`() = onMain {
        val viewModel = games.open(FakePlatform(dir))
        suspend fun explained(name: String, vararg presses: Mode): List<String> {
            var shown = emptyList<String>()
            draw("explains-$name", 412, 915, listOf("Singleplayer") + presses.map { it.label }, read = { shown = it }) { MadnessChess(viewModel, systemDark = false, onDark = {}) }
            return Mode.entries.map { it.summary }.filter { it in shown }
        }
        assertEquals(emptyList(), explained("none"))
        assertEquals(listOf(Mode.QUANTUM.summary), explained("two", Mode.INFERNO, Mode.QUANTUM))
        assertEquals(listOf(Mode.INFERNO.summary), explained("off", Mode.INFERNO, Mode.QUANTUM, Mode.INFERNO))
    }

    @Test
    fun `a game's header names its level, and How to play its modes and variant`() = onMain {
        val viewModel = games.open(FakePlatform(dir))
        val variant = Variant.entries.first { it != Variant.STANDARD }
        viewModel.startGame(GameMode(variant = variant, modes = Mode.entries.toSet()))
        draw("header", 412, 915, read = { texts ->
            assertTrue(madnessName(GameMode.MAX_MADNESS) in texts, "$texts")
            assertTrue("Pass and play · ${variant.displayName}" in texts, "$texts")
            assertTrue(texts.none { text -> Mode.entries.any { " · ${it.label}" in text } }, "$texts")
        }) { MadnessChess(viewModel, systemDark = false, onDark = {}) }
        Phone("this-game", 412, 915, right = 0, bottom = 24, dark = false, modes = Mode.entries.toSet()).use { phone ->
            phone.settle()
            phone.press("How to play")
            for (mode in Mode.entries) phone.assertSeen(mode.summary)
        }
        draw("this-game", 412, 915) { MultiverseChessTheme { RulesDialog({}, game = GameMode(variant = variant, modes = Mode.entries.toSet())) } }
    }

    @Test
    fun puzzles() = drawGame("puzzles") { it.openPuzzles() }

    @Test
    fun `AI settings`() = drawGame("ai") {
        it.ai.save(it.ai.settings.copy(provider = com.andreaserick.multiversechess.ai.AiProvider.SERVER))
        it.openAiSettings()
    }

    @Test
    fun game() = drawGame("game") {
        it.startGame(GameMode())
        it.play("e2e4", "d7d5")
    }

    @Test
    fun inferno() = drawGame("inferno") {
        it.startGame(GameMode(modes = setOf(Mode.INFERNO)))
        it.play("e2e4", "d7d5", "e4d5")
        it.enterHell()
        assertTrue(it.inHell, "closed: ${it.hellClosed}")
    }

    @Test
    fun possession() = drawGame("possession") {
        it.startGame(GameMode(modes = Mode.entries.toSet()))
        it.play("e2e4", "d7d5", "e4d5")
    }

    /** Games saved around each fall: cracked squares, missing ones, and kings on the last of their ground. */
    @Test
    fun crumbling() = onMain {
        val modes = setOf(Mode.CRUMBLING)
        for ((name, start) in listOf("before" to 14, "first" to 17, "second" to 37)) {
            val board = Board.parse("....k...", ".pp..pr.", "..n..p..", "...pP...", "..BP.b..", "..N..N..", "RPP..PQ.", "....K..R")
            var game = GameSession(GameMode(modes = modes), GameState(mapOf(0 to Timeline(0, start, listOf(board))), Side.toMoveAt(start), modes = modes))
            val moves = if (start % 2 == 0) listOf("c3" to "b5", "c6" to "b4", "c4" to "b3", "g7" to "g6") else listOf("c6" to "b4", "c3" to "b5", "b4" to "d3", "c4" to "d3")
            for ((from, to) in moves) {
                val t = game.state.present
                game = game.tap(Pos.of(0, t, from)).tap(Pos.of(0, t, to)).submit()
            }
            assertTrue(game.state.present == start + 4, "${game.message}")
            drawSaved("crumbling-$name", game)
        }
    }

    /** White has a rook and a pawn about to turn, and a knight the rook defends. */
    @Test
    fun treachery() = onMain {
        val board = Board.parse("r...k..r", "ppp..ppp", "..n.....", "b..p.b..", "...P.B..", "..N...P.", "PPR..P.P", "....K..R")
        val modes = setOf(Mode.TREACHERY)
        val start = GameState(mapOf(0 to Timeline(0, 8, listOf(board.with(listOf(Square.parse("b2") to null))))), Side.WHITE, modes = modes)
        val game = GameSession(GameMode(modes = modes), start)
        drawSaved("treachery-before", game)
        val after = game.tap(Pos.of(0, 8, "h2")).tap(Pos.of(0, 8, "h4")).submit()
        assertTrue(after.state.present == 9, "${after.message}")
        assertEquals("White: (L0 T5) h2-h4, rook on c2 turns, pawn on d4 turns", after.log.single())
        drawSaved("treachery-after", after)
    }

    /** White's queen took a rook two turns ago, and Black's in the present is fading. */
    @Test
    fun paradox() = onMain {
        val board = Board.parse("r...k..r", "ppp..ppp", "..n.....", "...r....", "...Q....", "..N...P.", "PP...P.P", "....K..R")
        val modes = setOf(Mode.PARADOX)
        val start = GameState(mapOf(0 to Timeline(0, 8, listOf(board, board, board))), Side.WHITE, timelineLimit = 4, modes = modes)
        val game = GameSession(GameMode(modes = modes), start).tap(Pos.of(0, 10, "d4")).tap(Pos.of(0, 8, "d5")).submit()
        assertTrue(game.state.pieceAt(Pos.of(0, 11, "d5"))!!.fading, "${game.message}")
        drawSaved("paradox", game)
        // The board it fades on, by itself.
        drawSaved("paradox-fading", GameSession(game.mode, GameState(mapOf(0 to game.state.timelines.getValue(0)), Side.BLACK, modes = modes)))
    }

    /** White's king is in danger, from a bishop on a5 that White can't see. */
    @Test
    fun amnesia() = onMain {
        val board = Board.parse("r...k..r", "ppp..ppp", "..n.....", "b...p...", "...P....", "........", "PP...PPP", "RNBQK..R")
        val modes = setOf(Mode.AMNESIA)
        val mode = GameMode(modes = modes, computerSide = Side.BLACK)
        val game = GameSession(mode, GameState(mapOf(0 to Timeline(0, 8, listOf(board, board, board))), Side.WHITE, modes = modes))
        drawSaved("amnesia", game)
        // Two players with one device: the board is covered until the next one is ready.
        val shared = GameSession(GameMode(modes = modes)).tap(Pos.of(0, 0, "e2")).tap(Pos.of(0, 0, "e4")).submit()
        val folder = File(dir, "handover").apply { mkdirs() }
        folder.resolve("game.txt").writeText(SavedGame.encode(shared))
        val viewModel = games.open(FakePlatform(folder))
        withTimeout(10_000) { while (viewModel.resumable == null) delay(5) }
        viewModel.continueGame()
        draw("amnesia-handover", 480, 800, read = { texts ->
            assertTrue("Pass the device to Black" in texts && "End turn" !in texts, "$texts")
        }) { MadnessChess(viewModel, systemDark = false, onDark = {}) }
        draw("amnesia-handed", 480, 800, listOf("I'm Black"), read = { texts ->
            assertTrue("Black to move" in texts && texts.none { it.startsWith("Pass the") }, "$texts")
        }) { MadnessChess(viewModel, systemDark = true, onDark = {}) }
    }

    /** Draws [game] as it's continued from the menu, on a phone and a PC, in light and dark. */
    private suspend fun drawSaved(name: String, game: GameSession) {
        for (dark in listOf(false, true)) for ((size, width, height) in listOf(Triple("wide", 1280, 800), Triple("narrow", 480, 800))) {
            val folder = File(dir, "$name$dark$size").apply { mkdirs() }
            folder.resolve("game.txt").writeText(SavedGame.encode(game))
            val viewModel = games.open(FakePlatform(folder))
            withTimeout(10_000) { while (viewModel.resumable == null) delay(5) }
            viewModel.continueGame()
            draw("$name-$size-${if (dark) "dark" else "light"}", width, height) { MadnessChess(viewModel, systemDark = dark, onDark = {}) }
        }
    }

    @Test
    fun lobby() = onMain {
        val ticket = Ticket("ABCDEFGHJK", "token", Side.WHITE, Variant.STANDARD, timelineLimit = 4)
        draw("lobby", 1280, 800) {
            MultiverseChessTheme { Surface { LobbyScreen(OnlineStatus(ticket, "https://relay.invalid/join/ABCDEFGHJK"), onBack = {}) } }
        }
    }

    /** A game with Maria is saved, or nobody has joined it yet, and the player gives their name as Bo. */
    private fun bo(relay: InvitingRelay, folder: String, savedGame: Boolean = true, friend: String? = "Maria"): GameViewModel {
        val platform = FakePlatform(File(dir, folder).apply { mkdirs() }, relay.url)
        platform.values("progress").edit { put("player_name", "Bo") }
        val saved = Ticket("23456789AB", "t", Side.WHITE, Variant.STANDARD, timelineLimit = 4, opponentName = friend)
        if (savedGame) platform.values("online").edit { put("game", saved.encode()) }
        return games.open(platform)
    }

    /** Presses [presses] on the screens of [viewModel], in both sizes and appearances. */
    private suspend fun drawAll(name: String, viewModel: GameViewModel, vararg presses: String) {
        for ((size, width, height) in listOf(Triple("wide", 1280, 800), Triple("narrow", 480, 800))) {
            for (dark in listOf(false, true)) {
                draw("$name-$size-${if (dark) "dark" else "light"}", width, height, presses.toList()) { MadnessChess(viewModel, systemDark = dark, onDark = {}) }
            }
        }
    }

    private suspend fun until(condition: () -> Boolean) = withTimeout(10_000) { while (!condition()) delay(10) }

    /** Only one online game is kept, and the one before it was forgotten without a word. */
    @Test
    fun `joining a game with another one saved asks first`() = onMain {
        InvitingRelay().use { relay ->
            val viewModel = bo(relay, "join")
            viewModel.joinFriend("ABCDEFGHJK")
            until { viewModel.invitation != null }
            drawAll("join-forget", viewModel, "Join the game")
            drawAll("join-keep", viewModel, "Join the game", "Keep it")
            assertEquals(emptyList(), relay.posts)
            assertEquals("ABCDEFGHJK", viewModel.invitation?.code)
            assertEquals("23456789AB", viewModel.resumableOnline?.code)

            draw("join-forgotten", 480, 800, listOf("Join the game", "Forget it")) { MadnessChess(viewModel, systemDark = false, onDark = {}) }
            until { viewModel.online?.connected == true }
            assertEquals("ABCDEFGHJK", viewModel.resumableOnline?.code)
        }
    }

    @Test
    fun `inviting a friend with another game saved asks first`() = onMain {
        InvitingRelay().use { relay ->
            val viewModel = bo(relay, "invite", friend = null)
            drawAll("invite-forget", viewModel, "Multiplayer", "Invite a friend", "I play White")
            drawAll("invite-keep", viewModel, "Multiplayer", "Invite a friend", "I play White", "Keep it")
            assertEquals(emptyList(), relay.posts)
            assertEquals("23456789AB", viewModel.resumableOnline?.code)

            draw("invite-forgotten", 480, 800, listOf("Multiplayer", "Invite a friend", "I play White", "Forget it")) { MadnessChess(viewModel, systemDark = false, onDark = {}) }
            until { viewModel.online?.connected == true }
            assertEquals("KJHGFEDCBA", viewModel.resumableOnline?.code)
        }
    }

    /** An older app knows nothing of Possession, and can't play it properly. */
    @Test
    fun `inviting a friend to a game with Possession says what app they need`() = onMain {
        val viewModel = games.open(FakePlatform(dir, "https://relay.invalid"))
        val possession = listOf("Possession")
        val first = listOf("Inferno", "Quantum")
        val every = Mode.entries.map { it.label }
        for ((view, dark, modes) in listOf(
            Triple(320 to 568, false, possession), Triple(320 to 568, true, every),
            Triple(1280 to 800, false, every), Triple(1280 to 800, true, possession),
            Triple(480 to 800, false, first),
        )) {
            val (width, height) = view
            draw(
                "invite-${modes.joinToString("-").lowercase()}-$width-$height", width, height, listOf("Multiplayer") + modes + "Invite a friend",
                read = { texts ->
                    val needs = when (modes) {
                        possession -> "For Possession, your friend needs the latest version"
                        every -> "For Possession, Looking Glass, the Crumbling, Treachery, Paradox and Amnesia, your friend needs the latest version"
                        else -> null
                    }
                    assertEquals(needs != null, texts.any { "needs the latest version" in it }, "$modes: $texts")
                    if (needs != null) assertTrue(texts.any { needs in it }, "$modes: $texts")
                },
            ) { MadnessChess(viewModel, systemDark = dark, onDark = {}) }
        }
    }

    @Test
    fun `with no other game saved, joining and inviting go straight on`() = onMain {
        InvitingRelay().use { relay ->
            val joining = bo(relay, "join-first", savedGame = false)
            joining.joinFriend("ABCDEFGHJK")
            until { joining.invitation != null }
            draw("join-first", 480, 800, listOf("Join the game")) { MadnessChess(joining, systemDark = false, onDark = {}) }
            until { joining.online?.connected == true }

            val inviting = bo(relay, "invite-first", savedGame = false)
            draw("invite-first", 480, 800, listOf("Multiplayer", "Invite a friend", "I play White")) { MadnessChess(inviting, systemDark = false, onDark = {}) }
            until { inviting.online?.connected == true }
        }
    }

    /** Phones held sideways, with the status bar on top and the navigation bar below or, with buttons, at the side. */
    @Test
    fun `a phone held sideways keeps the board and the slice buttons in view`() = onMain {
        for ((width, height) in SIDEWAYS_PHONES) {
            for ((bars, left, right, bottom) in BARS) {
                for (dark in listOf(false, true)) {
                    Phone("sideways-$width-$height-$bars-${if (dark) "dark" else "light"}", width, height, right, bottom, dark, left = left).use { phone ->
                        phone.settle()
                        phone.assertPlayable("tips")
                        phone.drag()
                        phone.assertInReach("dragged")
                        phone.press("Hide tips")
                        phone.press("Present")
                        phone.assertPlayable("no-tips")
                    }
                }
            }
        }
    }

    /**
     * A trial on a phone held sideways: its boards and every button on the screen, none under another.
     * Of the puzzles a trial can be, one with a single board to play, and the one with the tallest spread.
     */
    @Test
    fun `a trial on a phone held sideways keeps its board and buttons in view`() = onMain {
        for ((width, height) in listOf(640 to 360, 780 to 360, 830 to 393, 915 to 412)) {
            for ((bars, left, right, bottom) in BARS) {
                for (dark in listOf(false, true)) {
                    for (boards in listOf("one", "many")) {
                        Phone("trial-$boards-$width-$height-$bars-${if (dark) "dark" else "light"}", width, height, right, bottom, dark, inferno = true, camera = CameraState(), left = left).use { phone ->
                            phone.descend(boards == "many")
                            phone.settle()
                            phone.assertTrialPlayable()
                        }
                    }
                }
            }
        }
    }

    /** With the system's text enlarged, the turn's buttons take another row rather than be cut. */
    @Test
    fun `large text leaves the turn's buttons whole`() = onMain {
        for ((width, height) in listOf(640 to 360, 780 to 360, 915 to 412)) {
            for (fontScale in listOf(1f, 1.3f, 1.5f, 2f)) {
                for (inferno in listOf(false, true)) {
                    val name = "text-${if (inferno) "trial" else "game"}-$width-$height-$fontScale"
                    val camera = if (inferno) CameraState() else null
                    Phone(name, width, height, right = 0, bottom = 24, dark = false, inferno = inferno, camera = camera, fontScale = fontScale).use { phone ->
                        if (inferno) phone.descend(manyBoards = false)
                        phone.settle()
                        phone.assertButtonsWhole()
                    }
                }
            }
        }
    }

    /** Many pieces waiting in the Inferno scroll; the buttons beside them keep their size. */
    @Test
    fun `the souls never crowd out the trial's buttons`() = onMain {
        for ((width, height) in listOf(640 to 360, 780 to 360, 915 to 412, 700 to 600)) {
            for ((bars, left, right, bottom) in BARS) {
                for (souls in listOf(1, 7, 16)) {
                    val name = "souls-$souls-$width-$height-$bars"
                    Phone(name, width, height, right, bottom, dark = false, inferno = true, camera = CameraState(), left = left, souls = souls).use { phone ->
                        phone.descend(manyBoards = false)
                        phone.settle()
                        phone.assertSoulsFit()
                    }
                }
            }
        }
    }

    /**
     * With large text there's room to read at least two lines of the card at a time, and every
     * control in it can be scrolled to.
     */
    @Test
    fun `large text leaves the card's news readable`() = onMain {
        for ((width, height) in listOf(640 to 360, 667 to 375, 780 to 360, 915 to 412)) {
            for ((bars, left, right, bottom) in BARS) {
                for (fontScale in listOf(1f, 1.3f, 1.5f, 2f)) {
                    for (inferno in listOf(false, true)) {
                        val name = "read-${if (inferno) "trial" else "game"}-$width-$height-$bars-$fontScale"
                        val camera = if (inferno) CameraState() else null
                        Phone(name, width, height, right, bottom, dark = fontScale == 1.5f, inferno = inferno, camera = camera, left = left, fontScale = fontScale).use { phone ->
                            // A piece to go after and one to split, so the card has all its controls.
                            if (inferno) phone.descend(manyBoards = false) else phone.takePawn()
                            phone.settle()
                            phone.assertCardReadable(fontScale)
                        }
                    }
                }
            }
        }
    }

    /**
     * A window wider than high but no wider than a phone, as in half of a split screen: the clock
     * can be read and every soul, button and line of the card reached, whatever the text size.
     */
    @Test
    fun `a trial in half a split screen keeps its clock and souls in reach`() = onMain {
        for ((width, height) in SPLIT_SCREENS) {
            for (fontScale in listOf(1f, 1.3f, 1.5f, 2f)) {
                for (souls in listOf(1, 7, 16)) {
                    val name = "split-trial-$souls-$width-$height-$fontScale"
                    Phone(name, width, height, right = 0, bottom = 24, dark = fontScale == 1.3f || fontScale == 2f, inferno = true, camera = CameraState(), fontScale = fontScale, souls = souls).use { phone ->
                        phone.descend(manyBoards = false)
                        phone.settle()
                        phone.assertClockAndSoulsInReach()
                    }
                }
            }
        }
    }

    /** While a friend plays, the clock says whose turn it is, and a long name makes it wide. */
    @Test
    fun `a friend's long name leaves the souls in reach`() = onMain {
        for ((width, height) in SPLIT_SCREENS + listOf(640 to 360)) {
            for ((bars, left, right, bottom) in if (width < 640) BARS.take(1) else BARS) {
                for (fontScale in listOf(1f, 1.3f, 1.5f, 2f)) {
                    for (souls in listOf(1, 7)) {
                        val name = "friend-trial-$souls-$width-$height-$bars-$fontScale"
                        Phone(name, width, height, right, bottom, dark = false, inferno = true, camera = CameraState(), left = left, fontScale = fontScale, souls = souls, friend = LONG_NAME).use { phone ->
                            phone.descend(manyBoards = false)
                            phone.settle()
                            phone.assertClockAndSoulsInReach(cardBeside = width == 640)
                        }
                    }
                }
            }
        }
    }

    /** News that comes and goes above the turn's buttons leaves them where they are, unless the player is reading. */
    @Test
    fun `the docked card's buttons stay in view as its news changes`() = onMain {
        for (dark in listOf(false, true)) {
            val name = "grows-${if (dark) "dark" else "light"}"
            Phone(name, 640, 360, right = 0, bottom = 24, dark = dark, fontScale = 2f).use { phone ->
                phone.settle()
                phone.assertShown("End turn", "at first")
                for ((step, tips) in listOf(false, true, false, true).withIndex()) {
                    phone.showTips(tips)
                    phone.shot("$name-${step + 1}-tips-$tips")
                    phone.assertShown("End turn", "tips $tips")
                }
                phone.scrollCard(-10_000f)
                phone.scrollCard(30f)
                val reading = phone.cardScroll()
                for (tips in listOf(false, true)) {
                    phone.showTips(tips)
                    assertEquals(reading, phone.cardScroll(), "$name tips $tips: the card moved while being read")
                }
                phone.shot("$name-reading")
                // Back at the buttons, it stays with them again.
                phone.scrollCard(10_000f)
                for (tips in listOf(false, true)) {
                    phone.showTips(tips)
                    phone.assertShown("End turn", "back, tips $tips")
                }
            }
        }
    }

    /**
     * An error or a notice is seen as it appears, both where all of the card scrolls (the largest
     * text) and where only its news does, but not at the cost of what the player is reading.
     */
    @Test
    fun `a new error or notice comes into view`() = onMain {
        for (fontScale in listOf(1.5f, 2f)) {
            Phone("message-$fontScale", 640, 360, right = 0, bottom = 24, dark = fontScale == 2f, inferno = true, camera = CameraState(), fontScale = fontScale).use { phone ->
                phone.descend(manyBoards = false)
                phone.answerTrial()
                phone.settle()
                phone.assertShown("End turn", "at first")

                phone.tell(notice = NOTICE)
                phone.shot("message-$fontScale-notice")
                phone.assertReadable(NOTICE)
                phone.tell()
                phone.assertShown("End turn", "without the notice")

                phone.tell(error = ERROR)
                phone.shot("message-$fontScale-error")
                phone.assertReadable(ERROR)
                phone.tell()
                phone.assertShown("End turn", "without the error")

                // Seen and left for the buttons, a message doesn't call the player back.
                phone.tell(notice = NOTICE)
                phone.scrollCard(if (phone.cardIsWhole()) 10_000f else -10_000f)
                val left = phone.cardScroll()
                phone.tell(notice = NOTICE, error = ERROR)
                phone.assertReadable(ERROR)
                phone.tell(notice = NOTICE)
                if (!phone.cardIsWhole()) assertEquals(left, phone.cardScroll(), "$fontScale: the notice called back")
                phone.assertShown("End turn", "with a notice seen")
                phone.tell()

                // While the player reads, further down or up, neither moves the card.
                phone.tell(error = ERROR)
                phone.scrollCard(if (phone.cardIsWhole()) -10_000f else 10_000f)
                phone.scrollCard(if (phone.cardIsWhole()) 30f else -30f)
                val reading = phone.cardScroll()
                phone.tell(notice = NOTICE, error = ERROR)
                assertEquals(reading, phone.cardScroll(), "$fontScale: a notice moved the card being read")

                // Ending the turn, they're done reading, and see what's wrong with it.
                phone.tell()
                phone.scrollCard(-10_000f)
                phone.scrollCard(30f)
                phone.press("End turn")
                phone.tell(error = ERROR)
                phone.assertReadable(ERROR)
            }
        }
    }

    /** Whoever asks is done reading, whether with a button, the keyboard or the menu, and even if the answer is the one from before. */
    @Test
    fun `every way to ask the game something brings its answer into view, again if it's the same`() = onMain {
        for (fontScale in listOf(1.5f, 2f)) {
            Phone("answer-$fontScale", 640, 360, right = 0, bottom = 24, dark = fontScale == 2f, fontScale = fontScale).use { phone ->
                phone.playIntoCheck()
                phone.settle()
                for (time in 1..2) {
                    phone.scrollAway()
                    phone.pressEnter()
                    phone.assertReadable(IN_CHECK)
                }
                for (time in 1..2) {
                    phone.scrollAway()
                    phone.press("More")
                    phone.press("Stuck? Check for a legal turn")
                    phone.answered()
                    phone.shot("answer-$fontScale-stuck-$time")
                    phone.assertReadable("There is a legal turn")
                }
                phone.scrollAway()
                phone.press("End turn")
                phone.answered()
                phone.assertReadable(IN_CHECK)
                // Reading on, nothing calls them back.
                phone.scrollAway()
                val reading = phone.cardScroll()
                phone.showTips(false)
                assertEquals(reading, phone.cardScroll(), "$fontScale: the card moved while being read")
            }
        }
    }

    @Test
    fun `a trial's answer comes into view again if it's the same`() = onMain {
        for (fontScale in listOf(1.5f, 2f)) {
            Phone("again-$fontScale", 640, 360, right = 0, bottom = 24, dark = false, inferno = true, camera = CameraState(), fontScale = fontScale).use { phone ->
                phone.descend(manyBoards = false)
                phone.answerTrial()
                phone.tell(error = ERROR)
                phone.assertReadable(ERROR)
                // Judged at once, and after a while.
                for (judged in listOf(false, true)) {
                    phone.scrollAway()
                    phone.press("End turn")
                    if (judged) phone.judge()
                    phone.assertReadable(ERROR)
                }
                // Judged without the player having asked, it's no news.
                phone.scrollAway()
                val reading = phone.cardScroll()
                phone.judge()
                assertEquals(reading, phone.cardScroll(), "$fontScale: the card moved while being read")
            }
        }
    }

    @Test
    fun `an AI that says the same again is seen to`() = onMain {
        val model = FakeDeviceModel()
        Phone("remark", 640, 360, right = 0, bottom = 24, dark = false, fontScale = 1.5f, model = model).use { phone ->
            phone.settle()
            for ((turn, move) in listOf("e2e4", "a2a3").withIndex()) {
                phone.playAgainstModel(move)
                until { model.asked.size == turn + 1 }
                phone.settle()
                assertEquals(0f, phone.cardScroll(), "turn $turn: what it said before is no news")
                model.asked[turn].complete("1\nWell played!")
                phone.answered()
                phone.assertReadable("fake: “Well played!”")
                // Seen, and left for the news above it.
                phone.scrollCard(-10_000f)
            }
        }
    }

    /** After a passed trial, the way on reads in full however large the text. */
    @Test
    fun `large text leaves a passed trial's buttons whole`() = onMain {
        for ((width, height) in listOf(640 to 360, 780 to 360, 915 to 412)) {
            for (fontScale in listOf(1f, 1.3f, 1.5f, 2f)) {
                for (souls in listOf(0, 1)) {
                    val name = "passed-$souls-$width-$height-$fontScale"
                    Phone(name, width, height, right = 0, bottom = 24, dark = fontScale == 1.5f, inferno = true, camera = CameraState(), fontScale = fontScale, souls = souls).use { phone ->
                        phone.descend(manyBoards = false)
                        phone.passTrial()
                        phone.settle()
                        phone.assertWholeAndShown(if (souls > 0) listOf("To the board", "Next trial") else listOf("Back to the board"))
                    }
                }
            }
        }
    }

    /**
     * Turning a phone end for end moves only the cutout, so the board is framed again; otherwise a
     * view panned away stays where the player put it.
     */
    @Test
    fun `turning the phone end for end brings the board out from under the cutout`() = onMain {
        for (inferno in listOf(false, true)) {
            val name = "flipped-${if (inferno) "trial" else "game"}"
            Phone(name, 640, 360, right = 48, bottom = 24, dark = false, inferno = inferno, camera = CameraState()).use { phone ->
                if (inferno) phone.descend(manyBoards = false)
                phone.settle()
                for ((step, insets) in listOf(48 to 0, 0 to 48, 48 to 0).withIndex()) {
                    val (left, right) = insets
                    phone.turnOver(left, right)
                    phone.shot("$name-${step + 1}-$left-$right")
                    assertTrue(phone.shownBoard().left >= left, "$name: the board at ${phone.shownBoard()}, the cutout $left wide")
                }
                phone.drag()
                val panned = phone.shownBoard()
                phone.settle()
                assertEquals(panned, phone.shownBoard(), "$name: the view moved on its own")
            }
        }
    }

    /** A phone turned sideways and back, and squeezed into a short half of a split screen. */
    @Test
    fun `the board comes back after the screen is turned or split`() = onMain {
        Phone("turned", 400, 800, right = 0, bottom = 24, dark = false).use { phone ->
            phone.settle()
            for (tips in listOf("tips", "no-tips")) {
                if (tips == "no-tips") phone.press("Hide tips")
                for ((step, view) in listOf(780 to 360, 400 to 800, 400 to 270, 400 to 800, 780 to 360).withIndex()) {
                    val (width, height) = view
                    phone.resize(width, height)
                    phone.drag()
                    phone.press("Present")
                    phone.shot("turned-$tips-${step + 1}-$width-$height")
                    // In half a split screen the card covers the board, so there's little to see: the
                    // next test looks at the camera there instead.
                    if (height > 300) assertTrue(phone.boardPixels() > 4_000, "$tips $width x $height: ${phone.boardPixels()}")
                }
            }
        }
    }

    @Test
    fun `half a split screen leaves the camera a place to be`() = onMain {
        val camera = CameraState()
        Phone("split", 400, 800, right = 0, bottom = 24, dark = false, camera = camera).use { phone ->
            phone.settle()
            for ((width, height) in listOf(400 to 270, 400 to 800)) {
                phone.resize(width, height)
                phone.drag()
                assertTrue(camera.scale > 0f && camera.scale.isFinite(), "$width x $height: scale ${camera.scale}")
                assertTrue(camera.offset.x.isFinite() && camera.offset.y.isFinite(), "$width x $height: ${camera.offset}")
            }
        }
    }

    /** The game with every mode on, on a phone: a screen with system bars, which ImageComposeScene can't have. */
    @OptIn(InternalComposeUiApi::class)
    private inner class Phone(
        private val name: String,
        width: Int,
        height: Int,
        right: Int,
        private val bottom: Int,
        dark: Boolean,
        /** Draws the Inferno's screen alone, with a trial, rather than the app. */
        private val inferno: Boolean = false,
        /** Draws the game's screen alone, or the Inferno's, with this camera to look into. */
        private val camera: CameraState? = null,
        left: Int = 0,
        /** The system's text size. */
        fontScale: Float = 1f,
        /** How many pieces wait in the Inferno, if not the game's own. */
        private val souls: Int? = null,
        /** The language model to play against, rather than pass and play with [modes]. */
        model: FakeDeviceModel? = null,
        /** Every one but Amnesia, which hides the squares that [board] looks for and adds nothing to the card. */
        modes: Set<Mode> = Mode.entries.toSet() - Mode.AMNESIA,
        /** The friend whose turn it is on the board, in the Inferno's screen. */
        private val friend: String? = null,
    ) : AutoCloseable {
        private val owners = mutableListOf<SemanticsOwner>()
        private var left by mutableStateOf(left)
        private var right by mutableStateOf(right)
        private var trial by mutableStateOf<GameSession?>(null)
        private var notice by mutableStateOf<String?>(null)
        private var checking by mutableStateOf(false)
        private val viewModel = games.open(FakePlatform(File(dir, name).apply { mkdirs() }, deviceModels = model).also { model?.chosenOn(it) }).apply {
            startGame(if (model != null) GameMode(computerSide = Side.BLACK, aiOpponent = true) else GameMode(modes = modes))
        }.also { Palette.dark = dark }
        private var time = 0L
        private var size = IntSize(width, height)
        private val surface = SkiaSurface.makeRasterN32Premul(1000, 900)
        /** For the frames nobody looks at, which are laid out and drawn all the same, but filling in no pixels. */
        private val unseen = SkiaSurface.makeRasterN32Premul(1, 1)
        private val scene = CanvasLayersComposeScene(
            density = Density(1f, fontScale),
            size = size,
            coroutineContext = Dispatchers.Main,
            platformContext = object : PlatformContext by PlatformContext.Empty() {
                override val semanticsOwnerListener = object : PlatformContext.SemanticsOwnerListener {
                    override fun onSemanticsOwnerAppended(semanticsOwner: SemanticsOwner) { owners += semanticsOwner }
                    override fun onSemanticsOwnerRemoved(semanticsOwner: SemanticsOwner) { owners -= semanticsOwner }
                    override fun onSemanticsChange(semanticsOwner: SemanticsOwner) {}
                    override fun onLayoutChange(semanticsOwner: SemanticsOwner, semanticsNodeId: Int) {}
                }
                override val windowInsets = object : PlatformWindowInsets {
                    override val systemBars get() = insets()
                    override val statusBars get() = PlatformInsets(top = STATUS_BAR)
                    override val navigationBars get() = PlatformInsets(left = left, right = right, bottom = bottom)
                }
            },
        )

        private fun insets() = PlatformInsets(left = left, top = STATUS_BAR, right = right, bottom = bottom)

        init {
            scene.setContent {
                when {
                    inferno -> MultiverseChessTheme { Trial(assertNotNull(camera)) }
                    camera != null -> MultiverseChessTheme {
                        GameScreen(
                            viewModel.session!!, thinking = false, online = null, aiName = null, aiRemark = null, nextPuzzle = null,
                            onTap = {}, onSubmit = {}, onUndo = {}, onResign = {}, onShowSolution = {}, onRestartPuzzle = {},
                            onClaimNoLegalTurn = {}, onStartPuzzle = {}, onExit = {}, camera = camera,
                        )
                    }
                    else -> MadnessChess(viewModel, systemDark = dark, onDark = {})
                }
            }
        }

        @Composable
        private fun Trial(camera: CameraState) {
            val side = viewModel.session!!.playerSide
            InfernoScreen(
                side = side, opponent = friend ?: side.opponent.displayName, souls = souls?.let { n -> List(n) { WaitingSoul(it, Soul(PieceType.PAWN, side), solved = 0) } } ?: viewModel.hellSouls(),
                chosen = viewModel.trialSoul,
                trial = trial, checking = checking, seconds = 90, clockRunning = friend == null,
                notice = notice, ended = null, onChoose = {}, onTap = {}, onSubmit = {}, onUndo = {}, onRestart = {},
                onSkip = {}, onNext = {}, onLeave = {}, active = true, camera = camera,
            )
        }

        override fun close() {
            scene.close()
            // It would go on making puzzles for the Inferno, in the way of the next phone.
            viewModel.viewModelScope.cancel()
        }

        /** The phone turned by half a circle: the same size, with the cutout at the other side. */
        suspend fun turnOver(left: Int, right: Int) {
            this.left = left
            this.right = right
            Snapshot.sendApplyNotifications()
            settle()
        }

        /** Plays up to Black having a pawn to go after. */
        suspend fun takePawn() = viewModel.play("e2e4", "d7d5", "e4d5")

        /** Plays up to a check that White's next move does nothing about, for End turn to be refused. */
        suspend fun playIntoCheck() {
            viewModel.play("f2f3", "e7e5", "a2a3", "d8h4")
            tapMove("b2b3")
        }

        private fun tapMove(move: String) {
            val t = viewModel.session!!.state.present
            viewModel.tap(Pos.of(0, t, move.take(2)))
            viewModel.tap(Pos.of(0, t, move.drop(2)))
        }

        /** Makes [move] and ends the turn, for the model to answer. */
        suspend fun playAgainstModel(move: String) {
            tapMove(move)
            settle()
            press("End turn")
        }

        /** The trial's answer is judged for a while. */
        suspend fun judge() {
            for (now in listOf(true, false)) {
                checking = now
                Snapshot.sendApplyNotifications()
                settle()
            }
        }

        @OptIn(ExperimentalComposeUiApi::class)
        suspend fun pressEnter() {
            scene.sendKeyEvent(KeyEvent(Key.Enter, KeyEventType.KeyDown))
            answered()
        }

        /** Waits for a check that's running, whose answer shows once the screen has settled. */
        suspend fun answered() {
            until { !viewModel.thinking }
            settle()
        }

        /** Makes the moves of the trial's answer, for End turn to be next. */
        fun answerTrial() {
            var session = assertNotNull(trial)
            for ((from, to) in assertNotNull(session.mode.puzzle).solution) session = session.tap(from).tap(to)
            trial = session
        }

        /** Plays the trial's answer. */
        fun passTrial() {
            answerTrial()
            trial = trial?.submit()
            assertTrue(trial?.outcome is Outcome.Checkmate, "$name: the trial isn't passed")
        }

        fun shownBoard() = if (inferno) trialBoards() else board()

        /** Each of [labels] reads in full and shows whole. */
        fun assertWholeAndShown(labels: List<String>) {
            shot(name)
            for (label in labels) {
                assertWhole(label)
                val node = button(label)
                val shown = node.boundsInRoot
                assertTrue(shown.width == node.size.width.toFloat() && shown.height == node.size.height.toFloat() && shown.height >= 40f, "$name: $label shows as $shown of ${node.size}")
                assertTrue(shown.bottom <= size.height - bottom && shown.right <= size.width - right, "$name: $label at $shown")
            }
        }

        /** The card scrolls through at least two lines at a time, and to every control in it. */
        suspend fun assertCardReadable(fontScale: Float) {
            shot(name)
            val card = assertNotNull(nodes().lastOrNull { SemanticsProperties.VerticalScrollAxisRange in it.config }, "$name: nothing scrolls")
            val view = card.boundsInRoot
            // The news is set in lines of 20.
            assertTrue(view.height >= 40 * fontScale, "$name: ${view.height} to read in")
            val tools = button(if (inferno) "Hint" else "How to play").boundsInRoot
            assertTrue(view.top >= tools.bottom, "$name: the card from ${view.top}, over the buttons above it")
            val above = if (inferno) "Abandon all hope" else "Pass and play"
            val subtitle = assertNotNull(nodes().firstOrNull { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.startsWith(above) } }, "$name: no subtitle")
            assertTrue(view.top >= subtitle.boundsInRoot.bottom, "$name: the card from ${view.top}, over the subtitle to ${subtitle.boundsInRoot.bottom}")
            for (label in if (inferno) listOf("New trial", "Undo", "End turn") else listOf("Descend", "Split", "Undo", "Present", "End turn")) {
                assertNotNull(card.config[SemanticsActions.ScrollBy].action)(0f, button(label).positionInRoot.y - card.boundsInRoot.top)
                settle()
                val node = button(label)
                val shown = node.boundsInRoot
                assertTrue(shown.width == node.size.width.toFloat() && shown.height == node.size.height.toFloat(), "$name: $label can't be scrolled to, showing as $shown of ${node.size}")
                if (label != "Descend" && label != "Split") assertWhole(label)
            }
        }

        private fun frame() {
            surface.canvas.clear(0)
            scene.render(surface.canvas.asComposeCanvas(), time)
        }

        /** The Inferno's card gets these two, or loses them. */
        suspend fun tell(notice: String? = null, error: String? = null) {
            this.notice = notice
            trial = assertNotNull(trial).copy(message = error)
            Snapshot.sendApplyNotifications()
            settle()
        }

        suspend fun showTips(shown: Boolean) {
            if (shown) viewModel.showTipsAgain() else viewModel.hideTips()
            Snapshot.sendApplyNotifications()
            settle()
        }

        /** What scrolls of the card: all of it, or only the news over the buttons. */
        private fun card() = assertNotNull(nodes().lastOrNull { SemanticsProperties.VerticalScrollAxisRange in it.config }, "$name: nothing scrolls")

        fun cardIsWhole() = card().boundsInRoot.let { button("End turn").positionInRoot.y < it.bottom || button("End turn").boundsInRoot.isEmpty }

        fun cardScroll(): Float = card().config[SemanticsProperties.VerticalScrollAxisRange].value()

        suspend fun scrollCard(by: Float) {
            assertNotNull(card().config[SemanticsActions.ScrollBy].action)(0f, by)
            settle()
        }

        /** To the middle of the card's news, as someone reading it. */
        suspend fun scrollAway() {
            scrollCard(-10_000f)
            scrollCard(30f)
        }

        /** The button [label] is all in view. */
        fun assertShown(label: String, stage: String) {
            val node = button(label)
            val shown = node.boundsInRoot
            assertTrue(shown.height == node.size.height.toFloat() && shown.width == node.size.width.toFloat(), "$name $stage: $label shows as $shown of ${node.size}")
        }

        /** The message [text] is in view, or as much of its beginning as the card has room for. */
        fun assertReadable(text: String) {
            val node = assertNotNull(textStarting(text), "$name: no $text")
            val view = card().boundsInRoot
            val shown = node.boundsInRoot
            assertTrue(shown.height >= minOf(node.size.height.toFloat(), view.height - 14) - 1f, "$name: \"$text\" shows as $shown of ${node.size}, in $view")
            assertTrue(node.positionInRoot.y >= view.top - 1f, "$name: \"$text\" begins at ${node.positionInRoot}, over $view")
        }

        /** All of [text] is in view. */
        fun assertSeen(text: String) {
            val node = assertNotNull(textStarting(text), "$name: no $text")
            assertEquals(node.size.height.toFloat(), node.boundsInRoot.height, "$name: \"$text\" is cut off")
        }

        private fun textStarting(text: String) = nodes().firstOrNull { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.startsWith(text) } }

        /** The clock reads in full, clear of the card, which is under it or may be [cardBeside] it, and every soul and all of the card can be scrolled to. */
        suspend fun assertClockAndSoulsInReach(cardBeside: Boolean = false) {
            shot(name)
            val screen = Rect(left.toFloat(), STATUS_BAR.toFloat(), size.width - right.toFloat(), size.height - bottom.toFloat())
            // Where only the news scrolls, the card starts 14 above it.
            val cardTop = card().boundsInRoot.top - if (cardIsWhole()) 0f else 14f
            val cardLeft = card().boundsInRoot.left - if (cardIsWhole()) 0f else 18f
            fun clearOfCard(part: Rect) = part.bottom <= cardTop || (cardBeside && part.right <= cardLeft)
            for (text in if (friend == null) listOf("1:30", "your turn") else listOf("Paused", "$friend's turn")) {
                val node = assertNotNull(textStarting(text), "$name: no $text")
                val shown = node.boundsInRoot
                assertTrue(shown.width == node.size.width.toFloat() && shown.height == node.size.height.toFloat() && shown.width > 0f, "$name: $text shows as $shown of ${node.size}")
                assertTrue(shown.left >= screen.left && shown.top >= screen.top && shown.right <= screen.right && clearOfCard(shown), "$name: $text at $shown, the card from $cardLeft, $cardTop")
            }
            for (label in listOf("Back to the board", "Start the trial over", "Hint")) {
                val shown = button(label).boundsInRoot
                assertTrue(shown.width == 48f && shown.height == 48f && shown.left >= screen.left && shown.right <= screen.right && shown.bottom <= cardTop, "$name: $label at $shown, the card from $cardTop")
            }
            fun chips() = nodes().filter { node -> node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith("Your pawn") } }
            assertEquals(souls, chips().size, name)
            for (i in chips().indices) {
                val row = assertNotNull(nodes().firstOrNull { SemanticsProperties.HorizontalScrollAxisRange in it.config }, "$name: the souls don't scroll")
                assertNotNull(row.config[SemanticsActions.ScrollBy].action)(chips()[i].positionInRoot.x - row.boundsInRoot.left, 0f)
                settle()
                val chip = chips()[i]
                val shown = chip.boundsInRoot
                assertTrue(shown.width == chip.size.width.toFloat() && shown.height == chip.size.height.toFloat() && shown.width > 0f, "$name: soul $i shows as $shown of ${chip.size}")
                assertTrue(clearOfCard(shown), "$name: soul $i at $shown, the card from $cardLeft, $cardTop")
            }
            for (label in listOf("New trial", "Undo", "End turn")) {
                assertWhole(label)
                if (cardIsWhole()) scrollCard(button(label).positionInRoot.y - card().boundsInRoot.top)
                assertShown(label, "scrolled to")
            }
            scrollCard(-10_000f)
            val title = assertNotNull(textStarting("Trial for your pawn"), "$name: no title")
            assertTrue(title.boundsInRoot.height == title.size.height.toFloat(), "$name: the card's title shows as ${title.boundsInRoot}")
        }

        /** Takes a Black pawn down to the Inferno, to a trial on one board or on the most there are. */
        suspend fun descend(manyBoards: Boolean) {
            Palette.heat = 1f
            viewModel.play("e2e4", "d7d5", "e4d5")
            viewModel.enterHell()
            val trials = viewModel.allPuzzles.map { GameSession(GameMode(puzzle = it)) }
            trial = if (manyBoards) trials.maxBy { it.state.focusArea().height } else trials.minBy { it.state.focusArea().height }
        }

        suspend fun settle() = repeat(61) { unseenFrame(50) }

        /** Lets everything waiting its turn run after the frame, as between two frames on a screen. */
        private suspend fun unseenFrame(millis: Int) {
            scene.render(unseen.canvas.asComposeCanvas(), time)
            time += millis * 1_000_000L
            yield()
        }

        suspend fun resize(width: Int, height: Int) {
            size = IntSize(width, height)
            scene.size = size
            settle()
        }

        private fun nodes(): List<SemanticsNode> {
            fun below(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::below)
            return owners.flatMap { below(it.rootSemanticsNode) }
        }

        private fun buttons() = nodes().filter { SemanticsActions.OnClick in it.config }

        /**
         * The last so named: the Inferno's screen, waiting out of sight, has an Undo and an End turn
         * too. Down there, the board's screen is hidden from semantics, so there's only one.
         */
        private fun button(label: String): SemanticsNode = assertNotNull(
            buttons().lastOrNull { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } ||
                    label in node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            },
            "$name: no $label",
        )

        suspend fun press(label: String) {
            assertNotNull(button(label).config[SemanticsActions.OnClick].action)()
            settle()
        }

        /** A finger drawn a little way across the board's side of the screen, and held so nothing flings. */
        suspend fun drag() {
            val start = Offset(size.width * 0.2f, size.height * 0.5f)
            scene.sendPointerEvent(PointerEventType.Press, start, timeMillis = time / 1_000_000, type = PointerType.Touch)
            for (i in 1..20) {
                scene.sendPointerEvent(PointerEventType.Move, start + Offset(minOf(i, 8) * 5f, 0f), timeMillis = time / 1_000_000, type = PointerType.Touch)
                unseenFrame(16)
            }
            scene.sendPointerEvent(PointerEventType.Release, start + Offset(40f, 0f), timeMillis = time / 1_000_000, type = PointerType.Touch)
            settle()
        }

        fun shot(shotName: String) {
            assertTrue(pictureNames.add(shotName), "two pictures called $shotName")
            frame()
            val image = assertNotNull(surface.makeImageSnapshot(IRect.makeWH(size.width, size.height)))
            pictures += CoroutineScope(Dispatchers.Default).async {
                File("build/screens").apply { mkdirs() }.resolve("$shotName.png").writeBytes(assertNotNull(image.encodeToData()).bytes)
            }
        }

        /** How many pixels show a board's light squares. */
        fun boardPixels(): Int {
            frame()
            val pixels = assertNotNull(surface.makeImageSnapshot(IRect.makeWH(size.width, size.height))).toComposeImageBitmap().toPixelMap()
            val light = Palette.lightSquare
            return (0 until pixels.height).sumOf { y -> (0 until pixels.width).count { x -> pixels[x, y] == light } }
        }

        /**
         * Where the board is, found by its light squares. All of it shows only if what's found is
         * square: a board cut off by the screen's edge or lying under a card isn't.
         */
        private fun board(): Rect {
            frame()
            val pixels = assertNotNull(surface.makeImageSnapshot(IRect.makeWH(size.width, size.height))).toComposeImageBitmap().toPixelMap()
            val light = Palette.lightSquare
            var found: Rect? = null
            for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
                if (pixels[x, y] != light) continue
                val here = Rect(x.toFloat(), y.toFloat(), x + 1f, y + 1f)
                found = found?.let { Rect(minOf(it.left, here.left), minOf(it.top, here.top), maxOf(it.right, here.right), maxOf(it.bottom, here.bottom)) } ?: here
            }
            return assertNotNull(found, "$name: no board")
        }

        /** Where the camera puts the boards the trial is played on. */
        private fun trialBoards(): Rect {
            val area = assertNotNull(trial).state.focusArea()
            val camera = assertNotNull(camera)
            val boards = Rect(camera.toScreen(area.topLeft), camera.toScreen(area.bottomRight))
            assertTrue(boards.top >= camera.coveredTop, "$name: the trial at $boards, under the bar")
            return boards
        }

        /** The label on [button] is all there, not cut short. */
        private fun assertWhole(label: String) {
            val layouts = mutableListOf<TextLayoutResult>()
            button(label).config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            val text = assertNotNull(layouts.firstOrNull(), "$name: no text for $label")
            assertTrue(text.lineCount == 1 && text.size.width + 1 >= text.multiParagraph.maxIntrinsicWidth, "$name: $label is cut short")
        }

        /**
         * The whole board shows, at a size to play on, beside the card, whose buttons read in full;
         * [others] are on the screen, clear of the card and the bars.
         */
        private fun assertPlayable(stage: String, title: String, turnButtons: List<String>, others: List<String>) {
            val screen = Rect(left.toFloat(), STATUS_BAR.toFloat(), size.width - right.toFloat(), size.height - bottom.toFloat())
            fun onScreen(part: Rect) = part.left >= screen.left && part.top >= screen.top && part.right <= screen.right && part.bottom <= screen.bottom
            val turn = turnButtons.map { label ->
                assertWhole(label)
                button(label).boundsInRoot.also { assertTrue(onScreen(it), "$name $stage: $label at $it") }
            }
            // The card's title is 14 below its top edge, and its buttons are inset from its sides by 18.
            val top = assertNotNull(
                nodes().firstOrNull { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == title } },
                "$name $stage: no $title",
            ).boundsInRoot.top - 14
            val card = Rect(turn.first().left - 18, top, turn.last().right + 18, size.height.toFloat())
            val board = if (inferno) trialBoards() else board()
            // A single board's light squares make a square, unless part of it is cut off or covered.
            assertTrue(inferno || abs(board.width - board.height) <= 3f, "$name $stage: the board shows as $board")
            // Several boards to play can't all be big: a tap on squares too small to aim at zooms in.
            assertTrue(board.width >= if ("-many-" in name) 60f else 100f, "$name $stage: the board is only $board")
            // A pixel of grace: a tall spread of boards is framed to the view's very edge.
            assertTrue(onScreen(board.deflate(1f)) && board.right <= card.left, "$name $stage: the board at $board, the card from ${card.left}")
            for (label in others) {
                val other = button(label).boundsInRoot
                assertTrue(onScreen(other) && other.width > 0f && !other.overlaps(card), "$name $stage: $label at $other, the card from ${card.left}")
                assertTrue(!other.overlaps(board), "$name $stage: $label at $other over the board at $board")
            }
        }

        /** The board still shows, and the card's column leaves the slice buttons clear: true even after a drag. */
        fun assertInReach(stage: String) {
            shot("$name-$stage")
            // The narrowest phones have the room for less of a board.
            assertTrue(boardPixels() > if (size.width < 740) 4_000 else 6_000, "$name $stage: ${boardPixels()} pixels of board")
            val card = Rect(button("Undo").boundsInRoot.left - 18, 0f, button("End turn").boundsInRoot.right + 18, size.height.toFloat())
            for (label in SLICE_BUTTONS) {
                val rail = button(label).boundsInRoot
                assertTrue(!rail.overlaps(card), "$name $stage: the card at $card covers $label at $rail")
                assertTrue(rail.bottom <= size.height - bottom && rail.right <= size.width - right, "$name $stage: $label at $rail")
            }
        }

        fun assertPlayable(stage: String) {
            assertInReach(stage)
            assertPlayable(stage, "White to move", listOf("Undo", "Present", "End turn"), SLICE_BUTTONS)
        }

        /** The card's buttons read in full, and none is cut by the card or the screen's edge. */
        fun assertButtonsWhole() {
            shot(name)
            for (label in listOf(if (inferno) "New trial" else "Present", "Undo", "End turn")) {
                assertWhole(label)
                val node = button(label)
                val shown = node.boundsInRoot
                assertTrue(shown.width == node.size.width.toFloat() && shown.height == node.size.height.toFloat() && shown.height >= 40f, "$name: $label shows as $shown of ${node.size}")
                assertTrue(shown.bottom <= size.height - bottom && shown.right <= size.width - right, "$name: $label at $shown")
            }
        }

        /** The way back, Restart and Hint keep their size, the title shows, and every soul can be scrolled to. */
        suspend fun assertSoulsFit() {
            shot(name)
            for (label in listOf("Back to the board", "Start the trial over", "Hint")) {
                val shown = button(label).boundsInRoot
                assertTrue(shown.width == 48f && shown.height == 48f && shown.left >= left && shown.right <= size.width - right, "$name: $label at $shown")
            }
            val title = assertNotNull(nodes().firstOrNull { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "The Inferno" } }, "$name: no title")
            assertTrue(title.boundsInRoot.width >= 100f, "$name: the title at ${title.boundsInRoot}")
            fun chips() = nodes().filter { node -> node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith("Your pawn") } }
            assertTrue(chips().size == souls, "$name: ${chips().size} souls")
            fun assertSeen(chip: SemanticsNode, which: String) = assertTrue(chip.boundsInRoot.width == chip.size.width.toFloat() && chip.size.width > 0, "$name: the $which soul shows as ${chip.boundsInRoot} of ${chip.size}")
            assertSeen(chips().first(), "first")
            val row = assertNotNull(nodes().firstOrNull { SemanticsProperties.HorizontalScrollAxisRange in it.config }, "$name: the souls don't scroll")
            assertNotNull(row.config[SemanticsActions.ScrollBy].action)(10_000f, 0f)
            settle()
            assertSeen(chips().last(), "last")
        }

        fun assertTrialPlayable() {
            shot("$name-trial")
            assertPlayable(
                "trial",
                "Trial for your pawn",
                listOf("New trial", "Undo", "End turn"),
                listOf("Back to the board", "Start the trial over", "Hint"),
            )
            // The fire stays clear of the pieces nearest the bottom: the pale squares of the lowest
            // rank still show pale, if dimmer near the edge of the screen; a flame over one doesn't.
            val boards = trialBoards()
            val square = Layout.SQ * assertNotNull(camera).scale
            val pixels = assertNotNull(surface.makeImageSnapshot(IRect.makeWH(size.width, size.height))).toComposeImageBitmap().toPixelMap()
            val rows = (boards.bottom - square).toInt()..<boards.bottom.toInt().coerceAtMost(size.height)
            val columns = boards.left.toInt().coerceAtLeast(0)..<boards.right.toInt()
            val pale = rows.sumOf { y -> columns.count { x -> pixels[x, y].green > 0.6f } }
            assertTrue(pale > rows.count() * columns.count() * 2 / 5, "$name: $pale pale pixels in the lowest rank")
        }
    }

    /** In Windows' default font they're purple emoji. */
    @Test
    fun `pawns are drawn in ink`() = onMain {
        val viewModel = games.open(FakePlatform(dir))
        viewModel.startGame(GameMode())
        val pixels = draw("pawns", 1280, 800) { MadnessChess(viewModel, systemDark = false, onDark = {}) }.toComposeImageBitmap().toPixelMap()
        // A pawn's body is one flat colour, so the emoji's shades of purple show up as purple pixels in Black's row.
        var purple = 0
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            val c = pixels[x, y]
            if (c.blue in 0.35f..0.62f && c.blue - c.green > 0.18f && c.blue - c.red > 0.1f) purple++
        }
        assertTrue(purple < 1_500, "$purple purple pixels")
    }

    @Test
    fun `a taken pawn has no emoji in the Inferno`() = onMain {
        val viewModel = games.open(FakePlatform(dir))
        viewModel.startGame(GameMode(modes = setOf(Mode.INFERNO)))
        viewModel.play("e2e4", "d7d5", "e4d5")
        viewModel.enterHell()
        val pixels = draw("taken-pawn", 1280, 800) { MadnessChess(viewModel, systemDark = false, onDark = {}) }.toComposeImageBitmap().toPixelMap()
        // Everything there is red, white or black.
        val blue = (0 until pixels.height).sumOf { y -> (0 until pixels.width).count { x -> pixels[x, y].let { it.blue > it.red + 0.1f } } }
        assertTrue(blue < 20, "$blue blue pixels")
    }

    private data class Bars(val name: String, val left: Int, val right: Int, val bottom: Int)

    private companion object {
        const val STATUS_BAR = 24
        val SLICE_BUTTONS = listOf("Show the whole multiverse", "History view: this timeline through time", "Parallel view: this moment across timelines")
        /** Windows wider than high, but no wider than an upright phone. */
        val SPLIT_SCREENS = listOf(411 to 300, 400 to 270, 480 to 320, 360 to 300, 460 to 440)
        const val LONG_NAME = "Maximiliana Wolframs"
        const val NOTICE = "Black has played. It's your turn: 1:30 left here before you must go back."
        const val IN_CHECK = "Your king could be captured. Undo and try different moves."
        const val ERROR = "That isn't checkmate: Black can still play. Try again."
        val SIDEWAYS_PHONES = listOf(640 to 360, 667 to 375, 740 to 360, 780 to 360, 830 to 393, 915 to 412)
        /** The bars' name and the insets left, right and below; "left" is a phone turned that way, with its camera there. */
        val BARS = listOf(Bars("below", 0, 0, 24), Bars("side", 0, 48, 0), Bars("left", 48, 0, 24))
    }
}
