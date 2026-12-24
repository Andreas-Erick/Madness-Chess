package com.andreaserick.multiversechess.bench

import org.json.JSONArray
import org.json.JSONObject

/** Google's Gemini models, through the Gemini API. */
internal class GeminiModel(private val config: ModelConfig, private val key: String) : Model {
    private val url = "${config.baseUrl ?: "https://generativelanguage.googleapis.com/v1beta"}/models/${config.model}:generateContent"

    override fun ask(system: String, messages: List<Message>): Reply {
        val contents = messages.map { JSONObject().put("role", if (it.fromModel) "model" else "user").put("parts", parts(it.text)) }
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", parts(system)))
            .put("contents", JSONArray(contents))
            .put("generationConfig", JSONObject().put("maxOutputTokens", config.maxTokens))
        config.extra?.let { body.merge(it) }
        val answer = Http.post(url, mapOf("x-goog-api-key" to key), body, key)

        val candidate = answer.optJSONArray("candidates")?.optJSONObject(0)
        if (candidate == null && answer.optJSONObject("promptFeedback")?.has("blockReason") != true) {
            throw Http.unavailable("Gemini gave no answer: $answer", key)
        }
        val usage = answer.optJSONObject("usageMetadata") ?: JSONObject()
        // Thoughts come as parts of their own, and aren't the answer.
        val text = candidate?.optJSONObject("content")?.optJSONArray("parts").orEmpty()
            .filterIsInstance<JSONObject>().filter { !it.optBoolean("thought") }.joinToString("") { it.optString("text") }
        val finish = candidate?.optString("finishReason")
        if (candidate != null && text.isBlank() && finish !in REFUSALS && finish != "STOP" && finish != "MAX_TOKENS") {
            throw Http.unavailable("Gemini stopped without an answer: $answer", key)
        }
        return Reply(
            text = text,
            inputTokens = usage.optLong("promptTokenCount"),
            outputTokens = usage.optLong("candidatesTokenCount") + usage.optLong("thoughtsTokenCount"),
            stop = when (finish) {
                "MAX_TOKENS" -> Stop.CUT_OFF
                null, in REFUSALS -> Stop.REFUSED
                else -> Stop.COMPLETE
            },
        )
    }

    private fun parts(text: String) = JSONArray().put(JSONObject().put("text", text))

    private fun JSONArray?.orEmpty(): Iterable<Any?> = this ?: emptyList()

    private companion object {
        val REFUSALS = setOf("SAFETY", "PROHIBITED_CONTENT", "BLOCKLIST", "RECITATION", "SPII")
    }
}
