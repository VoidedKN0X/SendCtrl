package com.vknxworks.sendctrl.net

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

/**
 * A small HTTP/1.1 server and client, just what LocalSend needs: JSON requests and responses, file bodies streamed
 * both ways (Content-Length or chunked), keep-alive, and TLS with this device's certificate on both sides.
 */
object Http {
    const val JSON_LIMIT = 32 * 1024 * 1024
    private const val HEADER_LIMIT = 64 * 1024

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun parseQuery(q: String?): Map<String, String> {
        if (q.isNullOrEmpty()) return emptyMap()
        return q.split('&').filter { it.isNotEmpty() }.associate { part ->
            val i = part.indexOf('=')
            val k = if (i < 0) part else part.substring(0, i)
            val v = if (i < 0) "" else part.substring(i + 1)
            dec(k) to dec(v)
        }
    }

    private fun dec(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    fun reason(code: Int) = when (code) {
        200 -> "OK"; 204 -> "No Content"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 403 -> "Forbidden"
        404 -> "Not Found"; 409 -> "Conflict"; 413 -> "Payload Too Large"; 422 -> "Unprocessable Entity"
        429 -> "Too Many Requests"; 500 -> "Internal Server Error"; else -> "Status"
    }

    /** One line ending in CRLF (or LF), without it; null at the end of the stream. */
    internal fun readLine(input: InputStream, limit: Int = HEADER_LIMIT): String? {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toString("ISO-8859-1")
            if (b == '\n'.code) break
            out.write(b)
            if (out.size() > limit) throw IOException("line too long")
        }
        val s = out.toString("ISO-8859-1")
        return if (s.endsWith("\r")) s.dropLast(1) else s
    }

    internal fun readHeaders(input: InputStream): Map<String, String> {
        val h = HashMap<String, String>()
        var total = 0
        while (true) {
            val line = readLine(input) ?: throw EOFException()
            if (line.isEmpty()) return h
            total += line.length
            if (total > HEADER_LIMIT || h.size > 100) throw IOException("headers too large")
            val i = line.indexOf(':')
            if (i > 0) h[line.substring(0, i).trim().lowercase(Locale.ROOT)] = line.substring(i + 1).trim()
        }
    }

    /** A message body: Content-Length bytes, chunked, or (responses only) until the connection closes. */
    internal fun body(input: InputStream, headers: Map<String, String>, untilClose: Boolean): InputStream {
        if (headers["transfer-encoding"]?.lowercase()?.contains("chunked") == true) return ChunkedInput(input)
        val len = headers["content-length"]?.toLongOrNull()
        return when {
            len != null -> LimitedInput(input, len)
            untilClose -> input
            else -> LimitedInput(input, 0)
        }
    }

    fun readAll(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > limit) throw IOException("body too large")
        }
        return out.toByteArray()
    }
}

internal class LimitedInput(private val inner: InputStream, private var left: Long) : InputStream() {
    val finished get() = left == 0L
    override fun read(): Int {
        if (left <= 0) return -1
        val b = inner.read()
        if (b < 0) throw EOFException("body cut short")
        left--
        return b
    }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (left <= 0) return -1
        val n = inner.read(b, off, minOf(len.toLong(), left).toInt())
        if (n < 0) throw EOFException("body cut short")
        left -= n
        return n
    }
}

internal class ChunkedInput(private val inner: InputStream) : InputStream() {
    private var left = 0L
    var finished = false
        private set

    private fun next(): Boolean {
        if (finished) return false
        if (left == 0L) {
            val line = Http.readLine(inner) ?: throw EOFException()
            left = line.substringBefore(';').trim().toLong(16)
            if (left == 0L) {
                // Trailers, then the empty line.
                while (true) {
                    val t = Http.readLine(inner) ?: break
                    if (t.isEmpty()) break
                }
                finished = true
                return false
            }
        }
        return true
    }

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (!next()) return -1
        val n = inner.read(b, off, minOf(len.toLong(), left).toInt())
        if (n < 0) throw EOFException("chunk cut short")
        left -= n
        if (left == 0L) Http.readLine(inner)
        return n
    }
}

