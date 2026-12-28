package com.andreaserick.multiversechess.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import com.andreaserick.multiversechess.engine.GameMode
import com.andreaserick.multiversechess.engine.Mode
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS

class WallpaperTest {
    /** The Inferno's and Quantum's squares as they were before there was a third mode. */
    private fun before(column: Int, row: Int): Mode? = when {
        Math.floorMod(column * 3 + row * 5, 9) == 0 -> Mode.INFERNO
        Math.floorMod(column * 7 + row * 3, 11) == 0 -> Mode.QUANTUM
        else -> null
    }

    @Test
    fun `later modes colour only squares that were plain, and the first two keep theirs`() {
        val later = Mode.entries.drop(2)
        val squares = later.associateWith { 0 }.toMutableMap()
        // The pattern repeats after 99 squares, and the board starts at column -1.
        for (row in 0 until 99) for (column in -1 until 98) {
            if ((column + row) % 2 == 0) continue
            val mode = modeAt(column, row)
            if (mode in later) squares.merge(checkNotNull(mode), 1, Int::plus)
            assertEquals(before(column, row), mode.takeIf { it !in later }, "column $column, row $row")
        }
        assertTrue(squares.values.all { it > 0 }, "$squares")
    }

    /** On Windows only, like the other tests that draw. One mode winds the board as far as another, so its squares are in the same places. */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `Possession's squares are plain without it`() {
        assertPlainWithout(
            teal = lerp(Palette.wallpaper, Palette.possession, 0.45f),
            plain = Palette.wallpaper,
        ) { modes -> Wallpaper(title = { Offset(200f, 100f) }, modes = modes, modifier = Modifier.fillMaxSize()) }
        assertPlainWithout(
            teal = Palette.possession.copy(alpha = 0.13f).compositeOver(Palette.floor),
            plain = Palette.floorCheck,
        ) { modes ->
            val floor = FloorPattern(modes)
            Canvas(Modifier.fillMaxSize()) { floor.draw(this) }
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `without modes the board is ruled straight`() {
        val board = draw { Wallpaper(title = { Offset(200f, 100f) }, modes = emptySet(), modifier = Modifier.fillMaxSize()) }
        // Down one of its columns, square and gap take turns, each as high as the one before.
        val changes = (130 until 690).filter { y -> board[20, y].isAbout(Palette.wallpaper) != board[20, y - 1].isAbout(Palette.wallpaper) }
        val heights = changes.zipWithNext { a, b -> b - a }
        assertTrue(heights.size > 5 && heights.max() - heights.min() <= 1, "$heights")
    }

    /** Whatever the room: next to none on a small phone, or beside the card on a wide screen. */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `the notes keep to their room, and every level has some`() {
        val rooms = listOf(Rect(0f, 100f, 400f, 100f), Rect(0f, 100f, 400f, 160f), Rect(0f, 100f, 400f, 240f), Rect(30f, 100f, 300f, 340f), Rect(0f, 100f, 400f, 700f))
        for (level in 1..GameMode.MAX_MADNESS) for (room in rooms) {
            val page = draw {
                val measurer = rememberTextMeasurer()
                Canvas(Modifier.fillMaxSize()) { notes(level, room, middle = 200f, eye = Offset(200f, 270f), unit = 1f, measurer, alpha = 1f) }
            }
            var written = 0
            for (y in 0 until page.height) for (x in 0 until page.width) {
                if (page[x, y].alpha == 0f) continue
                written++
                assertTrue(x >= room.left - 1 && x <= room.right + 1 && y >= room.top - 1 && y <= room.bottom + 1, "level $level writes at $x, $y, out of $room")
            }
            if (room.height > 500) assertTrue(written > 300, "level $level has $written pixels of notes")
        }
    }

    private fun assertPlainWithout(teal: Color, plain: Color, board: @Composable (Set<Mode>) -> Unit) {
        val with = draw { board(setOf(Mode.POSSESSION)) }
        val without = draw { board(setOf(Mode.INFERNO)) }
        var squares = 0
        for (y in 0 until with.height) for (x in 0 until with.width) {
            if (!with[x, y].isAbout(teal)) continue
            squares++
            assertTrue(without[x, y].isAbout(plain), "${without[x, y]} at $x, $y")
        }
        assertTrue(squares > 1_000, "$squares teal pixels")
    }

    private fun draw(content: @Composable () -> Unit): PixelMap {
        val scene = ImageComposeScene(400, 700, Density(1f), content = content)
        try {
            return scene.render().toComposeImageBitmap().toPixelMap()
        } finally {
            scene.close()
        }
    }

    private fun Color.isAbout(other: Color) =
        abs(red - other.red) < 0.006f && abs(green - other.green) < 0.006f && abs(blue - other.blue) < 0.006f
}
