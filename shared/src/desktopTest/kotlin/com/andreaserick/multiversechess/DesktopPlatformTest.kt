package com.andreaserick.multiversechess

import java.io.File
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

class DesktopPlatformTest {
    @TempDir
    lateinit var dir: File
    private val platform by lazy { DesktopPlatform(dir, relayUrl = "") }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `a key is sealed for this Windows user, and can be opened again`() {
        val sealed = platform.seal("secret-key-ü")
        assertFalse("secret" in sealed)
        assertFalse("secret" in String(Base64.getDecoder().decode(sealed), Charsets.ISO_8859_1))
        assertEquals("secret-key-ü", DesktopPlatform(dir, "").open(sealed))
        assertEquals("", platform.seal(""))
    }

    @Test
    fun `what can't be opened reads as empty`() {
        for (damaged in listOf("", "not base64!", "AAAA")) assertEquals("", platform.open(damaged))
    }

    @Test
    fun `the same settings are the same wherever they're asked for`() {
        platform.values("progress").edit { put("a", "1") }
        val other = platform.values("progress")
        platform.values("progress").edit { put("b", "2") }
        other.edit { put("c", "3") }
        val found = DesktopPlatform(dir, "").values("progress")
        assertEquals(listOf("1", "2", "3"), listOf("a", "b", "c").map(found::getString))
    }
}
