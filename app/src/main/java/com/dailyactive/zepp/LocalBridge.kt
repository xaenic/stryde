package com.dailyactive.zepp

import com.dailyactive.domain.PairingCode
import com.dailyactive.domain.WatchWorkout
import com.dailyactive.domain.ZeppBridgeProtocol
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.ArrayDeque
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * A tiny HTTP server on 127.0.0.1 that the Zepp phone app's Side Service (watch-zepp/app-side)
 * calls to exchange data with Stryde. It never listens on a network interface: only apps on this
 * phone can connect, and every request must carry the pairing code shown in Settings → Watches.
 * There are no CORS headers, so a web page in a browser can't read anything back either.
 */
class LocalBridge(
    private val port: Int = DEFAULT_PORT,
    private val code: () -> String?,
    private val handler: Handler,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    interface Handler {
        /** JSON for GET /v1/summary. */
        fun summary(): String

        /** Saves the workouts and returns the ids Stryde now has (new or already saved). */
        fun importWorkouts(workouts: List<WatchWorkout>): List<String>
    }

    data class Response(val status: Int, val body: String)

    @Volatile private var server: ServerSocket? = null
    private var workers: ExecutorService? = null
    private val failures = ArrayDeque<Long>()

    val running: Boolean get() = server?.isClosed == false
    val boundAddress: InetAddress? get() = server?.inetAddress
    val localPort: Int get() = server?.localPort ?: -1

    /** Binds to the loopback address. Throws if the port is taken (another app, or an old instance). */
    @Synchronized
    fun start() {
        if (running) return
        val socket = ServerSocket()
        socket.reuseAddress = true
        // Zepp connects to 127.0.0.1. Android's default loopback is IPv6 (::1).
        socket.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 8)
        check(socket.inetAddress.isLoopbackAddress) { "Bridge must only listen on loopback" }
        val pool = Executors.newFixedThreadPool(2) { r -> Thread(r, "stryde-bridge").apply { isDaemon = true } }
        server = socket
        workers = pool
        Thread({ acceptLoop(socket, pool) }, "stryde-bridge-accept").apply { isDaemon = true }.start()
    }

    @Synchronized
    fun stop() {
        try {
            server?.close()
        } catch (_: java.io.IOException) {
            // Already closed.
        }
        workers?.shutdownNow()
        server = null
        workers = null
    }

    private fun acceptLoop(socket: ServerSocket, pool: ExecutorService) {
        while (!socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (_: SocketException) {
                return // closed by stop()
            }
            try {
                pool.execute { serve(client) }
            } catch (_: RejectedExecutionException) {
                client.close() // stopping: drop the connection
            }
        }
    }

    private fun serve(client: Socket) = client.use { s ->
        s.soTimeout = 5_000
        val response = try {
            val request = readRequest(s.getInputStream())
            if (request == null) Response(400, error("bad_request")) else handle(request)
        } catch (_: java.net.SocketTimeoutException) {
            Response(408, error("timeout"))
        } catch (e: Exception) {
            Response(500, error("internal"))
        }
        runCatching { s.getOutputStream().apply { write(encode(response)); flush() } }
    }

    data class Request(val method: String, val path: String, val headers: Map<String, String>, val body: String)

    /** Routing and checks, separate from the socket so tests can call it directly. */
    fun handle(request: Request): Response {
        val host = request.headers["host"]?.substringBefore(':')?.lowercase()
        // A browser tricked by DNS rebinding sends its own hostname here: refuse it.
        if (host != null && host !in LOOPBACK_HOSTS) return Response(403, error("forbidden"))
        if (lockedOut()) return Response(429, error("too_many_attempts"))
        if (!PairingCode.matches(code(), PairingCode.fromAuthorization(request.headers["authorization"]))) {
            recordFailure()
            return Response(401, error("bad_code"))
        }
        val path = request.path.substringBefore('?')
        return when {
            request.method == "GET" && path == "/v1/summary" -> Response(200, handler.summary())
            request.method == "POST" && path == "/v1/workouts" -> {
                val workouts = try {
                    ZeppBridgeProtocol.parseUpload(request.body, clock())
                } catch (_: IllegalArgumentException) {
                    return Response(400, error("bad_request"))
                }
                Response(200, ZeppBridgeProtocol.encode(com.dailyactive.domain.WatchAccepted(handler.importWorkouts(workouts))))
            }
            path == "/v1/summary" || path == "/v1/workouts" -> Response(405, error("method_not_allowed"))
            else -> Response(404, error("not_found"))
        }
    }

    @Synchronized
    private fun lockedOut(): Boolean {
        val now = clock()
        while (failures.isNotEmpty() && now - failures.peekFirst()!! > LOCKOUT_WINDOW_MS) failures.removeFirst()
        return failures.size >= MAX_FAILURES
    }

    @Synchronized
    private fun recordFailure() {
        failures.addLast(clock())
    }

    companion object {
        /** Fixed so the watch app never needs an address typed in (watch-zepp/shared/bridge.js). */
        const val DEFAULT_PORT = 47630
        const val MAX_BODY_BYTES = 256 * 1024
        private const val MAX_HEAD_BYTES = 8 * 1024
        private const val MAX_FAILURES = 10
        private const val LOCKOUT_WINDOW_MS = 60_000L
        private val LOOPBACK_HOSTS = setOf("127.0.0.1", "localhost", "[::1]")

        private fun error(code: String) = """{"error":"$code"}"""

        /** Reads one HTTP/1.x request, or null when it's malformed or too large. */
        fun readRequest(input: InputStream): Request? {
            val head = readHead(input) ?: return null
            val lines = head.split("\r\n")
            val parts = lines.first().split(' ')
            if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) return null
            val headers = lines.drop(1).filter { ':' in it }.associate { line ->
                line.substringBefore(':').trim().lowercase() to line.substringAfter(':').trim()
            }
            val length = headers["content-length"]?.let { it.toIntOrNull() ?: return null } ?: 0
            if (length < 0 || length > MAX_BODY_BYTES) return null
            val body = ByteArray(length)
            var read = 0
            while (read < length) {
                val n = input.read(body, read, length - read)
                if (n < 0) return null
                read += n
            }
            return Request(parts[0].uppercase(), parts[1], headers, String(body, Charsets.UTF_8))
        }

        private fun readHead(input: InputStream): String? {
            val out = ByteArrayOutputStream()
            var matched = 0
            val end = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte())
            while (true) {
                val b = input.read()
                if (b < 0) return null
                out.write(b)
                if (out.size() > MAX_HEAD_BYTES) return null
                matched = if (b.toByte() == end[matched]) matched + 1 else if (b.toByte() == end[0]) 1 else 0
                if (matched == 4) return out.toString(Charsets.UTF_8.name()).removeSuffix("\r\n\r\n")
            }
        }

        fun encode(response: Response): ByteArray {
            val body = response.body.toByteArray(Charsets.UTF_8)
            val reason = when (response.status) {
                200 -> "OK"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 403 -> "Forbidden"; 404 -> "Not Found"
                405 -> "Method Not Allowed"; 408 -> "Request Timeout"; 429 -> "Too Many Requests"; else -> "Error"
            }
            val head = "HTTP/1.1 ${response.status} $reason\r\n" +
                "Content-Type: application/json; charset=utf-8\r\n" +
                "Content-Length: ${body.size}\r\n" +
                "Cache-Control: no-store\r\n" +
                "Connection: close\r\n\r\n"
            return head.toByteArray(Charsets.US_ASCII) + body
        }
    }
}
