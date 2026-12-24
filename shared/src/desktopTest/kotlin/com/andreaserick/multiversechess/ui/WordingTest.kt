package com.andreaserick.multiversechess.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class WordingTest {
    @Test
    fun `a mouse clicks`() {
        assertEquals("Click a square, then click End turn. Tapestry, taps.", forDevice("Tap a square, then tap End turn. Tapestry, taps."))
    }
}
