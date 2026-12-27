package com.andreaserick.multiversechess

import com.andreaserick.multiversechess.ai.DeviceModel
import com.andreaserick.multiversechess.ai.DeviceModels
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.jupiter.api.io.TempDir

/** Downloading a model for the device, from a server here that stands in for Hugging Face. */
class DeviceModelsTest {
    @TempDir
    lateinit var dir: File
    private val server = MockWebServer().apply { start() }
    private val games = Games()

    private val bytes = ByteArray(200_000) { (it % 251).toByte() }
    private val model = DeviceModel(
        name = "Tiny",
        description = "",
        repository = "tiny",
        file = "tiny.litertlm",
        bytes = bytes.size.toLong(),
        sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString(),
        url = server.url("/tiny").toString(),
    )
    private val partial get() = File(dir, "tiny.litertlm.part")
    private val target get() = File(dir, "tiny.litertlm")

    @AfterTest
    fun close() {
        games.close()
        server.close()
    }

    private fun body(content: ByteArray, code: Int = 200, range: String? = null) = MockResponse.Builder()
        .code(code)
        .apply { if (range != null) addHeader("Content-Range", range) }
        .body(Buffer().write(content))
        .build()

    private fun download() = runBlocking { withTimeout(20_000) { DeviceModels.download(model, dir) {} } }

    private suspend fun until(condition: () -> Boolean) {
        while (!condition()) delay(10)
    }

    @Test
    fun `a download that was complete but unchecked is installed without asking for more`() {
        server.enqueue(MockResponse(code = 416))
        partial.writeBytes(bytes)
        download()
        assertContentEquals(bytes, target.readBytes())
        assertFalse(partial.exists())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a complete download with the wrong bytes is deleted and reported as damaged`() {
        server.enqueue(MockResponse(code = 416))
        partial.writeBytes(ByteArray(bytes.size))
        val failure = assertFailsWith<IOException> { download() }
        assertContains(failure.message.orEmpty(), "damaged")
        assertFalse(partial.exists())
        assertFalse(target.exists())
    }

    @Test
    fun `a partial download longer than the model is started again`() {
        server.enqueue(body(bytes))
        partial.writeBytes(ByteArray(bytes.size + 1))
        download()
        assertContentEquals(bytes, target.readBytes())
        assertNull(server.takeRequest().headers["Range"])
    }

    @Test
    fun `a partial download is resumed where it ends`() {
        server.enqueue(body(bytes.copyOfRange(1_000, bytes.size), 206, "bytes 1000-${bytes.size - 1}/${bytes.size}"))
        partial.writeBytes(bytes.copyOf(1_000))
        download()
        assertContentEquals(bytes, target.readBytes())
        assertEquals("bytes=1000-", server.takeRequest().headers["Range"])
    }

    @Test
    fun `a server that ignores the range and sends the whole file is taken at its word`() {
        server.enqueue(body(bytes))
        partial.writeBytes(bytes.copyOf(1_000))
        download()
        assertContentEquals(bytes, target.readBytes())
    }

    @Test
    fun `a range that starts elsewhere than asked isn't added, and the next try starts again`() {
        server.enqueue(body(bytes.copyOfRange(500, bytes.size), 206, "bytes 500-${bytes.size - 1}/${bytes.size}"))
        server.enqueue(body(bytes))
        partial.writeBytes(bytes.copyOf(1_000))
        val failure = assertFailsWith<IOException> { download() }
        assertContains(failure.message.orEmpty(), "resumed")
        assertFalse(partial.exists())
        download()
        assertContentEquals(bytes, target.readBytes())
    }

    @Test
    fun `a server whose file is shorter than what's here isn't asked for the rest again`() {
        server.enqueue(MockResponse(code = 416))
        server.enqueue(body(bytes))
        partial.writeBytes(bytes.copyOf(1_000))
        val failure = assertFailsWith<IOException> { download() }
        assertContains(failure.message.orEmpty(), "resumed")
        assertFalse(partial.exists())
        download()
        assertContentEquals(bytes, target.readBytes())
    }

    @Test
    fun `a download cancelled just as it finishes is still listed as installed`() = runBlocking {
        withContext(Dispatchers.Main) {
            withTimeout(20_000) {
                val models = File(dir, "models").apply { mkdirs() }
                File(models, "tiny.litertlm.part").writeBytes(bytes)
                val game = games.open(FakePlatform(dir))
                game.ai.download(model)
                // The main thread is held, so the download can't hear that it's done before it's cancelled.
                val deadline = System.nanoTime() + 10_000_000_000
                while (!File(models, model.file).exists() && System.nanoTime() < deadline) Thread.sleep(1)
                assertTrue(File(models, model.file).exists())
                game.ai.cancelDownload(model)
                until { model.file !in game.ai.downloads }
                assertTrue(model.file in game.ai.installed)
            }
        }
    }

    @Test
    fun `cancelling while the file is checked stops the check and keeps the file`() = runBlocking {
        partial.writeBytes(bytes)
        lateinit var job: Job
        job = launch(Dispatchers.Default, CoroutineStart.LAZY) {
            DeviceModels.download(model, dir) { if (it == null) job.cancel() }
        }
        withTimeout(20_000) { job.join() }
        assertTrue(job.isCancelled)
        assertContentEquals(bytes, partial.readBytes())
        assertFalse(target.exists())
    }

    @Test
    fun `pausing a stalled download ends it, without an error, and keeps what there is`() = runBlocking {
        withContext(Dispatchers.Main) {
            withTimeout(20_000) {
                // Half the file, then nothing.
                server.enqueue(MockResponse.Builder().body(Buffer().write(bytes)).onResponseBody(SocketEffect.Stall).build())
                val game = games.open(FakePlatform(dir))
                val part = File(dir, "models/tiny.litertlm.part")
                game.ai.download(model)
                until { part.length() > 0 }
                game.ai.cancelDownload(model)
                withTimeout(2_000) { until { model.file !in game.ai.downloads } }
                assertNull(game.ai.downloadErrors[model.file])
                assertTrue(part.length() in 1 until model.bytes)
            }
        }
    }
}
