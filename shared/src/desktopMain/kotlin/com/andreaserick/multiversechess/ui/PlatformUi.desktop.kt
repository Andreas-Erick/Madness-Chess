package com.andreaserick.multiversechess.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.SystemFont
import com.sun.jna.Native
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

internal actual val OnComputer: Boolean = true

internal actual fun gameFont(name: String, weight: FontWeight, settings: FontVariation.Settings): Font =
    androidx.compose.ui.text.platform.Font("font/$name.ttf", weight, FontStyle.Normal, settings)

/** Windows' usual font for symbols: in the default font, pawns come out as purple emoji. */
@OptIn(ExperimentalTextApi::class)
internal actual val PieceFont: FontFamily? = FontFamily(SystemFont("Segoe UI Symbol"))

/** Where the game's screens say what Back does; the window goes back when Esc is pressed. */
val LocalBackStack = staticCompositionLocalOf { BackStack() }

@Composable
internal actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) {
    val stack = LocalBackStack.current
    val isEnabled by rememberUpdatedState(enabled)
    val goBack by rememberUpdatedState(onBack)
    DisposableEffect(stack) {
        val entry = stack.add({ isEnabled }) { goBack() }
        onDispose { stack.remove(entry) }
    }
}

/** Follows "Animation effects" in Windows' accessibility settings, looked at again whenever the player returns to the window. */
@Composable
internal actual fun rememberReducedMotion(): Boolean {
    val focused = LocalWindowInfo.current.isWindowFocused
    return remember(focused) { animationsOff() }
}

private interface SystemParameters : StdCallLibrary {
    fun SystemParametersInfo(action: Int, param: Int, value: IntByReference, flags: Int): Boolean
}

private const val SPI_GETCLIENTAREAANIMATION = 0x1042

private val systemParameters by lazy { Native.load("user32", SystemParameters::class.java, W32APIOptions.DEFAULT_OPTIONS) }

/** Whether Windows' animations are switched off; false where that can't be told. */
internal fun animationsOff(): Boolean = try {
    val on = IntByReference(1)
    systemParameters.SystemParametersInfo(SPI_GETCLIENTAREAANIMATION, 0, on, 0) && on.value == 0
} catch (_: UnsatisfiedLinkError) {
    false
}

@Composable
internal actual fun rememberLocalNetworkAccess(): (action: () -> Unit) -> Unit = { it() }

@Composable
internal actual fun rememberShare(): ((title: String, text: String) -> Unit)? = null

@Composable
internal actual fun rememberCopy(): (text: String) -> Unit = { text ->
    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
}
