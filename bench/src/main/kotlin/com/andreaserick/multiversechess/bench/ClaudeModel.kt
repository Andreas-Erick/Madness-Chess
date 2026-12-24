package com.andreaserick.multiversechess.bench

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.helpers.MessageAccumulator
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason

/**
 * Claude, through Anthropic's own library. A refused question isn't passed on to another model
 * (the API's `fallbacks`): the score would then belong to two models.
 */
internal class ClaudeModel(private val config: ModelConfig, private val key: String?, baseUrl: String?) : Model {
    // Without a key, the library looks for other credentials, such as a sign-in with `ant auth login`.
    private val client: AnthropicClient = AnthropicOkHttpClient.builder()
        .apply { if (key == null) fromEnv() else apiKey(key) }
        .apply { baseUrl?.let { baseUrl(it) } }
        .timeout(Http.TIMEOUT)
        .maxRetries(Http.TRIES - 1)
        .build()

    override fun ask(system: String, messages: List<Message>): Reply {
        val params = MessageCreateParams.builder()
            .model(config.model)
            .maxTokens(config.maxTokens)
            .system(system)
            .apply { config.effort?.let { outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.of(it)).build()) } }
            .apply { for (message in messages) if (message.fromModel) addAssistantMessage(message.text) else addUserMessage(message.text) }
            .build()
        val answer = try {
            val accumulator = MessageAccumulator.create()
            client.messages().createStreaming(params).use { response -> response.stream().forEach { accumulator.accumulate(it) } }
            accumulator.message()
        } catch (e: AnthropicServiceException) {
            throw Http.unavailable("Error ${e.statusCode()}: ${e.message}", key)
        } catch (e: AnthropicException) {
            throw Http.unavailable("No answer from Claude: ${e.message}", key)
        } catch (e: IllegalStateException) {
            // The stream ended before the answer did.
            throw Http.unavailable("Claude's answer broke off: ${e.message}", key)
        }
        val usage = answer.usage()
        return Reply(
            text = answer.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString(""),
            inputTokens = usage.inputTokens() + usage.cacheCreationInputTokens().orElse(0) + usage.cacheReadInputTokens().orElse(0),
            outputTokens = usage.outputTokens(),
            stop = when (answer.stopReason().orElse(null)) {
                StopReason.MAX_TOKENS, StopReason.MODEL_CONTEXT_WINDOW_EXCEEDED -> Stop.CUT_OFF
                StopReason.REFUSAL -> Stop.REFUSED
                else -> Stop.COMPLETE
            },
        )
    }
}