class HttpRequest(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    val body: InputStream,
    /** The client's address (IPv4 as text). */
    val peer: String,
    val tls: Boolean,
    /** The fingerprint of the client's certificate, when it showed one. */
    val certFingerprint: String?,
    internal val socket: Socket,
    private val peerCheck: () -> Boolean = { false },
) {
    /** True when the client hung up while waiting for the answer (its request was fully read). */
    fun peerClosed(): Boolean = peerCheck()

    fun readBody(limit: Int = Http.JSON_LIMIT): ByteArray = Http.readAll(body, limit)

    /** Closes the connection (stops an upload that's still coming in). */
    fun abort() {
        runCatching { socket.close() }
    }
}

class HttpResponse(
    val status: Int,
    val body: ByteArray = ByteArray(0),
    val contentType: String? = null,
    /** A streamed body of [length] bytes instead of [body]. */
    val stream: (() -> InputStream)? = null,
    val length: Long = body.size.toLong(),
    val extraHeaders: Map<String, String> = emptyMap(),
) {
    companion object {
        fun status(code: Int, message: String = ""): HttpResponse =
            if (message.isEmpty()) HttpResponse(code) else HttpResponse(code, """{"message":${Dto.json.encodeToString(kotlinx.serialization.serializer<String>(), message)}}""".toByteArray(), "application/json")

        fun json(text: String) = HttpResponse(200, text.toByteArray(Charsets.UTF_8), "application/json")
    }
}

