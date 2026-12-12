package com.online4tech.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors

/** Minimal Telnet client: refuses option negotiation, auto-logins, strips ANSI codes. */
class TelnetSession(
    private val scope: CoroutineScope,
    private val onText: (String) -> Unit,
    private val onClosed: () -> Unit
) {
    private var socket: Socket? = null
    private var out: OutputStream? = null
    private val writer = Executors.newSingleThreadExecutor()
    @Volatile var connected: Boolean = false
        private set

    private val ansi = Regex("\u001B\\[[0-?]*[ -/]*[@-~]|\u001B\\][^\u0007]*\u0007|\u001B[()][A-Za-z0-9]")

    suspend fun connect(r: Receiver): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val s = Socket()
            s.connect(InetSocketAddress(r.host, r.port), 6000)
            s.keepAlive = true
            socket = s
            out = s.getOutputStream()
            connected = true
            scope.launch(Dispatchers.IO) { readLoop(s.getInputStream(), r) }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun readLoop(input: InputStream, r: Receiver) {
        var sentUser = r.user.isEmpty()
        var sentPass = r.password.isEmpty()
        val tail = StringBuilder()
        val buf = ByteArray(4096)
        try {
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                val payload = ByteArrayOutputStream()
                var i = 0
                while (i < n) {
                    val b = buf[i].toInt() and 0xFF
                    if (b != 255) { payload.write(b); i++; continue }
                    // IAC sequence
                    val cmd = if (i + 1 < n) buf[i + 1].toInt() and 0xFF else break
                    when (cmd) {
                        255 -> { payload.write(255); i += 2 }
                        251, 252, 253, 254 -> {
                            val opt = if (i + 2 < n) buf[i + 2].toInt() and 0xFF else break
                            when (cmd) {
                                251 -> raw(byteArrayOf(-1, if (opt == 1 || opt == 3) 253.toByte() else 254.toByte(), opt.toByte()))
                                253 -> raw(byteArrayOf(-1, 252.toByte(), opt.toByte()))
                            }
                            i += 3
                        }
                        250 -> { // subnegotiation: skip until IAC SE
                            var j = i + 2
                            while (j + 1 < n && !((buf[j].toInt() and 0xFF) == 255 && (buf[j + 1].toInt() and 0xFF) == 240)) j++
                            i = j + 2
                        }
                        else -> i += 2
                    }
                }
                val text = clean(String(payload.toByteArray(), Charsets.UTF_8))
                if (text.isNotEmpty()) {
                    onText(text)
                    tail.append(text.lowercase())
                    if (tail.length > 200) tail.delete(0, tail.length - 200)
                    if (!sentUser && tail.contains("login:")) {
                        sentUser = true; tail.setLength(0); send(r.user)
                    } else if (!sentPass && tail.contains("password:")) {
                        sentPass = true; tail.setLength(0); send(r.password)
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            connected = false
            runCatching { socket?.close() }
            onClosed()
        }
    }

    private fun clean(s: String): String =
        ansi.replace(s, "").replace("\r\n", "\n").replace("\r", "").replace("\u0007", "").replace("\b", "")

    private fun raw(bytes: ByteArray) {
        writer.execute {
            try { out?.write(bytes); out?.flush() } catch (_: Exception) {}
        }
    }

    /** Sends a line (adds CRLF). */
    fun send(line: String) = raw((line + "\r\n").toByteArray(Charsets.UTF_8))

    /** Sends raw text without newline (e.g. Tab, arrow escape sequences). */
    fun sendKey(seq: String) = raw(seq.toByteArray(Charsets.UTF_8))

    fun close() {
        connected = false
        runCatching { socket?.close() }
    }
}
