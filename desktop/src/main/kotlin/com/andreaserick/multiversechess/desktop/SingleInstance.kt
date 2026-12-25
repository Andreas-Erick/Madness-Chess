package com.andreaserick.multiversechess.desktop

import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.StandardOpenOption
import kotlin.concurrent.thread

/**
 * Keeps the app from being open twice, when each would write over the other's game in [dir]. The one
 * that's open holds a lock, which Windows lets go of even if the app is killed, and listens on this
 * computer for another one being opened.
 */
class SingleInstance(private val dir: File) : AutoCloseable {
    private var channel: FileChannel? = null
    private var server: ServerSocket? = null
    private val portFile get() = File(dir, "running.port")

    /**
     * True if the app isn't open yet; then [onSecond] is called, on a thread of its own, each time it's
     * opened again. False if it is, and it has been told.
     */
    fun claim(onSecond: () -> Unit): Boolean {
        dir.mkdirs()
        // The one that's open may be just starting, or closing.
        repeat(ATTEMPTS) {
            if (lock()) {
                listen(onSecond)
                return true
            }
            if (tellFirst()) return false
            Thread.sleep(PAUSE_MILLIS)
        }
        return false
    }

    private fun lock(): Boolean {
        val file = FileChannel.open(File(dir, "running.lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        val lock: FileLock? = try {
            file.tryLock()
        } catch (_: OverlappingFileLockException) {
            null
        }
        if (lock == null) file.close() else channel = file
        return lock != null
    }

    private fun listen(onSecond: () -> Unit) {
        val socket = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        server = socket
        portFile.writeText(socket.localPort.toString())
        thread(isDaemon = true, name = "single-instance") {
            while (!socket.isClosed) {
                try {
                    socket.accept().use { it.getOutputStream().write(HERE) }
                    onSecond()
                } catch (_: IOException) {
                    // Closing, or the other one went away.
                }
            }
        }
    }

    private fun tellFirst(): Boolean = try {
        Socket().use {
            it.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), portFile.readText().toInt()), TIMEOUT_MILLIS)
            it.soTimeout = TIMEOUT_MILLIS
            it.getInputStream().read() == HERE
        }
    } catch (_: IOException) {
        false
    } catch (_: IllegalArgumentException) {
        // The port isn't written yet.
        false
    }

    override fun close() {
        server?.close()
        channel?.close()
    }

    private companion object {
        const val ATTEMPTS = 50
        const val PAUSE_MILLIS = 100L
        const val TIMEOUT_MILLIS = 500
        const val HERE = 5
    }
}
