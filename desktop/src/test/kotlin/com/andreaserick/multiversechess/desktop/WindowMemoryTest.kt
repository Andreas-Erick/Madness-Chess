package com.andreaserick.multiversechess.desktop

import com.andreaserick.multiversechess.DesktopPlatform
import java.awt.Rectangle
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.jupiter.api.io.TempDir

class WindowMemoryTest {
    @TempDir
    lateinit var dir: File
    private val screen = Rectangle(0, 0, 1920, 1040)
    private val left = Rectangle(-1920, 0, 1920, 1040)

    private fun memory() = WindowMemory(DesktopPlatform(dir, "").values("window"))

    private fun reopened(bounds: Rectangle, vararg screens: Rectangle): Rectangle {
        memory().save(Placement(bounds, maximized = false))
        return memory().load(screens.toList()).bounds
    }

    @Test
    fun `the first time, it's in the middle of the main screen`() {
        assertEquals(Placement(Rectangle(320, 120, 1280, 800), maximized = false), memory().load(listOf(screen, left)))
    }

    @Test
    fun `it opens as it was left`() {
        val left = Placement(Rectangle(-1500, 40, 900, 700), maximized = true)
        memory().save(left)
        assertEquals(left, memory().load(listOf(screen, this.left)))
    }

    @Test
    fun `partly off the edge is fine, as long as it can be grabbed`() {
        assertEquals(Rectangle(-400, 300, 900, 700), reopened(Rectangle(-400, 300, 900, 700), screen))
        // Its title bar is above the screen, or only a sliver of it shows.
        assertEquals(Rectangle(510, 170, 900, 700), reopened(Rectangle(300, -200, 900, 700), screen))
        assertEquals(Rectangle(510, 170, 900, 700), reopened(Rectangle(1900, 300, 900, 700), screen))
    }

    @Test
    fun `on a screen that's gone, it moves to the first one`() {
        assertEquals(Rectangle(510, 170, 900, 700), reopened(Rectangle(-1500, 40, 900, 700), screen))
        assertEquals(Rectangle(510, 170, 900, 700), reopened(Rectangle(-32000, -32000, 900, 700), screen))
    }

    @Test
    fun `larger than the screen, it's made to fit`() {
        assertEquals(Rectangle(0, 0, 1366, 728), reopened(Rectangle(100, 50, 1800, 1000), Rectangle(0, 0, 1366, 728)))
    }

    @Test
    fun `the first time on a small screen, it fills it`() {
        assertEquals(Rectangle(0, 0, 1024, 728), memory().load(listOf(Rectangle(0, 0, 1024, 728))).bounds)
    }
}
