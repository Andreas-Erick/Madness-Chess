package com.andreaserick.multiversechess

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.core.content.edit
import com.andreaserick.multiversechess.ai.DeviceModelRunner
import com.andreaserick.multiversechess.ai.OnDeviceModels
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The game on Android. API keys are encrypted with a key in the Android Keystore that never leaves the phone. */
class AndroidPlatform(private val context: Context, override val relayUrl: String) : Platform {
    override val filesDir: File get() = context.filesDir

    override fun values(name: String): KeyValues = Preferences(context.getSharedPreferences(name, Context.MODE_PRIVATE))

    override val deviceModels: DeviceModelRunner = OnDeviceModels(context.cacheDir, ::freeMemory)

    /** Memory the phone can spare before it reaches its low-memory threshold, where it starts closing apps. */
    private fun freeMemory(): Long {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        return info.availMem - info.threshold
    }

    /** [text] encrypted with the Keystore key, as Base64 (IV first). */
    override fun seal(text: String): String {
        if (text.isEmpty()) return ""
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    override fun open(sealed: String): String = runCatching {
        if (sealed.isEmpty()) return ""
        val bytes = Base64.decode(sealed, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_LENGTH))
        }
        String(cipher.doFinal(bytes, IV_LENGTH, bytes.size - IV_LENGTH))
    }.getOrDefault("")

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "ai_secrets"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
    }
}

internal actual fun replace(file: File, text: String) {
    val temporary = File(file.path + ".tmp")
    FileOutputStream(temporary).use {
        it.write(text.toByteArray())
        it.fd.sync()
    }
    if (!temporary.renameTo(file)) throw IOException("Couldn't replace ${file.name}")
}

private class Preferences(private val prefs: SharedPreferences) : KeyValues {
    // A setting of another type than expected reads as if it weren't there.
    private inline fun <T> read(get: () -> T?): T? = runCatching(get).getOrNull()

    override fun getString(key: String): String? = read { prefs.getString(key, null) }
    override fun getInt(key: String, default: Int): Int = read { prefs.getInt(key, default) } ?: default
    override fun getBoolean(key: String, default: Boolean): Boolean = read { prefs.getBoolean(key, default) } ?: default
    override fun getStringSet(key: String): Set<String> = read { prefs.getStringSet(key, null)?.toSet() }.orEmpty()
    override fun contains(key: String): Boolean = prefs.contains(key)

    override fun edit(change: MutableMap<String, Any?>.() -> Unit) = prefs.edit {
        for ((key, value) in buildMap(change)) {
            when (value) {
                null -> remove(key)
                is String -> putString(key, value)
                is Int -> putInt(key, value)
                is Boolean -> putBoolean(key, value)
                is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                else -> throw IllegalArgumentException("A setting can't be a ${value.javaClass.simpleName}")
            }
        }
    }
}

/** Sends the app's log to Android's. */
fun logToAndroid(record: AppLog.Record, cause: Throwable?) {
    val line = record.format()
    when (record.level) {
        AppLog.Level.DEBUG -> Log.d(LOG_TAG, line, cause)
        AppLog.Level.INFO -> Log.i(LOG_TAG, line, cause)
        AppLog.Level.WARN -> Log.w(LOG_TAG, line, cause)
        AppLog.Level.ERROR -> Log.e(LOG_TAG, line, cause)
    }
}

private const val LOG_TAG = "MultiverseChess"
