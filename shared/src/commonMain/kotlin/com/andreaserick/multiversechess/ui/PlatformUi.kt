package com.andreaserick.multiversechess.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/** Whether this is a computer, with a mouse and keyboard, rather than a phone or tablet. */
internal expect val OnComputer: Boolean

private val TAP = Regex("\\b[Tt]ap\\b")

/** [text], written for a touch screen, as it reads on this device: with a mouse one clicks. */
internal fun forDevice(text: String): String =
    if (OnComputer) TAP.replace(text) { if (it.value == "Tap") "Click" else "click" } else text

/** The game's typeface called [name] (in src/commonFonts), with its variable axes at [settings]. */
internal expect fun gameFont(name: String, weight: FontWeight, settings: FontVariation.Settings): Font

/** Where the chess symbols come from; null for the system's usual font. */
internal expect val PieceFont: FontFamily?

/** Calls [onBack] when the player goes back, while this is on screen and [enabled]; the newest one goes first. */
@Composable
internal expect fun BackHandler(enabled: Boolean = true, onBack: () -> Unit)

/** Whether the player has switched animations off on this device; follows the setting while the app runs. */
@Composable
internal expect fun rememberReducedMotion(): Boolean

/** Runs an action that reaches devices on the local network, asking for permission first where that's needed. */
@Composable
internal expect fun rememberLocalNetworkAccess(): (action: () -> Unit) -> Unit

/** Offers a text to send with another app, or null where there's no such thing. */
@Composable
internal expect fun rememberShare(): ((title: String, text: String) -> Unit)?

/** Copies a text to the clipboard, and tells whether that worked: on a PC, another program can be using it. */
@Composable
internal expect fun rememberCopy(): (text: String) -> Boolean
