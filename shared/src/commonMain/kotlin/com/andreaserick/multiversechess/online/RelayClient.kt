package com.andreaserick.multiversechess.online

import com.andreaserick.multiversechess.await
import com.andreaserick.multiversechess.engine.GameMode
import com.andreaserick.multiversechess.engine.Mode
import com.andreaserick.multiversechess.engine.Side
import com.andreaserick.multiversechess.engine.Variant
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONException
import org.json.JSONObject

/**
 * This player's seat in an online game, as handed out by the relay. [opponentName] is kept once
 * known, for the menu.
 */
data class Ticket(
    val code: String,
    val token: String,
    val side: Side,
    val variant: Variant,
    val timelineLimit: Int?,
    val opponentName: String? = null,
    /** The optional rules the game is played with. */
    val modes: Set<Mode> = emptySet(),
) {
    val mode: GameMode
        get() = GameMode(variant = variant, timelineLimit = timelineLimit, onlineSide = side, modes = modes)

    /** The code as people read and type it: ABCDE-FGHJK. */
    val displayCode: String get() = displayCode(code)

    fun encode(): String = JSONObject()
        .put("code", code)
        .put("token", token)
        .put("side", side.name)
        .put("variant", variant.name)
        .put("limit", timelineLimit ?: JSONObject.NULL)
        .put("opponent", opponentName ?: JSONObject.NULL)
        .apply { for (mode in Mode.entries) put(mode.key, mode in modes) }
        .toString()

    companion object {
        fun displayCode(code: String): String = code.chunked(5).joinToString("-")

        /**
         * The game code in [text]: typed in, with or without dashes and spaces, or at the end
         * of a pasted invitation link. Null unless it's [CODE_LENGTH] characters of [CODE_ALPHABET].
         */
        fun parseCode(text: String): String? =
            text.trim().substringAfterLast("/join/").trimEnd('/').filter { it.isLetterOrDigit() }.uppercase()
                .takeIf { code -> code.length == CODE_LENGTH && code.all { it in CODE_ALPHABET } }

        /** Codes are long enough not to be guessed, since knowing one lets you take the free seat. */
        const val CODE_LENGTH = 10

        /** The characters the relay makes codes of: no 0, 1, I, L or O, which are easily mistaken for each other. */
        const val CODE_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"

        /** Longest name a player can give, as the relay allows. */
        const val MAX_NAME_LENGTH = 20

        /** [text] as a player's name: trimmed, 1 to [MAX_NAME_LENGTH] characters, nothing invisible; or null. */
        fun parseName(text: String): String? = text.trim().takeIf { name ->
            name.codePointCount(0, name.length) in 1..MAX_NAME_LENGTH &&
                !name.startsWith("\u200D") &&
                !name.endsWith("\u200D") &&
                !name.contains("\u200D\u200D") &&
                name.codePoints().noneMatch { cp ->
                    Character.isISOControl(cp) ||
                        (cp != 0x200D && Character.getType(cp).let { t ->
                            t == Character.FORMAT.toInt() || t == Character.LINE_SEPARATOR.toInt() || t == Character.PARAGRAPH_SEPARATOR.toInt()
                        })
                }
        }

        fun decode(text: String): Ticket? = runCatching {
            val json = JSONObject(text)
            val code = parseCode(json.getString("code")) ?: return null
            val token = json.getString("token").trim()
            if (token.isEmpty()) return null
            val limit = if (json.isNull("limit")) null else json.getInt("limit")
            if (limit != null && limit !in 1..99) return null
            Ticket(
                code = code,
                token = token,
                side = Side.valueOf(json.getString("side")),
                variant = Variant.valueOf(json.getString("variant")),
                timelineLimit = limit,
                opponentName = if (json.isNull("opponent")) null else parseName(json.getString("opponent")),
                modes = json.modes(),
            )
        }.getOrNull()
    }
}

/** The modes [this] switches on, each by its own true or false key; one it doesn't name is off. */
private fun JSONObject.modes(): Set<Mode> = Mode.entries.filterTo(mutableSetOf()) { optBoolean(it.key, false) }

/** A game someone was invited to, before they join it: who invites them, and as which side. */
data class Invitation(
    val code: String,
    val hostName: String,
    val hostSide: Side,
    val variant: Variant,
    val timelineLimit: Int?,
    val full: Boolean,
    val modes: Set<Mode> = emptySet(),
)

/**
 * An event of an online game as the relay keeps it: who [sender] is, which the relay vouches for,
 * and with the Quantum rule, the [roll] that decides what its turn measures.
 */
