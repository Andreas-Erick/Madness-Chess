package com.andreaserick.multiversechess.ui

import androidx.compose.animation.core.exponentialDecay
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** The camera stays usable whatever the controls cover: nothing it does may lose the board for good. */
class CameraStatePropertyTest {
    private val board = Layout.boardRect(0, 0)

    private fun camera() = CameraState().apply {
        reducedMotion = true
        worldBounds = board.inflate(Layout.SQ * 2)
    }

    private fun CameraState.assertUsable(where: String) {
        assertTrue(scale > 0f && scale.isFinite(), "$where: scale $scale")
        assertTrue(offset.x.isFinite() && offset.y.isFinite(), "$where: offset $offset")
    }

    private fun CameraState.assertShows(area: Rect, where: String) {
        val middle = toScreen(area.center)
        assertTrue(
            middle.x in 0f..viewSize.width.toFloat() && middle.y in 0f..viewSize.height.toFloat(),
            "$where: the area's middle is at $middle in $viewSize",
        )
    }

    /** A phone held sideways, where the top bar and the card together are taller than the screen. */
    @Test
    fun `bars taller than the view don't lose the board`() = runBlocking {
        val camera = camera().apply {
            viewSize = IntSize(780, 360)
            coveredTop = 104f
            coveredBottom = 260f
        }
        camera.focus(board)
        camera.assertUsable("framed")
        camera.assertShows(board, "framed")
        camera.transform(Offset(400f, 200f), Offset(30f, 10f), 1f)
        camera.assertUsable("dragged")
        camera.focus(board, resetZoom = true)
        camera.assertUsable("back to the present")
        camera.assertShows(board, "back to the present")
    }

    /** A small phone held upright, with every mode on and buttons to navigate with. */
    @Test
    fun `a sliver above the card still holds the whole board on an upright phone`() = runBlocking {
        val camera = camera().apply {
            viewSize = IntSize(360, 640)
            coveredTop = 132f
            coveredBottom = 428f
        }
        camera.focus(board)
        camera.assertUsable("framed")
        assertTrue(camera.toScreen(board.topLeft).y >= 132f && camera.toScreen(board.bottomRight).y <= 640f - 428f, "board out of the sliver")
    }

    /** Frames as fast as they're asked for, so a glide runs to its end. */
    private class Frames : MonotonicFrameClock {
        var drawn = 0
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = onFrame(++drawn * 16_000_000L)
    }

    /** A window a little taller than wide, with 20 pixels left between the bars and the card. */
    @Test
    fun `a sliver too thin to play in is left out`() = runBlocking {
        val camera = camera().apply {
            viewSize = IntSize(400, 420)
            coveredTop = 108f
            coveredBottom = 292f
        }
        camera.focus(board)
        assertTrue(camera.scale * Layout.SQ >= 10f, "squares of ${camera.scale * Layout.SQ} pixels")
    }

    /** The smallest upright phones have little more than that above the card, and keep the board there. */
    @Test
    fun `the smallest upright phone keeps the board above its card`() = runBlocking {
        val camera = camera().apply {
            viewSize = IntSize(320, 568)
            coveredTop = 132f
            coveredBottom = 388f
        }
        camera.focus(board)
        assertTrue(camera.toScreen(board.bottomRight).y <= 568f - 388f, "board under the card")
    }

    /** A phone turned to the left, with its camera's cutout down that edge. */
    @Test
    fun `a covered left edge stays clear`() = runBlocking {
        val camera = camera().apply {
            viewSize = IntSize(640, 360)
            coveredLeft = 48f
            coveredTop = 104f
            coveredCornerWidth = 440f
            coveredCornerHeight = 230f
        }
        camera.focus(board)
        assertTrue(camera.toScreen(board.topLeft).x >= 48f, "the board starts at ${camera.toScreen(board.topLeft).x}")
    }

    @Test
    fun `framing without a new zoom gets back a lost one`() = runBlocking {
        for (lost in listOf(0f, Float.NaN, Float.POSITIVE_INFINITY)) {
            val camera = camera().apply { viewSize = IntSize(400, 800) }
            camera.focus(board)
            camera.scale = lost
            camera.focus(board)
            camera.assertUsable("from $lost")
            camera.assertShows(board, "from $lost")
        }
    }

