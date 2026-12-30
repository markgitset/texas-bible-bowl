package net.markdrew.biblebowl.client

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import kotlin.concurrent.thread
import kotlin.test.Test

/** A server that stops at just the wrong moment can leave a connection open with nobody at the other end. */
class SilentConnectionTest {

    private val view =
        """{"code":"12345","phase":"LOBBY","asking":0,"name":"Ann","number":0,"total":2,"remainingMs":null,"headStart":0,"score":0}"""

    /** Accepts the connection as a server would, shows one view, and never says or closes anything again. */
    private fun Socket.showOnceAndGoSilent(request: String) {
        val key = request.lines().first { it.startsWith("Sec-WebSocket-Key:", ignoreCase = true) }.substringAfter(':').trim()
        val accept = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()),
        )
        val text = view.encodeToByteArray()
        getOutputStream().run {
            write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray())
            write(byteArrayOf(0x81.toByte(), 126, (text.size shr 8).toByte(), text.size.toByte()) + text)
            flush()
        }
    }

    private fun Socket.head(): String {
        val read = StringBuilder()
        while (!read.endsWith("\r\n\r\n")) read.append(getInputStream().read().also { if (it < 0) return "" }.toChar())
        return read.toString()
    }

    @Test
    fun aPhoneLeavesASilentConnectionInTimeToAnswer() = runBlocking(Dispatchers.IO) {
        ServerSocket(0).use { server ->
            val cameBack = CompletableDeferred<Unit>()
            thread(isDaemon = true) {
                runCatching {
                    val first = server.accept()
                    first.showOnceAndGoSilent(first.head())
                    server.accept().run {
                        head()
                        getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${view.length}\r\n\r\n$view".toByteArray())
                    }
                }
            }
            val shown = CompletableDeferred<Unit>()
            fun show() = if (shown.isActive) shown.complete(Unit) else cameBack.complete(Unit)
            val phone = launch {
                TbbApi("http://127.0.0.1:${server.localPort}").playerView("12345", "a-long-secret-key").run({ show() }, {})
            }
            withTimeout(5_000) { shown.await() }
            // The shortest question is ten seconds.
            withTimeout(8_000) { cameBack.await() }
            phone.cancel()
        }
    }
}
