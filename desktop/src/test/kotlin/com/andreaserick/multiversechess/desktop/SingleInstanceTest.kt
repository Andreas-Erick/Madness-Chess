package com.andreaserick.multiversechess.desktop

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

class SingleInstanceTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `opening it again shows the one that's open`() {
        val shown = CountDownLatch(2)
        SingleInstance(dir).use { first ->
            assertTrue(first.claim { shown.countDown() })
            repeat(2) { assertFalse(SingleInstance(dir).claim { error("not the first") }) }
            assertTrue(shown.await(5, TimeUnit.SECONDS))
        }
    }

    @Test
    fun `once it's closed, it can be opened again`() {
        SingleInstance(dir).use { assertTrue(it.claim {}) }
        SingleInstance(dir).use { assertTrue(it.claim {}) }
    }

    /** What's left when the app is killed. */
    @Test
    fun `an old port file doesn't stop it from opening`() {
        File(dir, "running.port").writeText("1")
        SingleInstance(dir).use { assertTrue(it.claim {}) }
    }

    @Test
    fun `it opens as soon as the one before has finished closing`() {
        val closing = SingleInstance(dir)
        assertTrue(closing.claim {})
        File(dir, "running.port").writeText("1")
        Thread { Thread.sleep(300); closing.close() }.start()
        SingleInstance(dir).use { assertTrue(it.claim {}) }
    }
}
