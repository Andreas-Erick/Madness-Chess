package com.andreaserick.multiversechess.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.SystemFont
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

internal actual fun gameFont(name: String, weight: FontWeight, settings: FontVariation.Settings): Font =
    androidx.compose.ui.text.platform.Font("font/$name.ttf", weight, FontStyle.Normal, settings)

/** Windows' usual font for symbols: with its default font, pawns come out as purple emoji. */
@OptIn(ExperimentalTextApi::class)
internal actual val PieceFont: FontFamily? = FontFamily(SystemFont("Segoe UI Symbol"))

@Composable
internal actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) = Unit

@Composable
internal actual fun rememberReducedMotion(): Boolean = false

@Composable
internal actual fun rememberLocalNetworkAccess(): (action: () -> Unit) -> Unit = { it() }

@Composable
internal actual fun rememberShare(): ((title: String, text: String) -> Unit)? = null

@Composable
internal actual fun rememberCopy(): (text: String) -> Unit = { text ->
    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
}
