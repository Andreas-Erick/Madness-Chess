package com.andreaserick.multiversechess.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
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
    fun `Possession colours only squares that were plain, and the other modes keep theirs`() {
        var teal = 0
        // The pattern repeats after 99 squares, and the board starts at column -1.
        for (row in 0 until 99) for (column in -1 until 98) {
            if ((column + row) % 2 == 0) continue
            val mode = modeAt(column, row)
            if (mode == Mode.POSSESSION) teal++
            assertEquals(before(column, row), mode.takeIf { it != Mode.POSSESSION }, "column $column, row $row")
        }
        assertTrue(teal > 0)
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
