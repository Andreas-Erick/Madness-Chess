package com.andreaserick.multiversechess.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppearanceTest {
    @AfterTest
    fun reset() {
        Palette.dark = false
    }

    @Test
    fun `the player's choice wins over the device's`() {
        for (device in listOf(true, false)) {
            assertEquals(device, Appearance.SYSTEM.isDark(device))
            assertEquals(false, Appearance.LIGHT.isDark(device))
            assertEquals(true, Appearance.DARK.isDark(device))
        }
    }

    /** WCAG's contrast between two opaque colours, 1 to 21. */
    private fun contrast(a: Color, b: Color): Float {
        val (dim, bright) = listOf(a.luminance(), b.luminance()).sorted()
        return (bright + 0.05f) / (dim + 0.05f)
    }

    @Test
    fun `text can be read in every look`() {
        for (dark in listOf(false, true)) for (heat in listOf(0f, 1f)) {
            Palette.dark = dark
            Palette.at(heat) {
                val pairs = mapOf(
                    "ink on card" to (Palette.ink to Palette.card),
                    "ink on background" to (Palette.ink to Palette.background),
                    "soft ink on card" to (Palette.inkSoft to Palette.card),
                    "soft ink on background" to (Palette.inkSoft to Palette.background),
                    "soft ink on the wallpaper's squares" to (Palette.inkSoft to Palette.floorBand.compositeOver(Palette.floorCheck)),
                    "button" to (Palette.onAccent to Palette.accent),
                    "check" to (Palette.onThreat to Palette.threat),
                    "half" to (Palette.onTravelArrow to Palette.travelArrow),
                    "Inferno news" to (Palette.infernoText to Palette.card),
                    "Quantum news" to (Palette.travelArrow to Palette.card),
                )
                for ((name, colours) in pairs) {
                    val found = contrast(colours.first, colours.second)
                    assertTrue(found >= 4.5f, "$name is $found with dark=$dark, heat=$heat")
                }
            }
        }
    }
}
