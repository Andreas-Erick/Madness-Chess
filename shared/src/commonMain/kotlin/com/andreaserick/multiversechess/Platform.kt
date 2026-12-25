package com.andreaserick.multiversechess

import com.andreaserick.multiversechess.ai.DeviceModelRunner
import java.io.File

/** What the game needs from the device it runs on, besides what its screens need (see ui/PlatformUi.kt). */
interface Platform {
    /** Where saved games and puzzles are kept. */
    val filesDir: File

    /** The relay for online games, or empty to leave out online play. */
    val relayUrl: String

    /** The settings kept under [name]. */
    fun values(name: String): KeyValues

    /** [text] encrypted so that only this device, or this user of it, can [open] it. Empty stays empty. */
    fun seal(text: String): String

    /** The text [sealed] by [seal], or empty if it can't be opened (e.g. restored onto another device). */
    fun open(sealed: String): String

    /** Runs language models inside the app, or null where it can't. */
    val deviceModels: DeviceModelRunner?
}

/** Writes [text] to [file] so that the old text is there until the new one is complete, even if the power goes. */
internal expect fun replace(file: File, text: String)

/** A small set of settings that stays on the device. */
interface KeyValues {
    fun getString(key: String): String?
    fun getInt(key: String, default: Int): Int
    fun getBoolean(key: String, default: Boolean): Boolean
    fun getStringSet(key: String): Set<String>
    operator fun contains(key: String): Boolean

    /** Sets the strings, numbers, booleans and sets of strings put in the map; null removes a setting. */
    fun edit(change: MutableMap<String, Any?>.() -> Unit)
}
