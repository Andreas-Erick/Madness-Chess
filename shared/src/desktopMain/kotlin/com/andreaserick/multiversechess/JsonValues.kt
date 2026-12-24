package com.andreaserick.multiversechess

import java.io.File
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Settings kept in a JSON [file], written anew at each change. */
internal class JsonValues(private val file: File) : KeyValues {
    private val json = load()

    private fun load(): JSONObject {
        if (!file.exists()) return JSONObject()
        return try {
            JSONObject(file.readText())
        } catch (e: JSONException) {
            AppLog.warn("storage", "settings_damaged", context = mapOf("file" to file.name), cause = e)
            Files.move(file.toPath(), File(file.path + ".damaged").toPath(), StandardCopyOption.REPLACE_EXISTING)
            JSONObject()
        }
    }

    // org.json turns values into other types when asked for them, so each is checked first.
    @Synchronized
    private fun find(key: String): Any? = json.opt(key)

    override fun getString(key: String): String? = find(key) as? String
    override fun getInt(key: String, default: Int): Int = find(key) as? Int ?: default
    override fun getBoolean(key: String, default: Boolean): Boolean = find(key) as? Boolean ?: default
    override fun getStringSet(key: String): Set<String> = (find(key) as? JSONArray)?.filterIsInstance<String>()?.toSet().orEmpty()
    override fun contains(key: String): Boolean = find(key) != null

    @Synchronized
    override fun edit(change: MutableMap<String, Any?>.() -> Unit) {
        for ((key, value) in buildMap(change)) {
            when (value) {
                null -> json.remove(key)
                is String, is Int, is Boolean -> json.put(key, value)
                is Set<*> -> json.put(key, JSONArray(value))
                else -> throw IllegalArgumentException("A setting can't be a ${value.javaClass.simpleName}")
            }
        }
        // As on Android, a setting that can't be written still counts until the app is closed.
        runCatching { replace(file, json.toString(2)) }
            .onFailure { AppLog.warn("storage", "save_settings_failed", context = mapOf("file" to file.name), cause = it) }
    }
}

/** Writes [text] to [file] so that the old text is there until the new one is complete. */
internal fun replace(file: File, text: String) {
    file.absoluteFile.parentFile.mkdirs()
    val temporary = File(file.path + ".tmp")
    temporary.writeText(text)
    var attempt = 1
    while (true) {
        try {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            return
        } catch (e: FileSystemException) {
            // Another program that has the file open, such as a virus scanner, is in the way.
            if (attempt++ == 5) throw e
            Thread.sleep(50)
        }
    }
}
