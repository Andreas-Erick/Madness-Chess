package com.andreaserick.multiversechess.online

import com.andreaserick.multiversechess.KeyValues
import java.util.UUID

/**
 * The secrets this device joins games with, one for each game code. The relay may give out the seat
 * and its answer still get lost; asking again with the same key gives that seat again. So a key is
 * kept in [values], beside the ticket it's to be exchanged for, until the seat is taken or can't be.
 * Whoever has the key can take the seat: it's only ever sent to the relay, and never in an address.
 */
internal class JoinKeys(private val values: KeyValues) {
    operator fun contains(code: String): Boolean = code in kept()

    /** The key to join the game [code] with, made at the first time of asking; from now on it's the newest. */
    fun of(code: String): String {
        val kept = kept()
        // UUIDs are made with a secure source of randomness.
        val key = kept[code] ?: UUID.randomUUID().toString()
        keep((kept - code + (code to key)).toList().takeLast(MAX_KEPT))
        return key
    }

    fun drop(code: String) {
        val kept = kept()
        if (code in kept) keep((kept - code).toList())
    }

    /** The keys by code, the last one used last. */
    private fun kept(): Map<String, String> =
        values.getString(KEY_JOINING).orEmpty().lines().map { it.split(' ') }.filter { it.size == 2 }.associate { (code, key) -> code to key }

    private fun keep(keys: List<Pair<String, String>>) = values.edit {
        put(KEY_JOINING, keys.joinToString("\n") { (code, key) -> "$code $key" }.ifEmpty { null })
    }

    private companion object {
        const val KEY_JOINING = "joining"

        /** The keys of games never heard of again go once this many others have been used since. */
        const val MAX_KEPT = 8
    }
}