/** Serves [handler] on [port] until [close]. With [tls], over TLS with the device certificate. */
class HttpServer(
    port: Int,
    loopbackOnly: Boolean,
    private val tls: javax.net.ssl.SSLContext?,
    private val handler: (HttpRequest) -> HttpResponse,
) {
    private val server: ServerSocket
    private val pool: ExecutorService = Executors.newCachedThreadPool { r -> Thread(r, "sendctrl-http").apply { isDaemon = true } }
    private val open = AtomicInteger(0)
    private val sockets = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Socket, Boolean>())
    @Volatile private var closed = false
    val port: Int

    init {
        val addr = if (loopbackOnly) InetAddress.getByName("127.0.0.1") else InetAddress.getByName("0.0.0.0")
        server = if (tls != null) {
            (tls.serverSocketFactory.createServerSocket() as SSLServerSocket).apply { wantClientAuth = true }
        } else {
            ServerSocket()
        }
        server.reuseAddress = true
        server.bind(InetSocketAddress(addr, port), 64)
        this.port = server.localPort
        Thread({ acceptLoop() }, "sendctrl-accept").apply { isDaemon = true }.start()
    }

    private fun acceptLoop() {
        while (!closed) {
            val s = try {
                server.accept()
            } catch (e: IOException) {
                if (closed) return
                Thread.sleep(200)
                continue
            }
            if (open.get() >= 128) {
                runCatching { s.close() }
                continue
            }
            open.incrementAndGet()
            sockets.add(s)
            pool.execute {
                try {
                    serve(s)
                } catch (_: Throwable) {
                } finally {
                    runCatching { s.close() }
                    sockets.remove(s)
                    open.decrementAndGet()
                }
            }
        }
    }

    private fun serve(s: Socket) {
        s.tcpNoDelay = true
        var certFp: String? = null
        if (s is SSLSocket) {
            s.soTimeout = 10_000
            s.startHandshake()
            certFp = runCatching { s.session.peerCertificates.firstOrNull()?.encoded?.let(Tls::fingerprint) }.getOrNull()
        }
        // Idle connections and stalled uploads end after a while.
        s.soTimeout = 120_000
        val input = BufferedInputStream(s.getInputStream(), 64 * 1024)
        val output = BufferedOutputStream(s.getOutputStream(), 64 * 1024)
        val peer = (s.inetAddress?.hostAddress ?: "").removePrefix("::ffff:")
        while (!closed) {
            val line = Http.readLine(input) ?: return
            if (line.isEmpty()) continue
            val parts = line.split(' ')
            if (parts.size < 3) return
            val headers = Http.readHeaders(input)
            val uri = runCatching { URI(parts[1]) }.getOrNull() ?: return
            val body = Http.body(input, headers, untilClose = false)
            val req = HttpRequest(parts[0].uppercase(Locale.ROOT), uri.rawPath ?: "/", Http.parseQuery(uri.rawQuery), headers, body, peer, s is SSLSocket, certFp, s) {
                peerClosed(s, input)
            }
            val res = try {
                handler(req)
            } catch (e: Throwable) {
                if (s.isClosed) return
                HttpResponse.status(500)
            }
            if (s.isClosed) return
            // The body wasn't read to the end: this connection can't carry another request.
            val drained = when (body) {
                is LimitedInput -> body.finished
                is ChunkedInput -> body.finished
                else -> true
            }
            val keepAlive = drained && headers["connection"]?.lowercase() != "close"
            write(output, res, keepAlive)
            if (!keepAlive) return
        }
    }

    /** Peeks for the end of the stream without taking a byte away. */
    private fun peerClosed(s: Socket, input: BufferedInputStream): Boolean {
        if (s.isClosed) return true
        return try {
            s.soTimeout = 50
            input.mark(1)
            val b = input.read()
            if (b >= 0) input.reset()
            b < 0
        } catch (_: java.net.SocketTimeoutException) {
            false
        } catch (_: IOException) {
            true
        } finally {
            runCatching { s.soTimeout = 120_000 }
        }
    }

    private fun write(out: OutputStream, res: HttpResponse, keepAlive: Boolean) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(res.status).append(' ').append(Http.reason(res.status)).append("\r\n")
        if (res.status != 204) sb.append("Content-Length: ").append(res.length).append("\r\n")
        res.contentType?.let { sb.append("Content-Type: ").append(it).append("\r\n") }
        res.extraHeaders.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
        sb.append("Connection: ").append(if (keepAlive) "keep-alive" else "close").append("\r\n\r\n")
        out.write(sb.toString().toByteArray(Charsets.UTF_8))
        val stream = res.stream
        if (stream != null) {
            stream().use { it.copyTo(out, 128 * 1024) }
        } else if (res.status != 204) {
            out.write(res.body)
        }
        out.flush()
    }

    fun close() {
        closed = true
        runCatching { server.close() }
        sockets.forEach { runCatching { it.close() } }
        pool.shutdownNow()
    }
}

class HttpException(message: String, cause: Throwable? = null) : IOException(message, cause)

class ClientResponse(val status: Int, val body: ByteArray, val peerFingerprint: String?) {
    val ok get() = status in 200..299
    fun text() = body.toString(Charsets.UTF_8)
}

/** A request body: bytes, or [length] bytes read from [open]. [sent] is told how much went out. */
class Body(val length: Long, val contentType: String, val open: () -> InputStream) {
    companion object {
        fun bytes(b: ByteArray, type: String) = Body(b.size.toLong(), type) { b.inputStream() }
    }
}

/**
 * One HTTP(S) request per connection. With HTTPS this device's certificate goes along as client certificate,
 * and [expected] pins the server's fingerprint. [cancel] stops it from another thread.
 */
