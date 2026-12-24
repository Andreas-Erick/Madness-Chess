package com.andreaserick.multiversechess.ui

/** What going back does now: each part of the game on screen adds itself, and the newest enabled one goes first. */
class BackStack {
    class Entry internal constructor(internal val enabled: () -> Boolean, internal val onBack: () -> Unit)

    private val entries = ArrayList<Entry>()

    fun add(enabled: () -> Boolean, onBack: () -> Unit): Entry = Entry(enabled, onBack).also { entries += it }

    fun remove(entry: Entry) {
        entries -= entry
    }

    /** Goes back; false if there's nowhere to go back to. */
    fun back(): Boolean {
        val entry = entries.lastOrNull { it.enabled() } ?: return false
        entry.onBack()
        return true
    }
}
