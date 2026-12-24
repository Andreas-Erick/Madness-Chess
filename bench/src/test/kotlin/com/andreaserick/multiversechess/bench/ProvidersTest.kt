package com.andreaserick.multiversechess.bench

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.json.JSONObject

/** Each provider against a local server that answers the way the real one does. */
class ProvidersTest {
    private class Seen(val path: String, val headers: Map<String, String>, val body: String)

    private val seen = CopyOnWriteArrayList<Seen>()
    private val answers = ArrayDeque<Pair<Int, String>>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val headers = exchange.requestHeaders.entries.associate { it.key.lowercase() to it.value.first() }
            seen += Seen(exchange.requestURI.path, headers, exchange.requestBody.readBytes().decodeToString())
            val (code, body) = answers.removeFirst()
            exchange.responseHeaders.add("Content-Type", if (body.startsWith("event:")) "text/event-stream" else "application/json")
            exchange.responseHeaders.add("Retry-After", "0")
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(code, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }

    @AfterTest
    fun stop() = server.stop(0)

    private fun model(provider: String, rest: String = ""): Model = ModelConfig.readAll(
        """{"models": [{"name": "M", "provider": "$provider", "model": "the-model", "keyEnv": "K",
            "baseUrl": "http://127.0.0.1:${server.address.port}" $rest}]}""",
    ).single().connect { if (it == "K") KEY else null }

    private val conversation = listOf(Message(false, "question"), Message(true, "first answer"), Message(false, "again"))

