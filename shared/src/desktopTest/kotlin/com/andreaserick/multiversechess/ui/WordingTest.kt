package com.andreaserick.multiversechess.ui

import com.andreaserick.multiversechess.engine.GameMode
import com.andreaserick.multiversechess.engine.Mode
import kotlin.test.Test
import kotlin.test.assertEquals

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
        assertEquals("the Inferno, Quantum and Possession", namesInSentence(Mode.entries.toSet()))
    }

    @Test
    fun `the player is told which modes the game server doesn't know`() {
        assertEquals("The game server doesn't know Quantum yet. Switch it off to play a friend.", unknownToServer(setOf(Mode.QUANTUM)))
        assertEquals("The game server doesn't know Quantum and Possession yet. Switch them off to play a friend.", unknownToServer(setOf(Mode.QUANTUM, Mode.POSSESSION)))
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
    fun `every level of madness has a name of its own`() {
        assertEquals(listOf("Strange", "Unhinged", "Raving mad", "Possessed"), (1..GameMode.MAX_MADNESS).map(::madnessName))
    }
}
