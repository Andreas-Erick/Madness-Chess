package com.andreaserick.multiversechess.bench

import org.json.JSONArray
import org.json.JSONObject

/** Any model behind an API like OpenAI's: hosted, or on this computer with LM Studio or Ollama. */
internal class ServerModel(private val config: ModelConfig, private val key: String?) : Model {
    override fun ask(system: String, messages: List<Message>): Reply {
        val list = JSONArray().put(message("system", system))
        for (message in messages) list.put(message(if (message.fromModel) "assistant" else "user", message.text))
        val body = JSONObject().put("model", config.model).put("messages", list).put("stream", false).put("max_tokens", config.maxTokens)
        config.extra?.let { body.merge(it) }
        // Newer OpenAI models take the limit by this name, and refuse the older one.
        if (body.has("max_completion_tokens")) body.remove("max_tokens")
        val headers = if (key == null) emptyMap() else mapOf("Authorization" to "Bearer $key")
        val answer = Http.post("${config.baseUrl}/chat/completions", headers, body, key)

        val choice = answer.optJSONArray("choices")?.optJSONObject(0)
        val message = choice?.optJSONObject("message") ?: throw Http.unavailable("The server gave no answer: $answer", key)
        // Some hosts report that the model behind them failed as if it had answered.
        if (choice.optString("finish_reason") == "error" || !choice.isNull("error") || !answer.isNull("error")) {
            throw Http.unavailable("The model's host reported an error: $answer", key)
        }
        val usage = answer.optJSONObject("usage") ?: JSONObject()
        return Reply(
            // Some servers leave a reasoning model's thinking in its answer.
            text = message.optString("content").replace(THINKING, "").trim(),
            inputTokens = usage.optLong("prompt_tokens"),
            outputTokens = usage.optLong("completion_tokens"),
            stop = when {
                choice.optString("finish_reason") == "length" -> Stop.CUT_OFF
                choice.optString("finish_reason") == "content_filter" || message.optString("refusal").isNotEmpty() -> Stop.REFUSED
                else -> Stop.COMPLETE
            },
        )
    }

    private fun message(role: String, text: String) = JSONObject().put("role", role).put("content", text)

    private companion object {
        val THINKING = Regex("""<think>[\s\S]*?</think>""", RegexOption.IGNORE_CASE)
    }
}
