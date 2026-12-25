package com.andreaserick.multiversechess.ai

import java.io.File

/** Runs language models on the device itself, one at a time: they take a lot of memory. */
interface DeviceModelRunner {
    /** The model in [file], called [name]. It's loaded when first asked something, and kept until [release]. */
    fun model(file: File, name: String): LanguageModel

    /** Unloads the model, freeing its memory (when it's deleted, or another is chosen). */
    suspend fun release()

    /** Non-suspending best-effort cleanup when the owning ViewModel is cleared. */
    fun closeIdle()
}
