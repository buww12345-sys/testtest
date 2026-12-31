package com.example.web

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight zero-dependency embedded HTTP server that serves the RoastLink
 * mobile web HMI from `assets/web/` and exposes `/api/...` endpoints on the LAN
 * so iPhones, tablets, or PCs on the same Wi-Fi can monitor & control the roaster.
 */
class LocalWebControlServer(
    private val context: Context,
    private val port: Int = DEFAULT_PORT,
    private val onGetState: () -> JSONObject,
    private val onApiAction: (path: String, body: JSONObject) -> JSONObject
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var workerPool: ExecutorService? = null

    val isRunning: Boolean
        get() = running.get()

    fun start(): Result<String> {
        if (running.get()) {
            return Result.success(resolvePrimaryUrl())
        }
        return runCatching {
            val ss = ServerSocket(port)
            ss.reuseAddress = true
            serverSocket = ss
            workerPool = Executors.newFixedThreadPool(6)
            running.set(true)

            acceptThread = Thread({
                while (running.get()) {
                    try {
                        val client = ss.accept()
                        client.soTimeout = 5000
                        workerPool?.execute { handleClient(client) }
                    } catch (_: Exception) {
                        if (!running.get()) break
                    }
                }
            }, "RoastLink-WebServer").apply {
                isDaemon = true
                start()
            }
            resolvePrimaryUrl()
        }
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        workerPool?.shutdownNow()
        workerPool = null
        acceptThread = null
    }

    fun resolvePrimaryUrl(): String {
        val ip = findLanIpv4Address() ?: "127.0.0.1"
        return "http://$ip:$port"
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.use { sock ->
                val input = BufferedInputStream(sock.getInputStream())
                val output = sock.getOutputStream()

                val headerLine = readAsciiLine(input) ?: return
                val parts = headerLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val rawTarget = parts[1]
                val path = rawTarget.substringBefore('?').ifEmpty { "/" }

                var contentLength = 0
                while (true) {
                    val line = readAsciiLine(input) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        val key = line.substring(0, colon).trim().lowercase()
                        val value = line.substring(colon + 1).trim()
                        if (key == "content-length") {
                            contentLength = value.toIntOrNull()?.coerceIn(0, MAX_BODY_BYTES) ?: 0
                        }
                    }
                }

                if (method == "OPTIONS") {
                    writeResponse(output, 204, "No Content", "text/plain", ByteArray(0))
                    return
                }

                if (path.startsWith("/api/")) {
                    val jsonResponse = if (method == "GET" && path == "/api/state") {
                        onGetState()
                    } else if (method == "POST") {
                        val bodyBytes = ByteArray(contentLength)
                        var readTotal = 0
                        while (readTotal < contentLength) {
                            val r = input.read(bodyBytes, readTotal, contentLength - readTotal)
                            if (r <= 0) break
                            readTotal += r
                        }
                        val bodyText = if (readTotal > 0) String(bodyBytes, 0, readTotal, Charsets.UTF_8) else "{}"
                        val bodyJson = runCatching { JSONObject(bodyText) }.getOrElse { JSONObject() }
                        runCatching { onApiAction(path, bodyJson) }.getOrElse { err ->
                            JSONObject().put("ok", false).put("message", err.message ?: "伺服器內部錯誤")
                        }
                    } else {
                        JSONObject().put("ok", false).put("message", "Method not allowed")
                    }
                    writeResponse(
                        output = output,
                        status = 200,
                        reason = "OK",
                        contentType = "application/json; charset=utf-8",
                        body = jsonResponse.toString().toByteArray(Charsets.UTF_8)
                    )
                    return
                }

                // Serve static web HMI assets with strict path sanitization
                val sanitized = path.trimStart('/').ifEmpty { "index.html" }
                if (sanitized.contains("..") || sanitized.contains('\\')) {
                    writeResponse(output, 403, "Forbidden", "text/plain", "Forbidden".toByteArray())
                    return
                }
                val assetPath = "web/$sanitized"
                val bytes = runCatching {
                    context.assets.open(assetPath).use { it.readBytes() }
                }.getOrNull()

                if (bytes == null) {
                    writeResponse(output, 404, "Not Found", "text/plain", "Not Found".toByteArray())
                    return
                }

                writeResponse(output, 200, "OK", mimeTypeFor(sanitized), bytes)
            }
        } catch (_: Exception) {
            // Ignore dropped mobile browser sockets
        }
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        var b = input.read()
        if (b == -1) return null
        while (b != -1) {
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
            if (baos.size() > 8192) break
            b = input.read()
        }
        return baos.toString(Charsets.UTF_8.name())
    }

    private fun writeResponse(
        output: OutputStream,
        status: Int,
        reason: String,
        contentType: String,
        body: ByteArray
    ) {
        val headers = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Access-Control-Allow-Headers: Content-Type\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray(Charsets.US_ASCII))
        if (body.isNotEmpty()) {
            output.write(body)
        }
        output.flush()
    }

    private fun mimeTypeFor(filename: String): String = when {
        filename.endsWith(".html") -> "text/html; charset=utf-8"
        filename.endsWith(".css") -> "text/css; charset=utf-8"
        filename.endsWith(".js") -> "application/javascript; charset=utf-8"
        filename.endsWith(".json") -> "application/json; charset=utf-8"
        filename.endsWith(".png") -> "image/png"
        filename.endsWith(".svg") -> "image/svg+xml"
        else -> "application/octet-stream"
    }

    companion object {
        const val DEFAULT_PORT = 8080
        private const val MAX_BODY_BYTES = 1024 * 1024

        fun findLanIpv4Address(): String? {
            return runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
                val candidates = mutableListOf<String>()
                for (iface in interfaces) {
                    if (!iface.isUp || iface.isLoopback) continue
                    for (addr in iface.inetAddresses) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val host = addr.hostAddress ?: continue
                            if (host.startsWith("192.168.") || host.startsWith("10.") || host.startsWith("172.")) {
                                return host
                            }
                            candidates.add(host)
                        }
                    }
                }
                candidates.firstOrNull()
            }.getOrNull()
        }

        fun JSONArray.toRecipeSteps(): List<com.example.modbus.RecipeStep> {
            val out = mutableListOf<com.example.modbus.RecipeStep>()
            for (i in 0 until com.example.modbus.ModbusRegisterMap.RECIPE_STEP_COUNT) {
                val obj = optJSONObject(i)
                out.add(
                    com.example.modbus.RecipeStep(
                        stepNumber = i + 1,
                        sv = obj?.optInt("sv", 0) ?: 0,
                        timeSeconds = obj?.optInt("timeSeconds", 0) ?: 0,
                        airPercent = obj?.optInt("airPercent", 0) ?: 0
                    )
                )
            }
            return out
        }
    }
}
