package com.andreaserick.multiversechess.bench

import java.io.IOException

/** How an answer ended: by itself, at the output limit, or because the model or its provider declined. */
enum class Stop { COMPLETE, CUT_OFF, REFUSED }

/** A model's answer, and the tokens it's billed for. [outputTokens] include its thinking. */
class Reply(val text: String, val inputTokens: Long, val outputTokens: Long, val stop: Stop)

/** One message of a conversation: the benchmark's, or the model's own. */
class Message(val fromModel: Boolean, val text: String)

/** A language model being tested. */
fun interface Model {
    /** The answer to the last of [messages]. Throws [ModelUnavailable] if there's none to be had. */
    fun ask(system: String, messages: List<Message>): Reply
}

/** The model couldn't be reached, or its provider reported an error: that says nothing about the model. */
class ModelUnavailable(message: String) : IOException(message)
