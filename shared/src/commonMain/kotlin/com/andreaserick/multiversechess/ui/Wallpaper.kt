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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.util.lerp
import com.andreaserick.multiversechess.engine.GameMode
import com.andreaserick.multiversechess.engine.Mode
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The menu's wallpaper: a chessboard that starts below the title and bends as the game gets madder.
 * It's faint and holds still, so it's easy on the eyes: it only moves when a mode is switched. Each
 * mode winds its middle further into a whirlpool and brings a colour of its own into the squares.
 *
 * Without a mode it's perfectly straight. On it are the [notes] of that level of madness.
 *
 * [title] is the middle of the title's lower edge: the board starts there, with the whirlpool right
 * below. Until it's known, a place for a typical phone. [room] is where there's nothing in front of
 * the wallpaper, for the notes; until it's known, there are none.
 */
@Composable
fun Wallpaper(title: () -> Offset?, modes: Set<Mode>, modifier: Modifier = Modifier, room: () -> Rect? = { null }) {
    val reducedMotion = LocalReducedMotion.current
    val winding = tween<Float>(if (reducedMotion) 0 else 900, easing = FastOutSlowInEasing)
    // How far each mode has come in, from 0 to 1.
    val amounts = Mode.entries.associateWith { mode -> animateFloatAsState(if (mode in modes) 1f else 0f, winding, label = mode.key) }
    val madness = GameMode(modes = modes).madness
    val pages = (1..GameMode.MAX_MADNESS).associateWith { level -> animateFloatAsState(if (level == madness) 1f else 0f, winding, label = "notes") }
    val measurer = rememberTextMeasurer(cacheSize = 256)
    val board = remember { WarpedBoard() }
    Canvas(modifier.graphicsLayer()) {
        val u = wallpaperUnit()
        val under = title() ?: Offset(size.width / 2, size.height * 0.2f)
        val start = under.y + 18f * u
        val reach = 170f * u
        drawRect(Palette.background)
        val eye = Offset(under.x, start + reach)
        board.lay(size, start, CELL * u, eye, reach, madness = amounts.values.map { it.value }.sum())
        val plain = Palette.wallpaper
        board.draw(this, plain) { mode -> lerp(plain, mode.colour, 0.45f * amounts.getValue(mode).value) }
        val free = room() ?: return@Canvas
        val page = Rect(free.left, maxOf(free.top, start), free.right, free.bottom)
        for ((level, amount) in pages) {
            // The ruled line that the straight board hangs from.
            if (level == 1) drawLine(Palette.note, Offset(0f, start), Offset(size.width, start), u, alpha = 0.7f * amount.value)
            notes(level, page, under.x, eye, u, measurer, amount.value)
        }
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
        board.draw(this, plain) { mode -> if (mode in modes) mode.colour.copy(alpha = 0.13f) else plain }
    }
}

/** The side of a square, in units of a 412 dp wide phone. */
private const val CELL = 52f

/** Points along each side of a square, so its sides can bend. Past two modes the whirlpool is so tight that it takes more. */
private const val STEPS = 8
private const val FINE_STEPS = 16

/** Rows at the top that open up from nothing, like squares nearing a fold. */
private const val FOLD = 4

/**
 * The wallpaper's unit of length: a 412 dp wide phone's width is 412 of them. A screen wider than a
 * phone's proportions is measured by its height instead, so a tablet shows more squares, not bigger ones.
 */
private fun DrawScope.wallpaperUnit(): Float = min(size.width / 412f, size.height / 700f)

/** The mode that colours the black square in this column and row when it's on, or null for one that stays plain. */
internal fun modeAt(column: Int, row: Int): Mode? = when {
    Math.floorMod(column * 3 + row * 5, 9) == 0 -> Mode.INFERNO
    Math.floorMod(column * 7 + row * 3, 11) == 0 -> Mode.QUANTUM
    Math.floorMod(column * 3 + row * 5, 9) == 4 -> Mode.POSSESSION
    Math.floorMod(column * 3 + row * 5, 9) == 7 -> Mode.LOOKING_GLASS
    Math.floorMod(column * 3 + row * 5, 9) == 2 -> Mode.CRUMBLING
    Math.floorMod(column * 3 + row * 5, 9) == 5 -> Mode.TREACHERY
    Math.floorMod(column * 3 + row * 5, 9) == 3 -> Mode.PARADOX
    Math.floorMod(column * 3 + row * 5, 9) == 8 -> Mode.AMNESIA
    else -> null
}

/** The black squares of a chessboard with a whirlpool in it, as one path for each colour. */
private class WarpedBoard {
    private val plain = Path()
    private val coloured = Mode.entries.associateWith { Path() }

    /** Draws the plain squares in [ink], and each mode's in the colour [of] it. */
    fun draw(scope: DrawScope, ink: Color, of: (Mode) -> Color) = with(scope) {
        drawPath(plain, ink)
        for ((mode, path) in coloured) drawPath(path, of(mode))
    }

    /**
     * Lays the board from [top] down over [size]. The whirlpool is around [eye], [reach] wide, and
     * wound up by [madness]: 0 for a game without extra modes, and 1 more for each.
     */
    fun lay(size: Size, top: Float, cell: Float, eye: Offset, reach: Float, madness: Float) {
        plain.rewind()
        coloured.values.forEach(Path::rewind)
        val turn = 1.7f * madness
        // Past four modes it only winds: pinched any further, its middle would turn inside out.
        val pinch = 0.24f * madness.coerceAtMost(4f)
        // A game without modes has a board as straight as a ruler's; the first mode bends it.
        val bent = madness.coerceAtMost(1f)
        val ripple = cell * (0.15f + 0.05f * madness) * bent

        fun rowY(row: Float): Float {
            val folded = cell * FOLD / 2
            val nearingFold = if (row < FOLD) folded * (row / FOLD) * (row / FOLD) else folded + (row - FOLD) * cell
            return top + lerp(row * cell, nearingFold, bent)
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

        val steps = if (madness > 2f) FINE_STEPS else STEPS
        val columns = ceil(size.width / cell).toInt() + 1
        val rows = ceil((size.height - top) / cell).toInt() + FOLD / 2 + 1
        for (j in 0 until rows) for (i in -1 until columns) {
            if ((i + j) % 2 == 0) continue
            val path = modeAt(i, j)?.let(coloured::getValue) ?: plain
            for (k in 0 until steps) add(path, i + k / steps.toFloat(), j.toFloat(), first = k == 0)
            for (k in 0 until steps) add(path, i + 1f, j + k / steps.toFloat(), first = false)
            for (k in 0 until steps) add(path, i + 1f - k / steps.toFloat(), j + 1f, first = false)
            for (k in 0 until steps) add(path, i.toFloat(), j + 1f - k / steps.toFloat(), first = false)
            path.close()
        }
    }
}
