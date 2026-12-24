package com.andreaserick.multiversechess.bench

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class ModelConfigTest {
    private fun read(vararg models: String) = ModelConfig.readAll("""{"models": [${models.joinToString()}]}""")
    private fun refused(vararg models: String): String = assertFailsWith<IllegalArgumentException> { read(*models) }.message!!

    @Test
    fun `it reads a model with defaults`() {
        val config = read("""{"name": "Opus", "provider": "anthropic", "model": "claude-opus-5-6", "effort": "high"}""").single()
        assertEquals(listOf("Opus", "anthropic", "claude-opus-5-6", "high"), listOf(config.name, config.provider, config.model, config.effort))
        assertEquals(32_000, config.maxTokens)
        assertEquals(null, config.inputPrice)
    }

    @Test
    fun `mistakes are refused, naming the model`() {
        val good = """{"name": "A", "provider": "gemini", "model": "m"}"""
        assertContains(refused(good, good), "A")
        assertContains(refused("""{"name": "B", "provider": "acme", "model": "m"}"""), "B")
        assertContains(refused("""{"name": "C", "provider": "gemini"}"""), "C")
        assertContains(refused("""{"name": "D", "provider": "openai", "model": "m"}"""), "baseUrl")
        assertContains(refused("""{"name": "E", "provider": "gemini", "model": "m", "effort": "high"}"""), "effort")
        assertContains(refused("""{"name": "F", "provider": "gemini", "model": "m", "maxtokens": 5}"""), "maxtokens")
        assertContains(refused("""{"name": "G", "provider": "anthropic", "model": "m", "extra": {}}"""), "extra")
        refused()
        assertFailsWith<IllegalArgumentException> { ModelConfig.readAll("not json") }
    }

    @Test
    fun `a missing key is reported by its name`() {
        val config = read("""{"name": "Gem", "provider": "gemini", "model": "m", "keyEnv": "MY_KEY"}""").single()
        val message = assertFailsWith<IllegalArgumentException> { config.connect { null } }.message!!
        assertContains(message, "Gem")
        assertContains(message, "MY_KEY")
    }

    @Test
    fun `the fingerprint changes with what affects answers, not with prices`() {
        fun fingerprint(rest: String) = read("""{"name": "A", "provider": "gemini", "model": "m" $rest}""").single().fingerprint
        val plain = fingerprint("")
        assertEquals(plain, fingerprint(""", "inputPrice": 1, "outputPrice": 2"""))
        assertNotEquals(plain, fingerprint(""", "maxTokens": 5"""))
        assertNotEquals(plain, fingerprint(""", "extra": {"a": 1}"""))
        assertEquals(fingerprint(""", "extra": {"a": 1, "b": 2}"""), fingerprint(""", "extra": {"b": 2, "a": 1}"""))
    }

    @Test
    fun `a key that can't be sent is refused without showing it`() {
        for (provider in listOf("gemini", "anthropic", "openai")) {
            val config = read("""{"name": "Gem", "provider": "$provider", "model": "m", "keyEnv": "MY_KEY", "baseUrl": "http://localhost"}""").single()
            config.connect { "secret\r\n" }
            for (key in listOf("sec\nret", "secret…")) {
                val message = assertFailsWith<IllegalArgumentException> { config.connect { key } }.message!!
                assertContains(message, "MY_KEY")
                assertEquals(false, "sec" in message, message)
            }
        }
    }
}
