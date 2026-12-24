package com.andreaserick.multiversechess.bench

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** One model in the models file (see bench/models.example.json). Prices are in dollars per million tokens. */
class ModelConfig(
    val name: String,
    val provider: String,
    val model: String,
    val baseUrl: String?,
    /** The environment variable that holds the API key; the key itself never goes in a file. */
    val keyEnv: String?,
    val effort: String?,
    val maxTokens: Long,
    val extra: JSONObject?,
    val inputPrice: Double?,
    val outputPrice: Double?,
) {
    /** Everything that can change the model's answers, so results from different settings don't get mixed. */
    val fingerprint: String = listOf(provider, model, baseUrl, effort, maxTokens, extra?.let(::sorted)).joinToString(" | ") { it?.toString() ?: "-" }

    /** Connects to the model, with keys from [env]. */
    fun connect(env: (String) -> String?): Model {
        val variable = keyEnv ?: when (provider) {
            GEMINI -> "GEMINI_API_KEY"
            ANTHROPIC -> CLAUDE_KEY
            else -> null
        }
        val key = variable?.let { env(it)?.trim()?.ifEmpty { null } }
        // Claude can do without the usual variable, with a sign-in instead.
        require(variable == null || key != null || (provider == ANTHROPIC && keyEnv == null)) { "$name needs an API key in the environment variable $variable." }
        require(key == null || key.all { it in '!'..'~' }) { "$name: the API key in $variable has characters that can't be part of a key." }
        return when (provider) {
            ANTHROPIC -> ClaudeModel(this, key, baseUrl ?: env("ANTHROPIC_BASE_URL")?.ifBlank { null })
            GEMINI -> GeminiModel(this, key!!)
            else -> ServerModel(this, key)
        }
    }

    companion object {
        private const val ANTHROPIC = "anthropic"
        private const val CLAUDE_KEY = "ANTHROPIC_API_KEY"
        private const val GEMINI = "gemini"
        private const val OPENAI = "openai"
        private const val MAX_TOKENS = 32_000L
        private val FIELDS = setOf("name", "provider", "model", "baseUrl", "keyEnv", "effort", "maxTokens", "extra", "inputPrice", "outputPrice")

        /** The models in [json]. Throws [IllegalArgumentException] saying what's wrong, and with which model. */
        fun readAll(json: String): List<ModelConfig> {
            val list = try {
                JSONObject(json).getJSONArray("models")
            } catch (e: JSONException) {
                throw IllegalArgumentException("The models file can't be read: ${e.message}")
            }
            val models = (0 until list.length()).map { i ->
                val entry = requireNotNull(list.optJSONObject(i)) { "Model ${i + 1} in the models file isn't an object." }
                val label = entry.optString("name").ifBlank { "Model ${i + 1}" }
                try {
                    read(entry, label)
                } catch (e: JSONException) {
                    throw IllegalArgumentException("$label: ${e.message}")
                }
            }
            require(models.isNotEmpty()) { "The models file lists no models." }
            val twice = models.groupBy { it.name }.filterValues { it.size > 1 }.keys
            require(twice.isEmpty()) { "Two models have the same name: ${twice.joinToString()}." }
            return models
        }

        private fun read(entry: JSONObject, label: String): ModelConfig {
            val unknown = entry.keySet() - FIELDS
            require(unknown.isEmpty()) { "$label: unknown setting ${unknown.joinToString()}." }
            fun text(field: String): String? = if (entry.has(field)) entry.getString(field).trim().ifEmpty { null } else null
            fun needed(field: String): String = requireNotNull(text(field)) { "$label has no $field." }
            fun price(field: String): Double? = if (entry.has(field)) entry.getDouble(field) else null
            val config = ModelConfig(
                name = needed("name"),
                provider = needed("provider"),
                model = needed("model"),
                baseUrl = text("baseUrl")?.trimEnd('/'),
                keyEnv = text("keyEnv"),
                effort = text("effort"),
                maxTokens = if (entry.has("maxTokens")) entry.getLong("maxTokens") else MAX_TOKENS,
                extra = if (entry.has("extra")) entry.getJSONObject("extra") else null,
                inputPrice = price("inputPrice"),
                outputPrice = price("outputPrice"),
            )
            require(config.provider in listOf(ANTHROPIC, GEMINI, OPENAI)) { "$label: unknown provider ${config.provider}. Use $ANTHROPIC, $GEMINI or $OPENAI." }
            require(config.provider != OPENAI || config.baseUrl != null) { "$label needs a baseUrl, such as http://localhost:1234/v1." }
            require(config.provider == ANTHROPIC || config.effort == null) { "$label: effort is only for $ANTHROPIC. Put the provider's own setting in extra." }
            require(config.provider != ANTHROPIC || config.extra == null) { "$label: extra isn't for $ANTHROPIC." }
            require(config.maxTokens > 0) { "$label: maxTokens must be more than 0." }
            return config
        }

        /** [value] as text with its keys in order, so the order they're written in doesn't matter. */
        private fun sorted(value: Any?): String = when (value) {
            is JSONObject -> value.keySet().sorted().joinToString(",", "{", "}") { "$it:${sorted(value.get(it))}" }
            is JSONArray -> value.joinToString(",", "[", "]") { sorted(it) }
            else -> value.toString()
        }
    }
}
