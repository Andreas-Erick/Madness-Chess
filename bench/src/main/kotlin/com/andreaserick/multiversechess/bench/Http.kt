package com.andreaserick.multiversechess.bench

import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpConnectTimeoutException
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration
import org.json.JSONException
import org.json.JSONObject

/** Sends JSON to a model's provider, patiently: thinking can take a long time, and providers get busy. */
internal object Http {
    /** How long an answer may take. */
    val TIMEOUT: Duration = Duration.ofMinutes(30)
    const val TRIES = 5
    private const val MAX_WAIT_SECONDS = 120L

    /** Version 1.1, since some local servers never answer a request that offers HTTP 2. */
    private val client: HttpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(30)).build()

    /** The JSON [url] answers to [body] with. Throws [ModelUnavailable], whose message never holds the [secret]. */
    fun post(url: String, headers: Map<String, String>, body: JSONObject, secret: String?, firstWaitMillis: Long = 2_000, timeout: Duration = TIMEOUT): JSONObject {
        val request = HttpRequest.newBuilder(URI.create(url)).timeout(timeout)
            .header("Content-Type", "application/json")
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
            .build()
        var wait = firstWaitMillis
        for (attempt in 1..TRIES) {
            val last = attempt == TRIES
            val response = try {
                client.send(request, HttpResponse.BodyHandlers.ofString())
            } catch (e: IOException) {
                // The question got there, and asking again would cost as much again and take as long.
                if (e is HttpTimeoutException && e !is HttpConnectTimeoutException) {
                    throw unavailable("No answer within ${timeout.toMinutes()} minutes. A lower maxTokens would help.", secret)
                }
                if (last) throw unavailable("No answer from ${request.uri().host}: ${e.message ?: e.javaClass.simpleName}", secret)
                null
            }
            if (response != null) {
                val code = response.statusCode()
                if (code in 200..299) {
                    return try {
                        JSONObject(response.body())
                    } catch (_: JSONException) {
                        throw unavailable("The answer isn't JSON: ${response.body()}", secret)
                    }
                }
                if (last || !isTransient(code)) throw unavailable("Error $code: ${response.body()}", secret)
            }
            val asked = response?.headers()?.firstValue("Retry-After")?.orElse(null)?.trim()?.toLongOrNull()
            Thread.sleep(asked?.coerceIn(0, MAX_WAIT_SECONDS)?.times(1_000) ?: wait)
            wait *= 2
        }
        error("Unreachable")
    }

    private fun isTransient(code: Int) = code == 408 || code == 429 || code >= 500

    /** A failure described by [text], on one line and without the [secret]. It has no cause, which could hold it too. */
    fun unavailable(text: String, secret: String?): ModelUnavailable {
        val clean = if (secret.isNullOrEmpty()) text else text.replace(secret, "[key]")
        return ModelUnavailable(clean.replace(Regex("\\s+"), " ").take(MAX_MESSAGE))
    }

    private const val MAX_MESSAGE = 400
}

/** Copies [extra] into this object. Objects in both are merged; otherwise [extra] wins. */
internal fun JSONObject.merge(extra: JSONObject): JSONObject = apply {
    for (key in extra.keySet()) {
        val new = extra.get(key)
        val old = opt(key)
        if (new is JSONObject && old is JSONObject) old.merge(new) else put(key, new)
    }
}