    private fun claude(stop: String, text: String = "TURN: e2e4") = listOf(
        """{"type":"message_start","message":{"id":"m1","type":"message","role":"assistant","model":"the-model","content":[],"stop_reason":null,"stop_sequence":null,"usage":{"input_tokens":11,"output_tokens":1}}}""",
        """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
        """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"$text"}}""",
        """{"type":"content_block_stop","index":0}""",
        """{"type":"message_delta","delta":{"stop_reason":"$stop","stop_sequence":null},"usage":{"output_tokens":7}}""",
        """{"type":"message_stop"}""",
    ).joinToString("") { "event: ${JSONObject(it).getString("type")}\ndata: $it\n\n" }

    private fun gemini(finish: String) = """{"candidates":[{"finishReason":"$finish","content":{"parts":[
        {"text":"TURN: a2a3","thought":true},{"text":"TURN: e2e4"}]}}],
        "usageMetadata":{"promptTokenCount":11,"candidatesTokenCount":3,"thoughtsTokenCount":4}}"""

    private fun openAi(finish: String, content: String = "\"TURN: e2e4\"") =
        """{"choices":[{"finish_reason":"$finish","message":{"content":$content}}],"usage":{"prompt_tokens":11,"completion_tokens":7}}"""

    private fun good(provider: String) = when (provider) {
        "anthropic" -> claude("end_turn")
        "gemini" -> gemini("STOP")
        else -> openAi("stop")
    }

    private fun check(reply: Reply, stop: Stop = Stop.COMPLETE) {
        assertEquals(listOf("TURN: e2e4", 11L, 7L, stop), listOf(reply.text, reply.inputTokens, reply.outputTokens, reply.stop))
    }

    @Test
    fun `claude gets the conversation through its own API`() {
        answers += 200 to claude("end_turn")
        check(model("anthropic", """, "effort": "high", "maxTokens": 500""").ask("rules", conversation))
        val request = seen.single()
        assertEquals("/v1/messages", request.path)
        assertEquals("Bearer $KEY", request.headers["authorization"])
        val body = JSONObject(request.body)
        assertEquals("the-model", body.getString("model"))
        assertContains(body.get("system").toString(), "rules")
        assertEquals(listOf("user", "assistant", "user"), body.getJSONArray("messages").map { (it as JSONObject).getString("role") })
        assertEquals("high", body.getJSONObject("output_config").getString("effort"))
        assertEquals(500, body.getInt("max_tokens"))
        for (absent in listOf("temperature", "thinking", "fallbacks")) assertFalse(body.has(absent), absent)
    }

    @Test
    fun `gemini gets the conversation, and its thoughts aren't its answer`() {
        answers += 200 to gemini("STOP")
        check(model("gemini", """, "extra": {"generationConfig": {"thinkingConfig": {"thinkingLevel": "high"}}}""").ask("rules", conversation))
        val request = seen.single()
        assertEquals("/models/the-model:generateContent", request.path)
        assertEquals(KEY, request.headers["x-goog-api-key"])
        val body = JSONObject(request.body)
        assertContains(body.getJSONObject("systemInstruction").toString(), "rules")
        assertEquals(listOf("user", "model", "user"), body.getJSONArray("contents").map { (it as JSONObject).getString("role") })
        val config = body.getJSONObject("generationConfig")
        assertEquals(32_000, config.getInt("maxOutputTokens"))
        assertEquals("high", config.getJSONObject("thinkingConfig").getString("thinkingLevel"))
    }

    @Test
    fun `other servers get the conversation in the OpenAI format`() {
        answers += 200 to openAi("stop")
        check(model("openai", """, "extra": {"reasoning_effort": "high"}""").ask("rules", conversation))
        val request = seen.single()
        assertEquals("/chat/completions", request.path)
        assertEquals("Bearer $KEY", request.headers["authorization"])
        val body = JSONObject(request.body)
        assertEquals(listOf("system", "user", "assistant", "user"), body.getJSONArray("messages").map { (it as JSONObject).getString("role") })
        assertEquals(32_000, body.getInt("max_tokens"))
        assertEquals("high", body.getString("reasoning_effort"))
    }

    @Test
    fun `a server that wants max_completion_tokens doesn't get max_tokens too`() {
        answers += 200 to openAi("stop")
        model("openai", """, "extra": {"max_completion_tokens": 9}""").ask("rules", conversation)
        val body = JSONObject(seen.single().body)
        assertEquals(9, body.getInt("max_completion_tokens"))
        assertFalse(body.has("max_tokens"))
    }

    @Test
    fun `thinking that a server leaves in the answer is taken out`() {
        answers += 200 to openAi("stop", "\"<think>TURN: a2a3</think>TURN: e2e4\"")
        check(model("openai").ask("rules", conversation))
    }

    @Test
    fun `answers cut off by the limit, and refusals, are told apart`() {
        answers += listOf(200 to claude("max_tokens"), 200 to claude("refusal"))
        val claude = model("anthropic")
        check(claude.ask("rules", conversation), Stop.CUT_OFF)
        check(claude.ask("rules", conversation), Stop.REFUSED)
        answers += listOf(200 to gemini("MAX_TOKENS"), 200 to gemini("SAFETY"), 200 to """{"promptFeedback":{"blockReason":"OTHER"},"usageMetadata":{"promptTokenCount":11}}""")
        val gemini = model("gemini")
        check(gemini.ask("rules", conversation), Stop.CUT_OFF)
        check(gemini.ask("rules", conversation), Stop.REFUSED)
        assertEquals(Stop.REFUSED, gemini.ask("rules", conversation).stop)
        answers += listOf(200 to openAi("length", "null"), 200 to openAi("content_filter", "null"))
        val other = model("openai")
        assertEquals(Stop.CUT_OFF to "", other.ask("rules", conversation).let { it.stop to it.text })
        assertEquals(Stop.REFUSED, other.ask("rules", conversation).stop)
    }

    @Test
    fun `a busy provider is asked again`() {
        for (provider in PROVIDERS) {
            seen.clear()
            answers += listOf(429 to "{}", 503 to "{}", 200 to good(provider))
            check(model(provider).ask("rules", conversation))
            assertEquals(3, seen.size, provider)
        }
    }

    @Test
    fun `it gives up on a provider that stays busy`() {
        repeat(20) { answers += 500 to "{}" }
        for (provider in PROVIDERS) {
            seen.clear()
            assertFailsWith<ModelUnavailable>(provider) { model(provider).ask("rules", conversation) }
            assertEquals(5, seen.size, provider)
        }
    }

    @Test
    fun `a refused key isn't tried again, and is never shown`() {
        for (provider in PROVIDERS) {
            seen.clear()
            answers += 401 to """{"type":"error","error":{"type":"authentication_error","message":"Bad key $KEY"}}"""
            val error = assertFailsWith<ModelUnavailable>(provider) { model(provider).ask("rules", conversation) }
            assertEquals(1, seen.size, provider)
            assertContains(error.message!!, "401")
            assertContains(error.message!!, "Bad key")
            var cause: Throwable? = error
            while (cause != null) {
                assertFalse(KEY in cause.toString(), provider)
                cause = cause.cause
            }
        }
    }

    @Test
    fun `an answer that makes no sense, or no answer, isn't the model's fault`() {
        for (provider in listOf("gemini", "openai")) for (body in listOf("<html>", "{}")) {
            answers += 200 to body
            assertFailsWith<ModelUnavailable>("$provider $body") { model(provider).ask("rules", conversation) }
        }
        server.stop(0)
        assertTrue(assertFailsWith<ModelUnavailable> { Http.post("http://127.0.0.1:${server.address.port}/", emptyMap(), JSONObject(), null, firstWaitMillis = 1) }.message!!.isNotBlank())
    }

    @Test
    fun `claude's usual key is never shown either`() {
        val config = """{"models": [{"name": "M", "provider": "anthropic", "model": "m", "baseUrl": "http://127.0.0.1:${server.address.port}"}]}"""
        val claude = ModelConfig.readAll(config).single().connect { if (it == "ANTHROPIC_API_KEY") KEY else null }
        answers += 401 to """{"type":"error","error":{"type":"authentication_error","message":"Bad key $KEY"}}"""
        val message = assertFailsWith<ModelUnavailable> { claude.ask("rules", conversation) }.message!!
        assertContains(message, "Bad key")
        assertFalse(KEY in message, message)
    }

    @Test
    fun `it doesn't ask for HTTP 2, which some local servers never answer`() {
        answers += 200 to openAi("stop")
        model("openai").ask("rules", conversation)
        assertFalse("upgrade" in seen.single().headers, seen.single().headers.toString())
    }

    @Test
    fun `a failure inside a successful answer isn't the model's fault`() {
        val failures = listOf(
            "openai" to openAi("error", "\"\""),
            "openai" to """{"choices":[{"finish_reason":"stop","error":{"message":"upstream"},"message":{"content":""}}]}""",
            "gemini" to """{"candidates":[{"finishReason":"OTHER"}]}""",
        )
        for ((provider, body) in failures) {
            answers += 200 to body
            assertFailsWith<ModelUnavailable>(body) { model(provider).ask("rules", conversation) }
        }
    }

    @Test
    fun `a question that takes too long isn't sent, and paid for, again`() {
        val slow = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var requests = 0
        slow.createContext("/") { requests++ }
        slow.start()
        val error = assertFailsWith<ModelUnavailable> {
            Http.post("http://127.0.0.1:${slow.address.port}/", emptyMap(), JSONObject(), null, firstWaitMillis = 1, timeout = Duration.ofMillis(300))
        }
        slow.stop(0)
        assertEquals(1, requests)
        assertContains(error.message!!, "maxTokens")
    }

    private companion object {
        const val KEY = "sk-very-secret-key"
        val PROVIDERS = listOf("anthropic", "gemini", "openai")
    }
}
