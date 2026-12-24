package com.andreaserick.multiversechess.ai

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.ThinkingConfig
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Runs models on the phone; [freeMemory] is what it can spare right now (see [OnDeviceModel]). */
internal class OnDeviceModels(private val cacheDir: File, private val freeMemory: () -> Long) : DeviceModelRunner {
    override fun model(file: File, name: String): LanguageModel = OnDeviceModel(file, name, cacheDir, freeMemory)
    override suspend fun release() = OnDeviceModel.release()
    override fun closeIdle() = OnDeviceModel.closeIdle()
}

/**
 * A model that runs on the phone, with Google's LiteRT-LM runtime, from a .litertlm [file]. The
 * model is loaded once (which takes a while) and kept while the app runs. [freeMemory] says how
 * many bytes the phone can spare right now, before Android starts closing apps.
 */
private class OnDeviceModel(
    private val file: File,
    override val name: String,
    private val cacheDir: File,
    private val freeMemory: () -> Long,
) : LanguageModel {
    override suspend fun chat(system: String, messages: List<ChatMessage>): String = withContext(Dispatchers.Default) {
        lock.withLock {
            val engine = engineFor(file, cacheDir, freeMemory)
            val history = messages.dropLast(1).map { if (it.fromModel) Message.model(it.text) else Message.user(it.text) }
            try {
                // Thinking out loud first makes a phone's model far too slow for a game; answers are short.
                val config = ConversationConfig(
                    systemInstruction = Contents.of(system),
                    initialMessages = history,
                    maxOutputToken = MAX_OUTPUT_TOKENS,
                    thinkingConfig = ThinkingConfig(enableThinking = false),
                )
                engine.createConversation(config).use { conversation ->
                    val reply = conversation.sendMessage(messages.last().text)
                    val text = reply.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
                    withoutThinking(text).ifBlank { throw AiException("The model's answer was empty.") }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiException) {
                throw e
            } catch (e: Exception) {
                throw AiException("The model on this device failed: ${e.message ?: e.javaClass.simpleName}", e)
            }
        }
    }

    companion object {
        /** Enough for a puzzle; a turn's answer is much shorter. */
        private const val MAX_OUTPUT_TOKENS = 700

        /** One model at a time: they take a lot of memory. */
        private val lock = Mutex()
        private var loaded: Pair<File, Engine>? = null

        /**
         * Memory a model needs to load and run, besides its file: loading one with too little free
         * makes Android close the app outright, so it's checked first.
         */
        private fun memoryNeeded(file: File): Long = file.length() + file.length() / 2 + 300_000_000L

        private fun engineFor(file: File, cacheDir: File, freeMemory: () -> Long): Engine {
            loaded?.let { (current, engine) -> if (current == file) return engine else engine.close() }
            loaded = null
            if (!file.exists()) throw AiException("The model file is missing; download it again in AI settings.")
            val needed = memoryNeeded(file)
            val free = freeMemory()
            if (free < needed) {
                throw AiException(
                    "There isn't enough free memory to run the model on this device (it needs about " +
                        "${needed / 1_000_000} MB, ${free / 1_000_000} MB is free). Close other apps, or choose a smaller model.",
                )
            }
            val engine = try {
                Engine(EngineConfig(modelPath = file.absolutePath, backend = Backend.CPU(), maxNumTokens = 4096, cacheDir = cacheDir.absolutePath))
                    .also { it.initialize() }
            } catch (e: Exception) {
                throw AiException("The model couldn't be loaded: ${e.message ?: e.javaClass.simpleName}. Is there enough free memory?", e)
            }
            loaded = file to engine
            return engine
        }

        /** Unloads the model, freeing its memory (when it's deleted, or another is chosen). */
        suspend fun release() = lock.withLock {
            loaded?.second?.close()
            loaded = null
        }

        /** Non-suspending best-effort cleanup when the owning ViewModel is cleared. */
        fun closeIdle() {
            if (!lock.tryLock()) return
            try {
                loaded?.second?.close()
                loaded = null
            } finally {
                lock.unlock()
            }
        }
    }
}
