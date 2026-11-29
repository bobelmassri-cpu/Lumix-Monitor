package com.patloch.lumixmonitor.network

import android.util.Log
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Ultra-lightweight on-device HTTP MJPEG streaming server for Director / Client monitoring.
 * Anyone on the local Wi-Fi can view the live feed by navigating to http://<phone_ip>:8080
 * in any browser (iPad, iPhone, Mac, PC).
 */
class DirectorStreamServer(val port: Int = 8080) {

    private var serverSocket: ServerSocket? = null
    @Volatile var isRunning = false
    private val clientStreams = CopyOnWriteArrayList<OutputStream>()

    fun start() {
        if (isRunning) return
        isRunning = true

        Thread({
            try {
                val server = ServerSocket(port)
                serverSocket = server
                Log.d("LUMIX", "Director stream server listening on port $port")

                while (isRunning) {
                    val client = server.accept()
                    handleClient(client)
                }
            } catch (e: Exception) {
                if (isRunning) Log.e("LUMIX", "Director server error: ${e.message}")
            }
        }, "DirectorServer").start()
    }

    private fun handleClient(socket: Socket) {
        Thread({
            try {
                val reader = socket.getInputStream().bufferedReader()
                val line = reader.readLine() ?: return@Thread
                val os = socket.getOutputStream()

                if (line.contains("GET /stream.mjpg")) {
                    val header = ("HTTP/1.1 200 OK\r\n" +
                            "Content-Type: multipart/x-mixed-replace; boundary=--frame\r\n" +
                            "Cache-Control: no-cache\r\n" +
                            "Connection: close\r\n\r\n").toByteArray()
                    os.write(header)
                    os.flush()
                    clientStreams.add(os)
                } else {
                    val html = """
                        <!DOCTYPE html>
                        <html>
                        <head>
                            <meta name="viewport" content="width=device-width, initial-scale=1">
                            <title>Lumix Director Monitor</title>
                            <style>
                                body { margin:0; background:#000; display:flex; flex-direction:column; align-items:center; justify-content:center; height:100vh; overflow:hidden; font-family:sans-serif; }
                                img { max-width:100vw; max-height:92vh; object-fit:contain; }
                                .badge { position:absolute; top:12px; left:16px; background:rgba(20,20,20,0.8); color:#00E676; padding:6px 12px; border-radius:4px; font-weight:bold; font-size:12px; letter-spacing:1px; }
                            </style>
                        </head>
                        <body>
                            <div class="badge">● LIVE DIRECTOR FEED</div>
                            <img src="/stream.mjpg" />
                        </body>
                        </html>
                    """.trimIndent()
                    val response = ("HTTP/1.1 200 OK\r\n" +
                            "Content-Type: text/html\r\n" +
                            "Content-Length: ${html.toByteArray().size}\r\n" +
                            "Connection: close\r\n\r\n" + html).toByteArray()
                    os.write(response)
                    os.flush()
                    socket.close()
                }
            } catch (_: Exception) {
                try { socket.close() } catch (_: Exception) {}
            }
        }, "DirectorClient").start()
    }

    fun pushFrame(data: ByteArray, offset: Int, length: Int) {
        if (!isRunning || clientStreams.isEmpty()) return

        val header = ("\r\n--frame\r\n" +
                "Content-Type: image/jpeg\r\n" +
                "Content-Length: $length\r\n\r\n").toByteArray()

        val deadStreams = mutableListOf<OutputStream>()
        for (os in clientStreams) {
            try {
                os.write(header)
                os.write(data, offset, length)
                os.flush()
            } catch (_: Exception) {
                deadStreams.add(os)
            }
        }
        clientStreams.removeAll(deadStreams)
    }

    fun stop() {
        isRunning = false
        try {
            for (os in clientStreams) {
                try { os.close() } catch (_: Exception) {}
            }
            clientStreams.clear()
            serverSocket?.close()
            serverSocket = null
        } catch (_: Exception) {}
    }
}
