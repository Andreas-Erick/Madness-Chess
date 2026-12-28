package com.andreaserick.multiversechess.ui

import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.andreaserick.multiversechess.engine.GameMode
import com.andreaserick.multiversechess.engine.Mode
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test

class WordingTest {
    @Test
    fun `a mouse clicks`() {
        assertEquals("Click a square, then click End turn. Tapestry, taps.", forDevice("Tap a square, then tap End turn. Tapestry, taps."))
    }

    @Test
    fun `modes are listed as in a sentence`() {
        assertEquals("", namesInSentence(emptySet()))
        assertEquals("the Inferno", namesInSentence(setOf(Mode.INFERNO)))
        assertEquals("Quantum and Possession", namesInSentence(setOf(Mode.POSSESSION, Mode.QUANTUM)))
        assertEquals("the Inferno, Quantum and Possession", namesInSentence(setOf(Mode.INFERNO, Mode.QUANTUM, Mode.POSSESSION)))
        assertEquals("the Inferno, Quantum, Possession, Looking Glass, the Crumbling, Treachery, Paradox and Amnesia", namesInSentence(Mode.entries.toSet()))
    }

    @Test
    fun `the player is told which modes the game server doesn't know`() {
        assertEquals("The game server doesn't know Quantum yet. Switch it off to play a friend.", unknownToServer(setOf(Mode.QUANTUM)))
        assertEquals("The game server doesn't know Quantum and Possession yet. Switch them off to play a friend.", unknownToServer(setOf(Mode.QUANTUM, Mode.POSSESSION)))
    }

    @Test
    fun `a friend is only asked for the latest version if a mode needs it`() {
        assertEquals(null, friendNeeds(setOf(Mode.INFERNO, Mode.QUANTUM)))
        assertEquals("For Looking Glass, your friend needs the latest version of the app.", friendNeeds(setOf(Mode.QUANTUM, Mode.LOOKING_GLASS)))
        assertEquals("For Possession, Looking Glass, the Crumbling, Treachery, Paradox and Amnesia, your friend needs the latest version of the app.", friendNeeds(Mode.entries.toSet()))
    }

    @Test
    fun `forgetting an online game says what becomes of it`() {
        val menu = "You won't be able to come back to it, and Maria won't be told. To end it properly, continue the game and resign from ⋮ instead."
        assertEquals(menu, forgetOnlineText("Maria", replaced = false))
        assertEquals(
            "Only one online game is kept at a time. " + menu.replace("continue the game", "continue it from the menu"),
            forgetOnlineText("Maria", replaced = true),
        )
        val unjoined = "Nobody has joined it yet. You won't be able to come back to it, so don't send its link."
        assertEquals(unjoined, forgetOnlineText(null, replaced = false))
        assertEquals("Only one online game is kept at a time. $unjoined", forgetOnlineText(null, replaced = true))
    }

    @Test
    fun `from level 4 the queen isn't herself`() {
        assertEquals("Time travel, parallel worlds,\nand a queen who's losing it.", tagline(3))
        assertEquals("Time travel, parallel worlds,\nand a queen who isn't herself.", tagline(4))
        assertEquals("Time travel, parallel worlds,\nand a queen who isn't herself.", tagline(5))
        assertEquals("Time travel, parallel worlds,\nand a queen who hasn't arrived yet.", tagline(6))
        assertEquals("Time travel, parallel worlds,\nand a queen who's on the other side.", tagline(7))
        assertEquals("Time travel, parallel worlds,\nand a queen who never was.", tagline(8))
        assertEquals("Time travel, parallel worlds,\nand a queen. What queen?", tagline(9))
    }

    @Test
    fun `the title's letters come in different widths`() {
        val measurer = TextMeasurer(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)
        val widths = listOf(50, 100, 150).map { measurer.measure("M", TextStyle(fontFamily = titleLetter(it), fontSize = 100.sp)).size.width }
        assertTrue(widths[0] * 1.3 < widths[1] && widths[1] * 1.2 < widths[2], "$widths")
    }

    @Test
    fun `every level of madness has a name of its own`() {
        assertEquals(listOf("Strange", "Unhinged", "Raving mad", "Possessed", "Crumbling", "Paradoxical", "Beside yourself", "Nobody home", "Forgotten"), (1..GameMode.MAX_MADNESS).map(::madnessName))
    }
}
