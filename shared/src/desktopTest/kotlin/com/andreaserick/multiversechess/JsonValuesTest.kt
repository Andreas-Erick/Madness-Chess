package com.andreaserick.multiversechess

import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

class JsonValuesTest {
    @TempDir
    lateinit var dir: File
    private val file get() = File(dir, "settings/progress.json")

    @Test
    fun `settings are there after reopening`() {
        JsonValues(file).edit {
            put("name", "Zoë \"Z\"")
            put("count", 3)
            put("on", true)
            put("solved", setOf("a", "b"))
        }
        JsonValues(file).edit { put("other", "x"); put("count", null) }
        val values = JsonValues(file)
        assertEquals("Zoë \"Z\"", values.getString("name"))
        assertEquals(true, values.getBoolean("on", false))
        assertEquals(setOf("a", "b"), values.getStringSet("solved"))
        assertEquals("x", values.getString("other"))
        assertEquals(false, "count" in values)
        assertEquals(7, values.getInt("count", 7))
        assertContentEquals(arrayOf("progress.json"), file.parentFile.list())
    }

    @Test
    fun `a setting of another type reads as if it weren't there`() {
        val values = JsonValues(file)
        values.edit { put("text", "x"); put("number", 1) }
        assertEquals(5, values.getInt("text", 5))
        assertEquals(true, values.getBoolean("text", true))
        assertEquals(emptySet(), values.getStringSet("text"))
        assertNull(values.getString("number"))
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `settings another program is reading are waited for, not lost`() {
        JsonValues(file).edit { put("name", "Tester") }
        val scanner = FileChannel.open(file.toPath(), StandardOpenOption.READ, StandardOpenOption.WRITE)
        scanner.lock()
        val letsGo = thread { Thread.sleep(300); scanner.close() }
        assertEquals("Tester", JsonValues(file).getString("name"))
        letsGo.join()
    }

    @Test
    fun `a damaged file gives the defaults, and is kept aside`() {
        file.parentFile.mkdirs()
        file.writeText("""{"name":"Tes""")
        val values = JsonValues(file)
        assertNull(values.getString("name"))
        assertEquals("""{"name":"Tes""", File(dir, "settings/progress.json.damaged").readText())
        values.edit { put("name", "New") }
        assertEquals("New", JsonValues(file).getString("name"))
    }
}
