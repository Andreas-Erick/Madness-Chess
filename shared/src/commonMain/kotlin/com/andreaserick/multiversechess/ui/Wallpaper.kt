package com.andreaserick.multiversechess.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import com.andreaserick.multiversechess.engine.Mode
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The menu's wallpaper: a chessboard that starts below the title and bends as the game gets madder.
 * It's faint and holds still, so it's easy on the eyes: it only moves when a mode is switched. Each mode winds its middle further into a whirlpool and brings a colour of
 * its own into the squares: red for the Inferno, violet for Quantum.
 *
 * [title] is the middle of the title's lower edge: the board starts there, with the whirlpool right
 * below. Until it's known, a place for a typical phone.
 */
@Composable
fun Wallpaper(title: () -> Offset?, modes: Set<Mode>, modifier: Modifier = Modifier) {
    val reducedMotion = LocalReducedMotion.current
    val winding = tween<Float>(if (reducedMotion) 0 else 900, easing = FastOutSlowInEasing)
    val burning by animateFloatAsState(if (Mode.INFERNO in modes) 1f else 0f, winding, label = "inferno")
    val splitting by animateFloatAsState(if (Mode.QUANTUM in modes) 1f else 0f, winding, label = "quantum")
    val board = remember { WarpedBoard() }
    Canvas(modifier.graphicsLayer()) {
        val u = wallpaperUnit()
        val under = title() ?: Offset(size.width / 2, size.height * 0.2f)
        val start = under.y + 18f * u
        val reach = 170f * u
        drawRect(Palette.background)
        board.lay(size, start, CELL * u, Offset(under.x, start + reach), reach, burning + splitting)
        val plain = Palette.wallpaper
        board.draw(
            this,
            plain,
            lerp(plain, Palette.inferno, 0.45f * burning),
            lerp(plain, Palette.quantum, 0.45f * splitting),
        )
    }
}

/**
 * The floor under a game's boards: the menu's wallpaper gone faint and still, as wound up as the
 * game is mad. Laid out again only when the view's size or the game changes.
 */
internal class FloorPattern(private val modes: Set<Mode>) {
    private val board = WarpedBoard()
    private var laidFor = Size.Unspecified

    fun draw(scope: DrawScope) = with(scope) {
        drawRect(Palette.floor)
        if (laidFor != size) {
            laidFor = size
            val u = wallpaperUnit()
            val reach = min(size.width, size.height) * 0.62f
            board.lay(size, -4 * CELL * u, 1.5f * CELL * u, Offset(size.width / 2, size.height * 0.45f), reach, modes.size.toFloat())
        }
        val plain = Palette.floorCheck
        board.draw(
            this,
            plain,
            if (Mode.INFERNO in modes) Palette.inferno.copy(alpha = 0.13f) else plain,
            if (Mode.QUANTUM in modes) Palette.quantum.copy(alpha = 0.13f) else plain,
        )
    }
}

/** The side of a square, in units of a 412 dp wide phone. */
private const val CELL = 52f

/** Points along each side of a square, so its sides can bend. */
private const val STEPS = 8

/** Rows at the top that open up from nothing, like squares nearing a fold. */
private const val FOLD = 4

/**
 * The wallpaper's unit of length: a 412 dp wide phone's width is 412 of them. A screen wider than a
 * phone's proportions is measured by its height instead, so a tablet shows more squares, not bigger ones.
 */
private fun DrawScope.wallpaperUnit(): Float = min(size.width / 412f, size.height / 700f)

/** The black squares of a chessboard with a whirlpool in it, as one path for each colour. */
private class WarpedBoard {
    private val plain = Path()
    private val burnt = Path()
    private val split = Path()

    fun draw(scope: DrawScope, ink: Color, red: Color, violet: Color) = with(scope) {
        drawPath(plain, ink)
        drawPath(burnt, red)
        drawPath(split, violet)
    }

    /**
     * Lays the board from [top] down over [size]. The whirlpool is around [eye], [reach] wide, and
     * wound up by [madness]: 0 for a game without extra modes, and 1 more for each.
     */
    fun lay(size: Size, top: Float, cell: Float, eye: Offset, reach: Float, madness: Float) {
        plain.rewind()
        burnt.rewind()
        split.rewind()
        val turn = 1.7f * madness
        val pinch = 0.24f * madness
        val ripple = cell * (0.15f + 0.05f * madness)

        fun rowY(row: Float): Float {
            val folded = cell * FOLD / 2
            return top + if (row < FOLD) folded * (row / FOLD) * (row / FOLD) else folded + (row - FOLD) * cell
        }

        fun add(path: Path, column: Float, row: Float, first: Boolean) {
            val u = column * cell
            val v = rowY(row)
            val dx = u + ripple * sin(v / cell * 0.8f) - eye.x
            val dy = v + ripple * sin(u / cell * 0.66f) - eye.y
            // Nothing outside the whirlpool's reach turns, so it never touches the title.
            val inside = (1f - (dx * dx + dy * dy) / (reach * reach)).coerceAtLeast(0f)
            val near = inside * inside
            val c = cos(turn * near)
            val s = sin(turn * near)
            val k = 1f - pinch * near
            val x = eye.x + (dx * c - dy * s) * k
            val y = eye.y + (dx * s + dy * c) * k
            if (first) path.moveTo(x, y) else path.lineTo(x, y)
        }

        val columns = ceil(size.width / cell).toInt() + 1
        val rows = ceil((size.height - top) / cell).toInt() + FOLD / 2 + 1
        for (j in 0 until rows) for (i in -1 until columns) {
            if ((i + j) % 2 == 0) continue
            val path = when {
                Math.floorMod(i * 3 + j * 5, 9) == 0 -> burnt
                Math.floorMod(i * 7 + j * 3, 11) == 0 -> split
                else -> plain
            }
            for (k in 0 until STEPS) add(path, i + k / STEPS.toFloat(), j.toFloat(), first = k == 0)
            for (k in 0 until STEPS) add(path, i + 1f, j + k / STEPS.toFloat(), first = false)
            for (k in 0 until STEPS) add(path, i + 1f - k / STEPS.toFloat(), j + 1f, first = false)
            for (k in 0 until STEPS) add(path, i.toFloat(), j + 1f - k / STEPS.toFloat(), first = false)
            path.close()
        }
    }
}
