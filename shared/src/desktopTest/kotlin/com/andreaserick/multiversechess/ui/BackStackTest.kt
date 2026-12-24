package com.andreaserick.multiversechess.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class BackStackTest {
    @Test
    fun `the newest one that's enabled goes back`() {
        val stack = BackStack()
        val gone = ArrayList<String>()
        var enabled = true
        stack.add({ true }) { gone += "screen" }
        val detail = stack.add({ enabled }) { gone += "detail" }
        assertEquals(true, stack.back())
        enabled = false
        assertEquals(true, stack.back())
        enabled = true
        stack.remove(detail)
        stack.back()
        assertEquals(listOf("detail", "screen", "screen"), gone)
    }

    @Test
    fun `with nowhere to go back to, nothing happens`() {
        val stack = BackStack()
        assertEquals(false, stack.back())
        stack.add({ false }) { error("disabled") }
        assertEquals(false, stack.back())
    }

    @Test
    fun `a mouse clicks`() {
        assertEquals("Click a square, then click End turn. Tapestry, taps.", forDevice("Tap a square, then tap End turn. Tapestry, taps."))
    }
}
