package com.andreaserick.multiversechess

import androidx.lifecycle.viewModelScope
import com.andreaserick.multiversechess.ai.ChatMessage
import com.andreaserick.multiversechess.ai.DeviceModelRunner
import com.andreaserick.multiversechess.ai.LanguageModel
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** A device that keeps its files in [filesDir] and everything else in memory. */
internal class FakePlatform(
    override val filesDir: File,
    override val relayUrl: String = "",
    override val deviceModels: DeviceModelRunner? = null,
) : Platform {
    val stored = HashMap<String, MutableMap<String, Any?>>()

    override fun values(name: String): KeyValues = FakeValues(stored.getOrPut(name) { HashMap() })
    override fun seal(text: String): String = if (text.isEmpty()) "" else text.reversed()
    override fun open(sealed: String): String = sealed.reversed()
}

/** A model on the device, that answers when the test says. Like a real one, it can't be interrupted. */
internal class FakeDeviceModel : DeviceModelRunner {
    /** The answers asked for so far, in order. */
    val asked = mutableListOf<CompletableDeferred<String>>()
    var releases = 0
        private set

    fun chosenOn(platform: Platform) = platform.values("ai").edit {
        put("provider", "ON_DEVICE")
        put("device_model", "fake.litertlm")
    }

    override fun model(file: File, name: String) = object : LanguageModel {
        override val name = name

        override suspend fun chat(system: String, messages: List<ChatMessage>): String {
            val answer = CompletableDeferred<String>().also(asked::add)
            return withContext(NonCancellable) { answer.await() }
        }
    }

    override suspend fun release() {
        releases++
    }

    override fun closeIdle() = Unit
}

/** The work [start] sets going in this view model, to wait for even once it's cancelled. */
internal fun GameViewModel.jobOf(start: GameViewModel.() -> Unit): Job {
    val jobs = viewModelScope.coroutineContext.job.children
    val before = jobs.toSet()
    start()
    return jobs.single { it !in before }
}

/** The puzzle "Crossing over", as a model would write it. */
internal const val PUZZLE_DRAFT = """TITLE: Crossing over
HINT: One move can play two boards.
WHITE: Kg1, Ne3, Pg2, Ph2
BLACK: Kh8, Rb8, Rg8, Pg7, Ph7
HISTORY:
e3f5
b8b7
f5e3
L0 T2 b7 > L0 T1 b7
L-1 g1f1
L-1 b7c7
SOLUTION:
L-1 T3 f5 > L0 T3 f7"""

private class FakeValues(private val map: MutableMap<String, Any?>) : KeyValues {
    override fun getString(key: String): String? = map[key] as? String
    override fun getInt(key: String, default: Int): Int = map[key] as? Int ?: default
    override fun getBoolean(key: String, default: Boolean): Boolean = map[key] as? Boolean ?: default
    override fun getStringSet(key: String): Set<String> = (map[key] as? Set<*>)?.filterIsInstance<String>()?.toSet().orEmpty()
    override fun contains(key: String): Boolean = key in map
    override fun edit(change: MutableMap<String, Any?>.() -> Unit) {
        for ((key, value) in buildMap(change)) if (value == null) map.remove(key) else map[key] = value
    }
}

/** Games for a test, stopped at its end: one still saving would get in the way of deleting the test's folder. */
internal class Games {
    private val opened = mutableListOf<GameViewModel>()

    fun open(platform: Platform) = GameViewModel(platform).also(opened::add)

    fun close() = runBlocking {
        opened.forEach { it.viewModelScope.cancel() }
        opened.forEach { it.finishSaving() }
    }
}
