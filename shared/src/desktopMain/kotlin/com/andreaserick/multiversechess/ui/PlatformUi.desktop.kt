package com.andreaserick.multiversechess.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.SystemFont
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.sun.jna.Native
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import java.awt.Toolkit
import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.StringSelection

internal actual val OnComputer: Boolean = true

/**
 * Compose keeps the fonts it has loaded by their identity, and a resource's is only its name: every
 * width of the title's letters would come out as the first one. So the settings are part of it here.
 */
internal actual fun gameFont(name: String, weight: FontWeight, settings: FontVariation.Settings): Font {
    val axes = settings.settings.joinToString { "${it.axisName}=${it.toVariationValue(null)}" }
    return androidx.compose.ui.text.platform.Font("$name $axes", fontFile(name), weight, FontStyle.Normal, settings)
}

private val fontFiles = HashMap<String, ByteArray>()

private fun fontFile(name: String): ByteArray = synchronized(fontFiles) {
    fontFiles.getOrPut(name) {
        val file = checkNotNull(FontFamily::class.java.classLoader.getResourceAsStream("font/$name.ttf")) { "No typeface called $name" }
        file.use { it.readBytes() }
    }
}

/** Windows' usual font for symbols: in the default font, pawns come out as purple emoji. */
@OptIn(ExperimentalTextApi::class)
internal actual val PieceFont: FontFamily? = FontFamily(SystemFont("Segoe UI Symbol"))

/** Esc goes back. Dialogs and menus listen in the same place, so the newest of them all goes first. */
@Composable
internal actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) =
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), isBackEnabled = enabled, onBackCompleted = onBack)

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
internal actual fun rememberCopy(): (text: String) -> Boolean = { Toolkit.getDefaultToolkit().systemClipboard.copy(it) }

/** Windows lets one program at a time use the clipboard, usually for a moment. */
internal fun Clipboard.copy(text: String): Boolean {
    repeat(5) {
        try {
            setContents(StringSelection(text), null)
            return true
        } catch (_: IllegalStateException) {
            Thread.sleep(20)
        }
    }
    return false
}
