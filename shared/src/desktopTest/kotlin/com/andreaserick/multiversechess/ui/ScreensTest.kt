package com.andreaserick.multiversechess.ui

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.andreaserick.multiversechess.FakePlatform
import com.andreaserick.multiversechess.GameViewModel
import com.andreaserick.multiversechess.Games
import com.andreaserick.multiversechess.MadnessChess
import com.andreaserick.multiversechess.engine.GameMode
import com.andreaserick.multiversechess.engine.Mode
import com.andreaserick.multiversechess.engine.Pos
import com.andreaserick.multiversechess.engine.Side
import com.andreaserick.multiversechess.engine.Variant
import com.andreaserick.multiversechess.online.OnlineStatus
import com.andreaserick.multiversechess.online.Ticket
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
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

    @AfterTest
    fun close() {
        games.close()
        Palette.dark = false
    }

    /** Draws [content] once each of [presses], the buttons and switches with these names, has been pressed. */
    private suspend fun draw(name: String, width: Int, height: Int, presses: List<String> = emptyList(), content: @Composable () -> Unit): Image {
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
            val image = scene.render(time)
            File("build/screens").apply { mkdirs() }.resolve("$name.png").writeBytes(assertNotNull(image.encodeToData()).bytes)
            return image
        } finally {
            scene.close()
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun ImageComposeScene.press(name: String) {
        fun below(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::below)
        val button = semanticsOwners.flatMap { below(it.rootSemanticsNode) }.firstOrNull { node ->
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

    @Test
    fun lobby() = onMain {
        val ticket = Ticket("ABCDEFGHJK", "token", Side.WHITE, Variant.STANDARD, timelineLimit = 4)
        draw("lobby", 1280, 800) {
            MultiverseChessTheme { Surface { LobbyScreen(OnlineStatus(ticket, "https://relay.invalid/join/ABCDEFGHJK"), onBack = {}) } }
        }
    }

    /** Phones held sideways, with the status bar on top and the navigation bar below or, with buttons, at the side. */
    @Test
    fun `a phone held sideways keeps the board and the slice buttons in view`() = onMain {
        for ((width, height) in listOf(740 to 360, 780 to 360, 830 to 393)) {
            for ((bars, right, bottom) in listOf(Triple("below", 0, 24), Triple("side", 48, 0))) {
                for (dark in listOf(false, true)) {
                    Phone("sideways-$width-$height-$bars-${if (dark) "dark" else "light"}", width, height, right, bottom, dark).use { phone ->
                        phone.settle()
                        phone.assertPlayable("tips")
                        if (dark) return@use
                        phone.drag()
                        phone.assertPlayable("dragged")
                        phone.press("Hide tips")
                        phone.press("Present")
                        phone.assertPlayable("present")
                    }
                }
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
                for ((width, height) in listOf(780 to 360, 400 to 800, 400 to 270, 400 to 800, 780 to 360)) {
                    phone.resize(width, height)
                    phone.drag()
                    phone.press("Present")
                    phone.shot("turned-$tips-$width-$height")
                    // In half a split screen the top bar and the card cover everything, so there's no
                    // board to see until the window is tall again.
                    if (height > 300) assertTrue(phone.boardPixels() > 4_000, "$tips $width x $height: ${phone.boardPixels()}")
                }
            }
        }
    }

    /** The game with every mode on, on a phone: a screen with system bars, which ImageComposeScene can't have. */
    @OptIn(InternalComposeUiApi::class)
    private inner class Phone(
        private val name: String,
        width: Int,
        height: Int,
        private val right: Int,
        private val bottom: Int,
        dark: Boolean,
    ) : AutoCloseable {
        private val owners = mutableListOf<SemanticsOwner>()
        private val viewModel = games.open(FakePlatform(File(dir, name).apply { mkdirs() })).apply {
            startGame(GameMode(modes = Mode.entries.toSet()))
        }
        private var time = 0L
        private var size = IntSize(width, height)
        private val surface = SkiaSurface.makeRasterN32Premul(900, 900)
        private val scene = CanvasLayersComposeScene(
            density = Density(1f),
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
                    override val navigationBars get() = PlatformInsets(right = right, bottom = bottom)
                }
            },
        )

        private fun insets() = PlatformInsets(top = STATUS_BAR, right = right, bottom = bottom)

        init {
            scene.setContent { MadnessChess(viewModel, systemDark = dark, onDark = {}) }
        }

        override fun close() = scene.close()

        private fun frame() {
            surface.canvas.clear(0)
            scene.render(surface.canvas.asComposeCanvas(), time)
        }

        suspend fun settle() = repeat(61) {
            frame()
            time += 50_000_000
            delay(2)
        }

        suspend fun resize(width: Int, height: Int) {
            size = IntSize(width, height)
            scene.size = size
            settle()
        }

        private fun buttons(): List<SemanticsNode> {
            fun below(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::below)
            return owners.flatMap { below(it.rootSemanticsNode) }.filter { SemanticsActions.OnClick in it.config }
        }

        /** The last so named: the Inferno's screen, waiting out of sight, has an Undo and an End turn too. */
        private fun button(label: String): SemanticsNode = assertNotNull(
            buttons().lastOrNull { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } ||
                    label in node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            },
            "no $label",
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
                frame()
                time += 16_000_000
                delay(2)
            }
            scene.sendPointerEvent(PointerEventType.Release, start + Offset(40f, 0f), timeMillis = time / 1_000_000, type = PointerType.Touch)
            settle()
        }

        fun shot(shotName: String) {
            frame()
            val data = assertNotNull(surface.makeImageSnapshot(IRect.makeWH(size.width, size.height))?.encodeToData())
            File("build/screens").apply { mkdirs() }.resolve("$shotName.png").writeBytes(data.bytes)
        }

        /** How many pixels show a board's light squares. */
        fun boardPixels(): Int {
            frame()
            val pixels = assertNotNull(surface.makeImageSnapshot(IRect.makeWH(size.width, size.height))).toComposeImageBitmap().toPixelMap()
            val light = Palette.lightSquare
            return (0 until pixels.height).sumOf { y -> (0 until pixels.width).count { x -> pixels[x, y] == light } }
        }

        /** The board shows, at a size to play on, and the card leaves the slice buttons clear. */
        fun assertPlayable(stage: String) {
            shot("$name-$stage")
            assertTrue(boardPixels() > 6_000, "$name $stage: ${boardPixels()} pixels of board")
            // The card's buttons are inset from its edges by 18 and 14.
            val undo = button("Undo").boundsInRoot
            val card = Rect(undo.left - 18, 0f, button("End turn").boundsInRoot.right + 18, size.height.toFloat())
            for (label in listOf("Show the whole multiverse", "History view: this timeline through time", "Parallel view: this moment across timelines")) {
                val rail = button(label).boundsInRoot
                assertTrue(!rail.overlaps(card), "$name $stage: the card at $card covers $label at $rail")
                assertTrue(rail.bottom <= size.height - bottom && rail.right <= size.width - right, "$name $stage: $label at $rail")
            }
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

    private companion object {
        const val STATUS_BAR = 24
    }
}
