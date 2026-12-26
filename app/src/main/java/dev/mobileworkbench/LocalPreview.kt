package dev.mobileworkbench

import dev.mobileworkbench.engine.ProjectBoundary
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Each preview gets a new port and a 192-bit path. No file index or arbitrary project reads. */
class LocalPreview(private val root: File) : Closeable {
    private val web = mapOf("html" to "text/html", "htm" to "text/html", "css" to "text/css",
        "js" to "text/javascript", "mjs" to "text/javascript", "json" to "application/json",
        "svg" to "image/svg+xml", "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg",
        "ico" to "image/x-icon", "webp" to "image/webp", "gif" to "image/gif", "woff" to "font/woff",
        "woff2" to "font/woff2", "ttf" to "font/ttf", "wasm" to "application/wasm", "avif" to "image/avif")
    private val key = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it.toInt() and 255) }
    private val prefix = "/$key/"
    private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val host = "127.0.0.1:" + server.localPort
    val url = "http://$host$prefix"
    private val pool = ThreadPoolExecutor(2, 5, 10, TimeUnit.SECONDS, ArrayBlockingQueue(18))
    init {
        thread(isDaemon = true, name = "pocket-preview") {
            while (!server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                try {
                    pool.execute { runCatching { client.use(::serve) } }
                } catch (_: Exception) { runCatching { client.close() } }
            }
        }
    }
    private fun serve(socket: Socket) {
        socket.soTimeout = 3000
        val stream = socket.getInputStream().buffered()
        val header = StringBuilder()
        while (!header.endsWith("\r\n\r\n")) {
            val c = stream.read()
            if (c < 0 || header.length >= 8192) return
            header.append(c.toChar())
        }
        val lines = header.toString().split("\r\n")
        val request = lines.first().split(' ')
        val out = socket.getOutputStream().buffered()
        fun reply(status: String, mime: String = "text/plain", bytes: ByteArray = byteArrayOf()) {
            val csp = "default-src 'none'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; " +
                "font-src 'self' data:; connect-src 'self'; media-src 'self' blob:; frame-ancestors 'none'; base-uri 'none'; form-action 'none'; worker-src 'none'"
            out.write(("HTTP/1.1 $status\r\nContent-Type: $mime\r\nContent-Length: " + bytes.size +
                "\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n" +
                "Referrer-Policy: no-referrer\r\nCross-Origin-Resource-Policy: same-origin\r\n" +
                "Content-Security-Policy: $csp\r\n\r\n").toByteArray())
            if (request.first() != "HEAD") out.write(bytes)
            out.flush()
        }
        if (request.size != 3 || request[0] !in setOf("GET","HEAD")) return reply("405 Method Not Allowed")
        val hosts = lines.filter { it.startsWith("Host:", true) }
        val raw = request[1].substringBefore('?')
        if (hosts.singleOrNull()?.substringAfter(':')?.trim() != host || !raw.startsWith(prefix)) return reply("403 Forbidden")
        val path = runCatching { URLDecoder.decode(raw.removePrefix(prefix).replace("+","%2B"), "UTF-8") }.getOrNull()
            ?: return reply("400 Bad Request")
        val file = runCatching {
            require(path.split('/').none { it.startsWith('.') })
            ProjectBoundary.resolve(root, if (path.isEmpty() || path.endsWith('/')) path + "index.html" else path)
        }.getOrNull() ?: return reply("403 Forbidden")
        val mime = web[file.extension.lowercase()] ?: return reply("403 Forbidden")
        if (!file.isFile || file.length() > 2_097_152L) return reply("404 Not Found")
        reply("200 OK", if (mime.startsWith("text/")) "$mime; charset=utf-8" else mime, file.readBytes())
    }
    override fun close() {
        server.close()
        pool.shutdownNow()
    }
}
