package com.andreaserick.multiversechess.ai

import com.andreaserick.multiversechess.Platform
import java.io.File

/** Where the AI opponent and puzzle designer come from. */
enum class AiProvider { OFF, GEMINI, SERVER, ON_DEVICE }

/**
 * The player's AI choice: which [provider], and how to reach it. API keys are kept
 * encrypted (see [Platform.seal]).
 */
data class AiSettings(
    val provider: AiProvider = AiProvider.OFF,
    val geminiKey: String = "",
    val geminiModel: String = "",
    val serverUrl: String = "",
    val serverModel: String = "",
    val serverKey: String = "",
    /** The on-device model's file name in [AiStore.modelsDir]. */
    val deviceModel: String = "",
) {
    /** Whether the chosen provider has everything it needs. */
    val isReady: Boolean get() = when (provider) {
        AiProvider.OFF -> false
        AiProvider.GEMINI -> geminiKey.isNotBlank() && geminiModel.isNotBlank()
        AiProvider.SERVER -> serverUrl.isNotBlank() && serverModel.isNotBlank()
        AiProvider.ON_DEVICE -> deviceModel.isNotBlank()
    }
}

/** Keeps [AiSettings] on the device, and the on-device models' files. */
class AiStore(private val platform: Platform) {
    private val prefs = platform.values("ai")

    /** Downloaded models; left out of backups (see backup_rules.xml), as they're large and can be downloaded again. */
    val modelsDir: File get() = File(platform.filesDir, "models").apply { mkdirs() }

    fun load(): AiSettings = AiSettings(
        provider = prefs.getString("provider")?.let { runCatching { AiProvider.valueOf(it) }.getOrNull() } ?: AiProvider.OFF,
        geminiKey = secret("gemini_key"),
        geminiModel = prefs.getString("gemini_model").orEmpty(),
        serverUrl = prefs.getString("server_url").orEmpty(),
        serverModel = prefs.getString("server_model").orEmpty(),
        serverKey = secret("server_key"),
        deviceModel = prefs.getString("device_model").orEmpty(),
    )

    fun save(settings: AiSettings) {
        prefs.edit {
            put("provider", settings.provider.name)
            put("gemini_key", platform.seal(settings.geminiKey))
            put("gemini_model", settings.geminiModel)
            put("server_url", settings.serverUrl)
            put("server_model", settings.serverModel)
            put("server_key", platform.seal(settings.serverKey))
            put("device_model", settings.deviceModel)
        }
    }

    /** The model [settings] describe, or null if they're incomplete. */
    fun model(settings: AiSettings): LanguageModel? {
        if (!settings.isReady) return null
        return when (settings.provider) {
            AiProvider.OFF -> null
            AiProvider.GEMINI -> GeminiModel(settings.geminiKey, settings.geminiModel)
            AiProvider.SERVER -> ServerModel(settings.serverUrl, settings.serverModel, settings.serverKey.ifBlank { null })
            AiProvider.ON_DEVICE -> platform.deviceModels?.model(
                File(modelsDir, settings.deviceModel),
                DeviceModels.byFile(settings.deviceModel)?.name ?: settings.deviceModel.substringBeforeLast('.'),
            )
        }
    }

    private fun secret(name: String): String = platform.open(prefs.getString(name).orEmpty())
}
