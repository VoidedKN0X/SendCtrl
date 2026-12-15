package com.vknxworks.sendctrl.net

import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicLong
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/** An outgoing transfer while it runs. */
internal class Sending(@Volatile var transfer: Transfer) {
    @Volatile var cancelled = false
        private set
    @Volatile var call: HttpCall? = null
    val stop = CompletableFuture<Unit>()

    fun cancel() {
        cancelled = true
        stop.complete(Unit)
        call?.cancel()
    }
}

/**
 * The sending side: prepare-upload (with the PIN when the receiver asks for one), then each accepted file in turn,
 * with progress; cancel tells the receiver. Protocol v1 devices get the v1 routes.
 */
internal object Sender {
    fun start(e: Engine, to: Device, items: List<Item>): String {
        val id = "send-${UUID.randomUUID().toString().replace("-", "")}"
        val ids = items.map { UUID.randomUUID().toString() }
        val t = Transfer(
            id = id, incoming = false, peer = to,
            files = items.zip(ids).map { (i, fid) -> TFile(fid, i.name, i.size, i.mime) },
            state = TransferState.WAITING,
            message = items.singleOrNull()?.preview,
        )
        val s = Sending(t)
        e.sends[id] = s
        e.pool.execute {
            try {
                run(e, s, to, items, ids)
            } catch (ex: Throwable) {
                end(e, s, TransferState.FAILED, ex.message)
            } finally {
                e.sends.remove(id)
            }
        }
        return id
    }

    private fun emit(e: Engine, s: Sending) = e.emit(Event.TransferUpdate(s.transfer))

    private fun end(e: Engine, s: Sending, state: TransferState, error: String? = null) {
        s.transfer = s.transfer.copy(state = state, error = error, ended = System.currentTimeMillis())
        emit(e, s)
    }

    private fun sha256(i: Item): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        i.stream().use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    private fun file(s: Sending, idx: Int, f: (TFile) -> TFile) {
        s.transfer = s.transfer.copy(files = s.transfer.files.mapIndexed { i, x -> if (i == idx) f(x) else x })
    }