class StoredEvent(val sender: Side, val text: String, val roll: Long?)

/** What the relay says on a game's connection; see relay/src/index.js. */
sealed interface RelayMessage {
    /** The connection is open: every event so far, and who else is here. Events can be sent from now on. */
    class Hello(
        val connection: RelayConnection,
        val events: List<StoredEvent>,
        val opponentJoined: Boolean,
        val opponentPresent: Boolean,
        /** The players' names, by side; a seat nobody has taken has none. */
        val names: Map<Side, String>,
    ) : RelayMessage

    /** An event was added, as number [index]. */
    class Event(val index: Int, val event: StoredEvent) : RelayMessage
    class Joined(val name: String) : RelayMessage
    class Presence(val opponentPresent: Boolean) : RelayMessage
}

class RelayConnection internal constructor(private val socket: WebSocket) {
    /** Offers [event] as event number [index]; it counts once the relay echoes it. */
    fun send(index: Int, event: String) {
        socket.send(JSONObject().put("type", "event").put("index", index).put("event", event).toString())
    }

    fun close() {
        socket.cancel()
    }
}

/**
 * The relay refused: [status] 404 or 403 means the game doesn't exist (any more), 409 that it's full,
 * and [RULE_UNKNOWN] that it doesn't know the modes in [unknown].
 */
class RelayException(message: String, val status: Int? = null, val unknown: Set<Mode> = emptySet()) : IOException(message) {
    /** The game can't be reached by trying again. */
    val isFinal: Boolean get() = status == 403 || status == 404 || status == 409

    companion object {
        /** The relay is an older version, without a mode asked for. */
        const val RULE_UNKNOWN = 501
    }
}

/** Refuses a game with the modes [asked] for, unless all of them are among those the relay has [known] by answering with them. */
internal fun requireModes(asked: Set<Mode>, known: Set<Mode>) {
    val unknown = asked - known
    if (unknown.isNotEmpty()) throw RelayException("The relay doesn't know ${unknown.joinToString { it.key }}", RelayException.RULE_UNKNOWN, unknown)
}