    @Test
    fun `a fling that isn't a number leaves the view where it was`() = runBlocking(Frames()) {
        val camera = camera().apply { viewSize = IntSize(400, 800) }
        camera.focus(board)
        camera.fling(Offset(Float.NaN, 0f), exponentialDecay())
        camera.assertUsable("flung")
    }

    @Test
    fun `a gliding view jumps out of a place that isn't one`() {
        val frames = Frames()
        runBlocking(frames) {
            val camera = camera().apply { viewSize = IntSize(400, 800) }
            camera.focus(board)
            camera.reducedMotion = false
            camera.scale = 0f
            camera.focus(board, resetZoom = true)
            camera.assertUsable("framed again")
            camera.assertShows(board, "framed again")
            assertEquals(0, frames.drawn, "glided from nowhere")
            camera.focus(board.translate(Offset(300f, 0f)))
            assertTrue(frames.drawn > 0, "didn't glide")
        }
    }

    @Test
    fun `the view stays usable whatever covers it`() = runBlocking { checkCovers(runs = 2_000, gliding = false) }

    @Test
    fun `a gliding view stays usable whatever covers it`() = runBlocking(Frames()) { checkCovers(runs = 300, gliding = true) }

    private suspend fun checkCovers(runs: Int, gliding: Boolean) {
        val random = Random(1)
        repeat(runs) { run ->
            val camera = camera().apply { reducedMotion = !gliding }
            repeat(20) { step ->
                val where = "run $run step $step"
                when (random.nextInt(5)) {
                    0 -> {
                        camera.viewSize = IntSize(random.nextInt(0, 1_600), random.nextInt(0, 1_200))
                        camera.coveredTop = random.nextInt(0, 400).toFloat()
                        camera.coveredLeft = random.nextInt(0, 200).toFloat()
                        camera.coveredBottom = random.nextInt(0, 1_300).toFloat()
                        val corner = random.nextBoolean()
                        camera.coveredCornerWidth = if (corner) random.nextInt(0, 1_700).toFloat() else 0f
                        camera.coveredCornerHeight = if (corner) random.nextInt(0, 1_300).toFloat() else 0f
                    }
                    1 -> {
                        camera.focus(board, resetZoom = random.nextBoolean(), minSquare = random.nextInt(0, 60).toFloat())
                    }
                    2 -> camera.frame(board, minBoardWidth = random.nextFloat())
                    3 -> camera.transform(
                        Offset(random.nextFloat() * 800, random.nextFloat() * 400),
                        Offset(random.nextFloat() * 100 - 50, random.nextFloat() * 100 - 50),
                        0.5f + random.nextFloat(),
                    )
                    else -> {
                        camera.focus(board, resetZoom = true)
                        if (camera.viewSize.width > 0 && camera.viewSize.height > 0) camera.assertShows(board, where)
                    }
                }
                camera.assertUsable(where)
            }
        }
    }

    @Test
    fun `a gesture that isn't a number is left alone`() = runBlocking {
        val camera = camera().apply { viewSize = IntSize(400, 800) }
        camera.focus(board)
        camera.transform(Offset.Zero, Offset.Zero, Float.NaN)
        camera.assertUsable("zoom")
        camera.transform(Offset.Zero, Offset(Float.POSITIVE_INFINITY, 0f), 1f)
        camera.assertUsable("pan")
    }

    @Test
    fun `framing gets back a view whose zoom was lost`() = runBlocking {
        val camera = camera().apply { viewSize = IntSize(400, 800) }
        camera.focus(board)
        camera.scale = 0f
        camera.transform(Offset(200f, 400f), Offset(10f, 0f), 1f)
        assertTrue(camera.offset.x.isFinite() && camera.offset.y.isFinite(), "offset ${camera.offset}")
        camera.focus(board, resetZoom = true)
        camera.assertUsable("framed again")
        camera.assertShows(board, "framed again")
    }

    /** An area that isn't a number (nothing the app makes today) must not become the camera's place. */
    @Test
    fun `an area that isn't a number doesn't move the view`() = runBlocking {
        val camera = camera().apply { viewSize = IntSize(400, 800) }
        camera.focus(board)
        camera.focus(Rect(Float.NaN, 0f, Float.NaN, 100f), resetZoom = true)
        camera.assertUsable("focus")
        camera.frame(Rect(0f, Float.NaN, 100f, Float.NaN))
        camera.assertUsable("frame")
    }
}
