package com.andreaserick.multiversechess

import com.andreaserick.multiversechess.ai.DeviceModelRunner
import com.sun.jna.platform.win32.Crypt32Util
import java.io.File
import java.util.Base64

/**
 * The game on a PC, with its files in [filesDir]. API keys are encrypted by Windows, for this user's
 * account. AI models don't run in the app itself: LM Studio and Ollama do that better.
 */
class DesktopPlatform(override val filesDir: File, override val relayUrl: String) : Platform {
    private val settings = HashMap<String, KeyValues>()

    init {
        filesDir.mkdirs()
    }

    @Synchronized
    override fun values(name: String): KeyValues = settings.getOrPut(name) { JsonValues(File(filesDir, "$name.json")) }

    override fun seal(text: String): String =
        if (text.isEmpty()) "" else Base64.getEncoder().encodeToString(Crypt32Util.cryptProtectData(text.toByteArray()))

    override fun open(sealed: String): String =
        if (sealed.isEmpty()) "" else runCatching { String(Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(sealed))) }.getOrDefault("")

    override val deviceModels: DeviceModelRunner? = null
}