class RelayClient(private val baseUrl: String) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        // Keeps the connection alive, and notices soon when it isn't.
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    val isConfigured: Boolean get() = baseUrl.isNotBlank()

    /** The link that invites a friend to the game [code]. */
    fun inviteLink(code: String): String = "$baseUrl/join/$code"

    /** Opens a new game with this player, called [name], on [side]; the friend gets the other seat by joining. */
    suspend fun create(variant: Variant, timelineLimit: Int?, side: Side, name: String, modes: Set<Mode>): Ticket {
        val body = JSONObject()
            .put("variant", variant.name)
            .put("limit", timelineLimit ?: JSONObject.NULL)
            .put("side", side.name)
            .put("name", name)
        for (mode in Mode.entries) body.put(mode.key, mode in modes)
        val ticket = ticket(request("/api/rooms", body.toString()))
        // A relay that doesn't know a mode leaves it out, and the friend would play without it.
        requireModes(modes, known = ticket.modes)
        return ticket
    }

    /** What the game [code] invites its second player to. */
    suspend fun invitation(code: String): Invitation {
        val json = request("/api/rooms/$code", null)
        return try {
            Invitation(
                code = code,
                hostName = json.getString("hostName"),
                hostSide = Side.valueOf(json.getString("side")),
                variant = Variant.valueOf(json.getString("variant")),
                timelineLimit = if (json.isNull("limit")) null else json.getInt("limit"),
                full = json.getBoolean("full"),
                modes = json.modes(),
            )
        } catch (e: Exception) {
            throw RelayException("Unexpected answer from the relay: ${e.message}")
        }
    }

    /** Takes the free seat in the game [code], as [name]; again with the same [key] it's the same seat (see [JoinKeys]). */
    suspend fun join(code: String, name: String, key: String): Ticket =
        ticket(request("/api/rooms/$code/join", JSONObject().put("name", name).put("key", key).toString()))

    /**
     * Connects to [ticket]'s game. The flow delivers the relay's messages, starting with
     * [RelayMessage.Hello], and fails with an [IOException] once the connection ends.
     */
    fun connect(ticket: Ticket): Flow<RelayMessage> = callbackFlow {
        val request = Request.Builder()
            .url("${baseUrl.replaceFirst("http", "ws")}/api/rooms/${ticket.code}/socket")
            // In a header rather than the address, which can end up in logs.
            .header("Authorization", "Bearer ${ticket.token}")
            .build()
        val socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val message = try {
                    parse(webSocket, JSONObject(text))
                } catch (_: Exception) {
                    null
                }
                message?.let { trySend(it) }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                close(RelayException(reason.ifBlank { "Connection closed" }, if (code == 4001) 404 else null))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                close(if (response != null && response.code >= 400) RelayException("Refused", response.code) else IOException(t))
            }
        })
        awaitClose { socket.cancel() }
    }.buffer(Channel.UNLIMITED)

    private fun parse(socket: WebSocket, json: JSONObject): RelayMessage? = when (json.getString("type")) {
        "hello" -> {
            val events = json.getJSONArray("events")
            RelayMessage.Hello(
                RelayConnection(socket),
                List(events.length()) { storedEvent(events.getJSONObject(it)) },
                opponentJoined = json.getBoolean("joined"),
                opponentPresent = json.getBoolean("opponent"),
                names = json.getJSONObject("names").let { names ->
                    Side.entries.mapNotNull { side -> names.optString(side.name).takeIf { it.isNotEmpty() && !names.isNull(side.name) }?.let { side to it } }.toMap()
                },
            )
        }
        "event" -> RelayMessage.Event(json.getInt("index"), storedEvent(json))
        "joined" -> RelayMessage.Joined(json.getString("name"))
        "presence" -> RelayMessage.Presence(json.getBoolean("opponent"))
        else -> null
    }

    private fun storedEvent(json: JSONObject) = StoredEvent(
        sender = Side.valueOf(json.getString("side")),
        text = json.getString("event"),
        roll = json.optString("roll").takeIf { it.isNotEmpty() }?.toULong(16)?.toLong(),
    )

    /**
     * POSTs [body] to [path], or GETs it without one. Safe GET requests auto-retry transient
     * failures with exponential backoff + jitter (honoring Retry-After); POSTs aren't. But OkHttp
     * sends one again by itself if it went out on a connection that then turned out to be gone, so
     * the relay may get it twice. Joining twice gives the same seat, by its key. Creating twice makes
     * two games: this player gets the second, and the first, whose code nobody was told, is
     * forgotten after a month.
     */
    private suspend fun request(path: String, body: String?): JSONObject = withContext(Dispatchers.IO) {
        val maxAttempts = if (body == null) 3 else 1
        var backoffMs = 400L
        var lastError: IOException? = null
        for (attempt in 1..maxAttempts) {
            val request = Request.Builder()
                .url(baseUrl + path)
                .apply { if (body != null) post(body.toRequestBody("application/json".toMediaType())) }
                .build()
            try {
                val parsed = http.newCall(request).await().use { response ->
                    val json = try {
                        JSONObject(response.body.string())
                    } catch (_: JSONException) {
                        JSONObject()
                    }
                    if (!response.isSuccessful) {
                        val code = response.code
                        if (attempt < maxAttempts && code in TRANSIENT_HTTP_CODES) {
                            val retryAfterSec = response.header("Retry-After")?.trim()?.toLongOrNull()
                            val waitMs = retryAfterSec?.times(1_000L)?.coerceIn(200L, 5_000L)
                                ?: (backoffMs + Random.nextLong(backoffMs / 3 + 1))
                            backoffMs = (backoffMs * 2).coerceAtMost(3_000L)
                            delay(waitMs)
                            return@use null
                        }
                        throw RelayException(json.optString("error", "Refused"), code)
                    }
                    json
                }
                if (parsed != null) return@withContext parsed
            } catch (e: RelayException) {
                throw e
            } catch (e: IOException) {
                lastError = e
                if (attempt >= maxAttempts) throw e
                delay(backoffMs + Random.nextLong(backoffMs / 3 + 1))
                backoffMs = (backoffMs * 2).coerceAtMost(3_000L)
            }
        }
        throw lastError ?: RelayException("Request failed")
    }

    private companion object {
        val TRANSIENT_HTTP_CODES = setOf(408, 429, 502, 503, 504)
    }

    private fun ticket(json: JSONObject): Ticket = try {
        Ticket(
            code = json.getString("code"),
            token = json.getString("token"),
            side = Side.valueOf(json.getString("side")),
            variant = Variant.valueOf(json.getString("variant")),
            timelineLimit = if (json.isNull("limit")) null else json.getInt("limit"),
            modes = json.modes(),
        )
    } catch (e: Exception) {
        throw RelayException("Unexpected answer from the relay: ${e.message}")
    }
}