    private fun run(e: Engine, s: Sending, to: Device, items: List<Item>, ids: List<String>) {
        val cfg = e.config
        val v1 = to.isV1
        emit(e, s)

        val files = LinkedHashMap<String, FileDto>()
        for ((i, fid) in items.zip(ids)) {
            if (s.cancelled) return end(e, s, TransferState.CANCELLED)
            files[fid] = FileDto(
                id = fid,
                fileName = i.name,
                size = i.size,
                fileType = if (v1) Dto.v1FileType(i.mime) else i.mime,
                sha256 = if (cfg.createChecksums && !v1) sha256(i) else null,
                preview = i.preview,
                metadata = if (!v1 && i.modified != null) FileMetadata(modified = i.modified) else null,
            )
        }

        val expected = if (to.https && Tls.isCertFingerprint(to.fingerprint)) to.fingerprint else null
        val scheme = if (to.https) "https" else "http"
        val host = if (to.ip.contains(':')) "[${to.ip}]" else to.ip
        val base = "$scheme://$host:${to.port}/api/localsend/${if (v1) "v1" else "v2"}"
        val body = Dto.json.encodeToString(PrepareUploadRequest.serializer(), PrepareUploadRequest(e.info().copy(announce = null, announcement = null), files))

        fun call(timeoutMs: Int = 120_000) = HttpCall(e.identity, expected, readTimeoutMs = timeoutMs).also { s.call = it }

        /** Withdraws the request on the receiver (it may be showing it). */
        fun tellCancel(sessionId: String?) {
            val q = if (v1 || sessionId.isNullOrEmpty()) "" else "?sessionId=${Http.enc(sessionId)}"
            runCatching { HttpCall(e.identity, expected, readTimeoutMs = 5000).execute("POST", "$base/cancel$q") }
        }

        // prepare-upload, asking for the PIN as often as the receiver wants it.
        var pin: String? = null
        var sessionId = ""
        var tokens: Map<String, String>
        while (true) {
            var url = "$base/${if (v1) "send-request" else "prepare-upload"}"
            if (pin != null) url += "?pin=${Http.enc(pin)}"
            if (s.cancelled) return end(e, s, TransferState.CANCELLED)
            // The receiver may wait up to 10 minutes for you to accept.
            val res = try {
                call(Server.DECIDE_TIMEOUT_MS.toInt() + 60_000).execute("POST", url, Body.bytes(body.toByteArray(), "application/json"))
            } catch (ex: HttpException) {
                if (s.cancelled) {
                    tellCancel(null)
                    return end(e, s, TransferState.CANCELLED)
                }
                return end(e, s, TransferState.FAILED, ex.message)
            }
            when (res.status) {
                200 -> {
                    try {
                        if (v1) {
                            tokens = Dto.json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), res.text())
                        } else {
                            val r = Dto.json.decodeFromString(PrepareUploadResponse.serializer(), res.text())
                            sessionId = r.sessionId
                            tokens = r.files
                        }
                    } catch (ex: Exception) {
                        return end(e, s, TransferState.FAILED, ex.message)
                    }
                    break
                }
                // Nothing to transfer: a message was shown, or nothing was wanted.
                204 -> {
                    val message = s.transfer.message != null
                    s.transfer = s.transfer.copy(files = s.transfer.files.map { if (message) it.copy(state = FileState.DONE, done = it.size) else it.copy(state = FileState.SKIPPED) })
                    return end(e, s, if (message) TransferState.FINISHED else TransferState.DECLINED)
                }
                401 -> {
                    val reply = CompletableFuture<String?>()
                    e.emit(Event.PinNeeded(to.alias, pin != null, reply))
                    var answer: String? = null
                    var answered = false
                    while (!answered) {
                        if (s.cancelled) break
                        try {
                            answer = reply.get(500, TimeUnit.MILLISECONDS)
                            answered = true
                        } catch (_: TimeoutException) {
                        }
                    }
                    if (answer.isNullOrEmpty()) return end(e, s, TransferState.CANCELLED)
                    pin = answer
                }
                403 -> return end(e, s, TransferState.DECLINED)
                409 -> return end(e, s, TransferState.FAILED, "busy")
                429 -> return end(e, s, TransferState.FAILED, "too-many-pins")
                else -> return end(e, s, TransferState.FAILED, "HTTP ${res.status}")
            }
        }

        s.transfer = s.transfer.copy(
            files = s.transfer.files.map { if (it.id in tokens) it else it.copy(state = FileState.SKIPPED) },
            state = TransferState.RUNNING,
            started = System.currentTimeMillis(),
        )
        emit(e, s)

        var peerStopped = false
        var error: String? = null
        for ((idx, item) in items.withIndex()) {
            val fid = ids[idx]
            val token = tokens[fid] ?: continue
            if (s.cancelled) break
            file(s, idx) { it.copy(state = FileState.RUNNING) }
            emit(e, s)
            var url = "$base/${if (v1) "send" else "upload"}?fileId=${Http.enc(fid)}&token=${Http.enc(token)}"
            if (!v1) url += "&sessionId=${Http.enc(sessionId)}"
            val sent = AtomicLong(0)
            var lastEmit = 0L
            val res = try {
                call().execute("POST", url, Body(item.size, "application/octet-stream") { item.stream() }, sent = { n ->
                    sent.set(n)
                    val now = System.currentTimeMillis()
                    if (now - lastEmit >= 200) {
                        lastEmit = now
                        file(s, idx) { it.copy(done = minOf(n, item.size)) }
                        emit(e, s)
                    }
                })
            } catch (ex: HttpException) {
                if (s.cancelled) {
                    tellCancel(sessionId)
                    file(s, idx) { it.copy(state = FileState.FAILED) }
                    return end(e, s, TransferState.CANCELLED)
                }
                file(s, idx) { it.copy(state = FileState.FAILED) }
                error = ex.message
                // A dropped connection mostly means the receiver stopped.
                peerStopped = generateSequence(ex as Throwable) { it.cause }.any { it is java.net.SocketException || it is javax.net.ssl.SSLException || it is java.io.EOFException }
                if (peerStopped) break
                emit(e, s)
                continue
            }
            when {
                res.ok -> file(s, idx) { it.copy(state = FileState.DONE, done = item.size) }
                res.status == 403 || res.status == 404 -> {
                    // The receiver ended the session (cancelled on its side).
                    file(s, idx) { it.copy(state = FileState.FAILED) }
                    peerStopped = true
                }
                else -> {
                    file(s, idx) { it.copy(state = FileState.FAILED) }
                    error = "HTTP ${res.status}"
                }
            }
            if (peerStopped) break
            emit(e, s)
        }
        if (s.cancelled) {
            tellCancel(sessionId)
            return end(e, s, TransferState.CANCELLED)
        }
        if (peerStopped) {
            s.transfer = s.transfer.copy(files = s.transfer.files.map { if (it.state == FileState.WAITING) it.copy(state = FileState.FAILED) else it })
            return end(e, s, TransferState.CANCELLED_BY_PEER, error)
        }
        val failed = s.transfer.files.any { it.state == FileState.FAILED }
        end(e, s, if (failed) TransferState.FAILED else TransferState.FINISHED, error)
    }
}
