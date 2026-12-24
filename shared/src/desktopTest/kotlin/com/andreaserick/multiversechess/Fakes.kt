package com.andreaserick.multiversechess

import com.andreaserick.multiversechess.ai.DeviceModelRunner
import java.io.File

/** A device that keeps its files in [filesDir] and everything else in memory. */
internal class FakePlatform(override val filesDir: File, override val relayUrl: String = "") : Platform {
    val stored = HashMap<String, MutableMap<String, Any?>>()

    override fun values(name: String): KeyValues = FakeValues(stored.getOrPut(name) { HashMap() })
    override fun seal(text: String): String = if (text.isEmpty()) "" else text.reversed()
    override fun open(sealed: String): String = sealed.reversed()
    override val deviceModels: DeviceModelRunner? = null
}

private class FakeValues(private val map: MutableMap<String, Any?>) : KeyValues {
    override fun getString(key: String): String? = map[key] as? String
    override fun getInt(key: String, default: Int): Int = map[key] as? Int ?: default
    override fun getBoolean(key: String, default: Boolean): Boolean = map[key] as? Boolean ?: default
    override fun getStringSet(key: String): Set<String> = (map[key] as? Set<*>)?.filterIsInstance<String>()?.toSet().orEmpty()
    override fun contains(key: String): Boolean = key in map
    override fun edit(change: MutableMap<String, Any?>.() -> Unit) {
        for ((key, value) in buildMap(change)) if (value == null) map.remove(key) else map[key] = value
    }
}
