package com.andreaserick.multiversechess

import com.andreaserick.multiversechess.online.JoinKeys
import com.andreaserick.multiversechess.online.Ticket
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.io.TempDir

/** The app's rules for game codes, names and the keys it joins with against the cases the relay's tests check too (relay/test/vectors.json). */
class SharedRelayVectorsTest {
    @TempDir
    lateinit var dir: File
    private val vectors = JSONObject(File("../relay/test/vectors.json").readText())

    private fun JSONArray.strings(): List<String> = List(length()) { getString(it) }

    @Test
    fun `game codes are read as the relay makes them`() {
        val codes = vectors.getJSONObject("codes")
        for (code in codes.getJSONArray("valid").strings()) assertEquals(code, Ticket.parseCode(code), code)
        for (code in codes.getJSONArray("invalid").strings()) assertNull(Ticket.parseCode(code), code)
    }

    /** The relay takes any other key as none at all, and the seat would be lost with the answer again. */
    @Test
    fun `the keys to join with are ones the relay takes`() {
        val keys = vectors.getJSONObject("keys")
        for (key in keys.getJSONArray("valid").strings()) assertTrue(RelayKeyRule.takes(key), key)
        for (key in keys.getJSONArray("invalid").strings()) assertFalse(RelayKeyRule.takes(key), key)
        val made = JoinKeys(FakePlatform(dir).values("online"))
        for (code in vectors.getJSONObject("codes").getJSONArray("valid").strings()) assertTrue(RelayKeyRule.takes(made.of(code)), made.of(code))
    }

    @Test
    fun `player names follow the relay's rules`() {
        val names = vectors.getJSONObject("names")
        val valid = names.getJSONArray("valid")
        for (i in 0 until valid.length()) {
            val (name, expected) = valid.getJSONArray(i).strings()
            assertEquals(expected, Ticket.parseName(name), name)
        }
        for (name in names.getJSONArray("invalid").strings()) assertNull(Ticket.parseName(name), name)
    }
}
