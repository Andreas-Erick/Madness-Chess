package com.andreaserick.multiversechess.desktop

import com.andreaserick.multiversechess.KeyValues
import java.awt.Dimension
import java.awt.Rectangle

/** Where the window is; [bounds] is where it goes back to from being [maximized]. */
data class Placement(val bounds: Rectangle, val maximized: Boolean)

/** Remembers in [values] where the window was, for the next time the app is opened. */
class WindowMemory(private val values: KeyValues) {
    /** Where to open the window, on one of the [screens] (what the taskbar leaves of each), the main one first. */
    fun load(screens: List<Rectangle>): Placement {
        val size = Dimension(values.getInt(WIDTH, FIRST_SIZE.width), values.getInt(HEIGHT, FIRST_SIZE.height))
        val saved = if (X in values && Y in values) Rectangle(values.getInt(X, 0), values.getInt(Y, 0), size.width, size.height) else null
        val screen = screens.firstOrNull { saved != null && canBeGrabbed(saved, it) }
        val bounds = if (saved != null && screen != null) fit(saved, screen) else centre(size, screens.first())
        return Placement(bounds, values.getBoolean(MAXIMIZED, false))
    }

    fun save(placement: Placement) = values.edit {
        put(X, placement.bounds.x)
        put(Y, placement.bounds.y)
        put(WIDTH, placement.bounds.width)
        put(HEIGHT, placement.bounds.height)
        put(MAXIMIZED, placement.maximized)
    }

    /** Whether enough of the window's title bar is on [screen] to drag it by. */
    private fun canBeGrabbed(window: Rectangle, screen: Rectangle): Boolean {
        val titleBar = Rectangle(window.x, window.y, window.width, TITLE_BAR).intersection(screen)
        return titleBar.width >= GRIP && titleBar.height >= TITLE_BAR / 2
    }

    private fun fit(window: Rectangle, screen: Rectangle): Rectangle =
        if (window.width <= screen.width && window.height <= screen.height) window else centre(window.size, screen)

    private fun centre(size: Dimension, screen: Rectangle): Rectangle {
        val width = minOf(size.width, screen.width)
        val height = minOf(size.height, screen.height)
        return Rectangle(screen.x + (screen.width - width) / 2, screen.y + (screen.height - height) / 2, width, height)
    }

    private companion object {
        val FIRST_SIZE = Dimension(1280, 800)
        const val TITLE_BAR = 30
        const val GRIP = 100
        const val X = "x"
        const val Y = "y"
        const val WIDTH = "width"
        const val HEIGHT = "height"
        const val MAXIMIZED = "maximized"
    }
}