class HttpCall(
    private val identity: Identity,
    private val expected: String?,
    private val connectTimeoutMs: Int = 8000,
    private val readTimeoutMs: Int = 120_000,
) {
    @Volatile private var socket: Socket? = null
    @Volatile var cancelled = false
        private set

    fun cancel() {
        cancelled = true
        runCatching { socket?.close() }
    }

    fun execute(method: String, url: String, body: Body? = null, sent: ((Long) -> Unit)? = null, limit: Int = Http.JSON_LIMIT): ClientResponse {
        val uri = URI(url)
        val https = uri.scheme == "https"
        val host = uri.host?.removePrefix("[")?.removeSuffix("]") ?: throw HttpException("no host")
        val port = if (uri.port > 0) uri.port else if (https) 443 else 80
        var s: Socket = Socket()
        socket = s
        try {
            if (cancelled) throw HttpException("cancelled")
            val addr = InetAddress.getByName(host)
            // On Android with a VPN, a LAN device is reached through the network it's on, not through the VPN.
            NetHooks.bindSocket?.invoke(s, addr)
            s.connect(InetSocketAddress(addr, port), connectTimeoutMs)
            s.tcpNoDelay = true
            s.soTimeout = readTimeoutMs
            var fp: String? = null
            if (https) {
                val ssl = Tls.context(identity, expected).socketFactory.createSocket(s, host, port, true) as SSLSocket
                s = ssl
                socket = ssl
                ssl.soTimeout = maxOf(connectTimeoutMs * 2, 5_000)
                ssl.startHandshake()
                ssl.soTimeout = readTimeoutMs
                fp = ssl.session.peerCertificates.firstOrNull()?.encoded?.let(Tls::fingerprint)
            }
            val out = BufferedOutputStream(s.getOutputStream(), 128 * 1024)
            val path = (uri.rawPath ?: "/").ifEmpty { "/" } + (uri.rawQuery?.let { "?$it" } ?: "")
            val sb = StringBuilder()
            sb.append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
            sb.append("Host: ").append(if (host.contains(':')) "[$host]" else host).append(':').append(port).append("\r\n")
            sb.append("User-Agent: SendCtrl\r\nConnection: close\r\n")
            if (body != null) {
                sb.append("Content-Type: ").append(body.contentType).append("\r\n")
                sb.append("Content-Length: ").append(body.length).append("\r\n")
            } else if (method == "POST") {
                sb.append("Content-Length: 0\r\n")
            }
            sb.append("\r\n")
            out.write(sb.toString().toByteArray(Charsets.UTF_8))
            if (body != null) {
                body.open().use { input ->
                    val buf = ByteArray(128 * 1024)
                    var total = 0L
                    while (total < body.length) {
                        val n = input.read(buf, 0, minOf(buf.size.toLong(), body.length - total).toInt())
                        if (n < 0) throw HttpException("the file got shorter while sending")
                        out.write(buf, 0, n)
                        total += n
                        sent?.invoke(total)
                    }
                }
            }
            out.flush()
            val input = BufferedInputStream(s.getInputStream(), 64 * 1024)
            val status = Http.readLine(input)?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: throw HttpException("no response")
            val headers = Http.readHeaders(input)
            val data = if (status == 204 || method == "HEAD") ByteArray(0) else Http.readAll(Http.body(input, headers, untilClose = true), limit)
            return ClientResponse(status, data, fp)
        } catch (e: IOException) {
            if (cancelled) throw HttpException("cancelled", e)
            throw if (e is HttpException) e else HttpException(describe(e), e)
        } finally {
            runCatching { s.close() }
        }
    }

    private fun describe(e: Throwable): String {
        val parts = generateSequence(e) { it.cause }.mapNotNull { it.message ?: it.javaClass.simpleName }.distinct().toList()
        return parts.joinToString(": ").ifEmpty { e.javaClass.simpleName }
    }

    companion object {
        /** Whether [e] means the other device couldn't be reached at all (as opposed to dropping mid-way). */
        fun isConnectFailure(e: Throwable): Boolean = generateSequence(e) { it.cause }.any { it is java.net.ConnectException || it is java.net.NoRouteToHostException }
    }
}

/** What the platform does to sockets before they're used (Android: put them on the LAN network when a VPN is on). */
object NetHooks {
    @Volatile var bindSocket: ((Socket, InetAddress) -> Unit)? = null
    @Volatile var bindDatagram: ((java.net.DatagramSocket) -> Unit)? = null
}
