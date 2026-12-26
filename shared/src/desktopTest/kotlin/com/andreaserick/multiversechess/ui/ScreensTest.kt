package com.andreaserick.multiversechess.ui

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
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
import org.jetbrains.skia.Image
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
}
