package com.andreaserick.multiversechess.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import java.awt.Component
import java.awt.Container
import java.awt.event.KeyEvent as AwtKeyEvent
import java.awt.event.MouseEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS

/** On Windows only: a build machine with Linux has no screen to open a window on. */
@EnabledOnOs(OS.WINDOWS)
class WindowInputTest {
    private fun onMain(action: suspend () -> Unit) = runBlocking { withContext(Dispatchers.Main) { action() } }

    @Test
    fun `Esc goes back one step at a time, dialogs first`() = onMain {
        var rules by mutableStateOf(false)
        var detail by mutableStateOf(true)
        var left = 0
        // A real window, as that's what hears Esc, but off the screen and without taking the focus.
        val window = ComposeWindow()
        try {
            window.focusableWindowState = false
            window.setBounds(-9_000, -9_000, 600, 600)
            window.setContent {
                BackHandler { left++ }
                BackHandler(enabled = detail) { detail = false }
                if (rules) AlertDialog(onDismissRequest = { rules = false }, confirmButton = {}, title = { Text("How to play") })
            }
            window.isVisible = true
            delay(300)
            rules = true
            delay(300)
            window.press(AwtKeyEvent.VK_ESCAPE)
            assertEquals(Triple(false, true, 0), Triple(rules, detail, left))
            window.press(AwtKeyEvent.VK_ESCAPE)
            assertEquals(Triple(false, false, 0), Triple(rules, detail, left))
            window.press(AwtKeyEvent.VK_ESCAPE)
            assertEquals(Triple(false, false, 1), Triple(rules, detail, left))
        } finally {
            window.dispose()
        }
    }

    private suspend fun ComposeWindow.press(key: Int) {
        val target = listener(this)!!
        for (type in listOf(AwtKeyEvent.KEY_PRESSED, AwtKeyEvent.KEY_RELEASED)) {
            target.dispatchEvent(AwtKeyEvent(target, type, System.currentTimeMillis(), 0, key, AwtKeyEvent.CHAR_UNDEFINED))
        }
        delay(300)
    }

    private fun listener(component: Component): Component? =
        (component as? Container)?.components?.firstNotNullOfOrNull(::listener) ?: component.takeIf { it.keyListeners.isNotEmpty() }

    @Test
    fun `buttons show the focus with the keyboard, not with the mouse`() = onMain {
        var shown = false
        val window = ComposeWindow()
        try {
            window.focusableWindowState = false
            window.setBounds(-9_000, -9_000, 600, 600)
            window.setContent {
                val interaction = remember { MutableInteractionSource() }
                shown = interaction.showsFocusAsState().value
                Button({}, Modifier.fillMaxSize(), interactionSource = interaction) {}
            }
            window.isVisible = true
            delay(300)
            val target = listener(window)!!
            for ((type, held) in listOf(MouseEvent.MOUSE_PRESSED to MouseEvent.BUTTON1_DOWN_MASK, MouseEvent.MOUSE_RELEASED to 0)) {
                target.dispatchEvent(MouseEvent(target, type, System.currentTimeMillis(), held, 200, 200, 1, false, MouseEvent.BUTTON1))
            }
            delay(200)
            assertEquals(false, shown)
            window.press(AwtKeyEvent.VK_TAB)
            assertEquals(true, shown)
        } finally {
            window.dispose()
        }
    }
}
