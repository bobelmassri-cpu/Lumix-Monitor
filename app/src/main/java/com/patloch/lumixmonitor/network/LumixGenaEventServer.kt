package com.patloch.lumixmonitor.network

import android.util.Log
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.atomic.AtomicBoolean

/** Minimal GENA callback endpoint used by the S5 UPnP event subscription. */
class LumixGenaEventServer(
    private val port: Int = 49153,
    private val onEvent: (String) -> Unit = {}
) {
    private val running = AtomicBoolean(false)
    @Volatile private var server: ServerSocket? = null
    @Volatile var lastEvent: String = ""
        private set

    fun start(): Boolean {
        if (running.get()) return true
        return try {
            val ss = ServerSocket(port)
            ss.reuseAddress = true
            server = ss
            running.set(true)
            Thread({ acceptLoop(ss) }, "Lumix-GENA-$port").apply { isDaemon = true; start() }
            true
        } catch (e: Exception) {
            Log.e("LUMIX-GENA", "Unable to open callback port $port", e)
            false
        }
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (running.get()) {
            try {
                val socket = ss.accept()
                Thread({ handle(socket) }, "Lumix-GENA-event").apply { isDaemon = true; start() }
            } catch (e: SocketException) {
                if (running.get()) Log.w("LUMIX-GENA", "Callback socket closed", e)
            } catch (e: Exception) {
                Log.w("LUMIX-GENA", "Callback accept failed", e)
            }
        }
    }

    private fun handle(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 3000
            val input = BufferedInputStream(s.getInputStream())
            val header = StringBuilder()
            var matched = 0
            val marker = byteArrayOf(13, 10, 13, 10)
            while (matched < 4 && header.length < 16384) {
                val b = input.read()
                if (b < 0) break
                header.append(b.toChar())
                matched = when {
                    b == marker[matched].toInt() -> matched + 1
                    b == 13 -> 1
                    else -> 0
                }
            }
            val head = header.toString()
            val length = Regex("(?im)^Content-Length:\\s*(\\d+)").find(head)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val body = ByteArray(length.coerceIn(0, 65536))
            var offset = 0
            while (offset < body.size) {
                val n = input.read(body, offset, body.size - offset)
                if (n <= 0) break
                offset += n
            }
            val payload = String(body, 0, offset, Charsets.UTF_8)
            if (head.startsWith("NOTIFY", ignoreCase = true)) {
                lastEvent = payload
                Log.d("LUMIX-GENA", "Camera event: ${payload.take(500)}")
                onEvent(payload)
            }
            val out = BufferedOutputStream(s.getOutputStream())
            out.write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
            out.flush()
        }
    }

    fun stop() {
        running.set(false)
        try { server?.close() } catch (_: Exception) {}
        server = null
    }
}
