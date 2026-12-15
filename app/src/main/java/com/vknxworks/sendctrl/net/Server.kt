package com.vknxworks.sendctrl.net

import kotlinx.serialization.builtins.serializer
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

internal class Session(
    val id: String,
    val senderIp: String,
    var pending: Boolean,
    var transfer: Transfer,
    val dtos: Map<String, FileDto>,
) {
    var tokens: Map<String, String> = emptyMap()
    var destination: String? = null
    var lastEmit = 0L
    @Volatile var cancelled = false
    /** Uploads coming in now, closed when the session is cancelled. */
    val uploads = HashSet<HttpRequest>()

    fun file(id: String, f: (TFile) -> TFile) {
        transfer = transfer.copy(files = transfer.files.map { if (it.id == id) f(it) else it })
    }
}

/**
 * The receiving side: LocalSend's routes (protocol v2.2, and the v1 routes old apps still use). One session at a
 * time, as the protocol says.
 *
 *     POST /api/localsend/v2/register          a device introduces itself (discovery)
 *     GET  /api/localsend/v{1,2}/info          who we are
 *     POST /api/localsend/v2/prepare-upload    a send request (metadata, optional ?pin=)
 *     POST /api/localsend/v2/upload            one file's bytes (?sessionId&fileId&token)
 *     POST /api/localsend/v2/cancel            the sender gives up (?sessionId)
 *     POST /api/localsend/v1/{register,send-request,send,cancel}   the same for protocol v1
 */
internal object Server {
    /** How long a request waits for Accept or Decline before it's declined. */
    const val DECIDE_TIMEOUT_MS = 10 * 60 * 1000L
    const val MAX_PIN_ATTEMPTS = 3

    private fun status(code: Int, msg: String = "") = HttpResponse.status(code, msg)

    fun route(e: Engine, req: HttpRequest): HttpResponse {
        val path = req.path.trimEnd('/')
        val m = req.method
        return when {
            m == "POST" && (path == "/api/localsend/v2/register" || path == "/api/localsend/v1/register") -> register(e, req)
            m == "GET" && (path == "/api/localsend/v2/info" || path == "/api/localsend/v1/info") -> HttpResponse.json(Dto.json.encodeToString(InfoDto.serializer(), e.infoBody()))
            m == "POST" && path == "/api/localsend/v2/prepare-upload" -> prepareUpload(e, req, v1 = false)
            m == "POST" && path == "/api/localsend/v1/send-request" -> prepareUpload(e, req, v1 = true)
            m == "POST" && path == "/api/localsend/v2/upload" -> upload(e, req, v1 = false)
            m == "POST" && path == "/api/localsend/v1/send" -> upload(e, req, v1 = true)
            m == "POST" && (path == "/api/localsend/v2/cancel" || path == "/api/localsend/v1/cancel") -> cancel(e, req)
            m == "GET" && (path == "" || path == "/index.html") && e.webSharing -> Web.index()
            m == "POST" && path == "/api/localsend/v2/prepare-download" -> Web.prepareDownload(e, req)
            m == "GET" && path == "/api/localsend/v2/download" -> Web.download(e, req)
            else -> status(404)
        }
    }

    /**
     * The claimed fingerprint, checked against the client certificate when there is one. Returns (fingerprint,
     * verified), or null when the claim doesn't match the certificate.
     */
    fun senderFingerprint(claimed: String, tls: Boolean, certFp: String?): Pair<String, Boolean>? = when {
        certFp != null -> if (claimed.isNotEmpty() && !claimed.equals(certFp, ignoreCase = true)) null else certFp to true
        !tls -> claimed to true
        // HTTPS without a client certificate (older apps): take the claim, but don't trust it.
        else -> claimed to false
    }

    private inline fun <reified T> parse(req: HttpRequest, s: kotlinx.serialization.KSerializer<T>): T? =
        runCatching { Dto.json.decodeFromString(s, req.readBody().toString(Charsets.UTF_8)) }.getOrNull()

    private fun register(e: Engine, req: HttpRequest): HttpResponse {
        val info = parse(req, InfoDto.serializer()) ?: return status(400, "Invalid body")
        val fp = senderFingerprint(info.fingerprint, req.tls, req.certFingerprint)
        if (fp != null && fp.second && fp.first.isNotEmpty()) e.addDevice(Device.fromInfo(info, req.peer, fp.first))
        return HttpResponse.json(Dto.json.encodeToString(InfoDto.serializer(), e.infoBody()))
    }

    fun checkPin(e: Engine, pin: String?, peer: String): HttpResponse? {
        val required = e.config.pin?.takeIf { it.isNotEmpty() } ?: return null
        synchronized(e.pinAttempts) {
            val n = e.pinAttempts[peer] ?: 0
            if (n >= MAX_PIN_ATTEMPTS) return status(429, "Too many requests")
            return when {
                pin == null -> status(401, "PIN required")
                pin == required -> {
                    e.pinAttempts.remove(peer)
                    null
                }
                else -> {
                    e.pinAttempts[peer] = n + 1
                    status(401, "Invalid PIN")
                }
            }
        }
    }

    private fun prepareUpload(e: Engine, req: HttpRequest, v1: Boolean): HttpResponse {
        checkPin(e, req.query["pin"], req.peer)?.let { return it }
        val body = parse(req, PrepareUploadRequest.serializer()) ?: return status(400, "Invalid body")
        if (body.files.isEmpty()) return status(400, "No files provided")
        val (fp, verified) = senderFingerprint(body.info.fingerprint, req.tls, req.certFingerprint)
            ?: return status(403, "Fingerprint does not match the client certificate")
        val info = if (v1) body.info.copy(version = "1.0") else body.info
        val sender = Device.fromInfo(info, req.peer, fp.ifEmpty { "ip:${req.peer}" })
        if (verified && fp.isNotEmpty()) e.addDevice(sender)
        val cfg = e.config

        // A message: the text is already here, nothing to transfer.
        Dto.messageOf(body.files)?.let { text ->
            if (cfg.saveHistory) runCatching { e.history?.addMessage(sender.alias, text) }
            e.emit(Event.Message(sender, text))
            return status(204)
        }

        val sessionId = UUID.randomUUID().toString()
        val files = body.files.values.sortedBy { it.fileName }
        val session = synchronized(e.lock) {
            if (e.session != null) return status(409, "Blocked by another session")
            Session(
                sessionId, req.peer, pending = true,
                transfer = Transfer(
                    id = sessionId, incoming = true, peer = sender,
                    files = files.map { TFile(it.id, it.fileName, it.size, it.fileType) },
                    state = TransferState.WAITING,
                ),
                dtos = body.files,
            ).also { e.session = it }
        }

        var armed = true
        try {
            val auto = when (cfg.quickSave) {
                QuickSave.ON -> true
                QuickSave.FAVORITES -> verified && fp in cfg.favorites
                QuickSave.OFF -> false
            }
            val decision = if (auto) {
                Decision(body.files.keys)
            } else {
                val future = CompletableFuture<Decision>()
                e.decisions[sessionId] = future
                e.emit(Event.Incoming(Request(sessionId, sender, verified, files)))
                val deadline = System.currentTimeMillis() + DECIDE_TIMEOUT_MS
                var d: Decision? = null
                while (d == null) {
                    if (session.cancelled) return status(403, "Cancelled by sender")
                    if (System.currentTimeMillis() > deadline) return status(403, "Rejected")
                    d = try {
                        future.get(1, TimeUnit.SECONDS)
                    } catch (_: TimeoutException) {
                        // The sender hung up while the request was showing: it's gone.
                        if (req.peerClosed()) return status(403, "Cancelled")
                        null
                    }
                }
                d
            }
            if (decision.accept.isEmpty()) return status(403, "Rejected")
            val accepted = decision.accept.filter { it in body.files }.toSet()
            val tokens = accepted.associateWith { UUID.randomUUID().toString() }
            val snapshot = synchronized(e.lock) {
                val s = e.session?.takeIf { it.id == sessionId } ?: return status(403, "Cancelled")
                s.tokens = tokens
                s.pending = false
                s.destination = decision.destination
                s.transfer = s.transfer.copy(
                    files = s.transfer.files.map { if (it.id in accepted) it else it.copy(state = FileState.SKIPPED) },
                    state = TransferState.RUNNING,
                    started = System.currentTimeMillis(),
                    destination = decision.destination,
                )
                s.transfer
            }
            armed = false
            e.emit(Event.TransferUpdate(snapshot))
            return if (v1) {
                HttpResponse.json(Dto.json.encodeToString(kotlinx.serialization.builtins.MapSerializer(String.serializer(), String.serializer()), tokens))
            } else {
                HttpResponse.json(Dto.json.encodeToString(PrepareUploadResponse.serializer(), PrepareUploadResponse(sessionId, tokens)))
            }
        } finally {
            if (armed) {
                // Declined, withdrawn or timed out: the request is gone.
                synchronized(e.lock) {
                    if (e.session?.let { it.id == sessionId && it.pending } == true) e.session = null
                }
                e.decisions.remove(sessionId)
                e.emit(Event.RequestGone(sessionId))
            }
        }
    }

    private fun upload(e: Engine, req: HttpRequest, v1: Boolean): HttpResponse {
        val fileId = req.query["fileId"]
        val token = req.query["token"]
        val sid = req.query["sessionId"]
        if (fileId == null || token == null || (!v1 && sid == null)) return status(400, "Missing parameters")
        // Claim the file.
        val claim = synchronized(e.lock) {
            val s = e.session?.takeIf { !it.pending && it.senderIp == req.peer && (sid == null || sid == it.id) }
                ?: return status(403, "Invalid token or IP address")
            if (s.tokens[fileId] != token) return status(403, "Invalid token or IP address")
            val tf = s.transfer.files.firstOrNull { it.id == fileId } ?: return status(403, "Invalid token or IP address")
            if (tf.state != FileState.WAITING) return status(409, "Blocked by another session")
            s.file(fileId) { it.copy(state = FileState.RUNNING) }
            s.uploads.add(req)
            Triple(s, s.dtos[fileId] ?: FileDto(fileId, tf.name, tf.size, tf.mime), s.destination)
        }
        val (s, dto, destination) = claim
        val verify = e.config.verifyChecksums
        var code = 200
        var saved: String? = null
        val target = try {
            e.storage.create(destination, Names.safeRelative(dto.fileName), dto.fileType, Names.parseTime(dto.metadata?.modified))
        } catch (ex: Exception) {
            null
        }
        if (target == null) {
            code = 500
        } else {
            val hasher = if (verify && dto.sha256 != null) MessageDigest.getInstance("SHA-256") else null
            try {
                val buf = ByteArray(128 * 1024)
                var written = 0L
                while (true) {
                    if (s.cancelled) throw java.io.IOException("cancelled")
                    val n = req.body.read(buf)
                    if (n < 0) break
                    target.output.write(buf, 0, n)
                    hasher?.update(buf, 0, n)
                    written += n
                    progress(e, s, fileId, written)
                }
                target.output.flush()
                val expected = dto.sha256?.trim()
                if (hasher != null && expected != null && !hasher.digest().joinToString("") { "%02x".format(it) }.equals(expected, ignoreCase = true)) {
                    target.abort()
                    code = 422
                } else {
                    saved = target.commit()
                }
            } catch (ex: Exception) {
                runCatching { target.abort() }
                code = if (s.cancelled) 403 else 500
            }
        }
        synchronized(e.lock) { s.uploads.remove(req) }
        finishFile(e, s, fileId, if (code == 200) FileState.DONE else FileState.FAILED, saved)
        return when (code) {
            200 -> status(200)
            422 -> status(422, "Checksum mismatch")
            else -> status(code)
        }
    }

    private fun progress(e: Engine, s: Session, fileId: String, done: Long) {
        val snap = synchronized(e.lock) {
            if (e.session !== s) return
            s.file(fileId) { it.copy(done = done) }
            val now = System.currentTimeMillis()
            if (now - s.lastEmit < 150) return
            s.lastEmit = now
            s.transfer
        }
        e.emit(Event.TransferUpdate(snap))
    }

    private fun finishFile(e: Engine, s: Session, fileId: String, state: FileState, saved: String?) {
        val (snap, ended) = synchronized(e.lock) {
            // The session was cancelled meanwhile: a finished file stays, a partial one is gone.
            if (e.session !== s) return
            s.file(fileId) { it.copy(state = state, done = if (state == FileState.DONE) it.size else it.done, saved = saved) }
            val allEnded = s.transfer.files.all { it.state == FileState.DONE || it.state == FileState.FAILED || it.state == FileState.SKIPPED }
            if (allEnded) {
                val failed = s.transfer.files.any { it.state == FileState.FAILED }
                s.transfer = s.transfer.copy(state = if (failed) TransferState.FAILED else TransferState.FINISHED, ended = System.currentTimeMillis())
                e.session = null
            }
            s.transfer to allEnded
        }
        if (ended) record(e, snap)
        e.emit(Event.TransferUpdate(snap))
    }

    /** Received files go into the history. */
    private fun record(e: Engine, t: Transfer) {
        if (!e.config.saveHistory) return
        for (f in t.files) {
            if (f.state == FileState.DONE && f.saved != null) runCatching { e.history?.addFile(t.peer.alias, f.saved, Names.base(f.name), f.size, f.mime) }
        }
    }

    private fun cancel(e: Engine, req: HttpRequest): HttpResponse {
        val sid = req.query["sessionId"]
        val snap = synchronized(e.lock) {
            val s = e.session?.takeIf { it.senderIp == req.peer && (sid == null || sid == it.id) } ?: return status(200)
            s.cancelled = true
            // prepare-upload ends itself and says RequestGone.
            if (s.pending) return status(200)
            s.uploads.forEach { it.abort() }
            s.transfer = s.transfer.copy(state = TransferState.CANCELLED_BY_PEER, ended = System.currentTimeMillis())
            e.session = null
            s.transfer
        }
        record(e, snap)
        e.emit(Event.TransferUpdate(snap))
        return status(200)
    }

    /** You stop the transfer you're receiving (or decline a pending request). */
    fun cancelByReceiver(e: Engine, id: String) {
        val snap = synchronized(e.lock) {
            val s = e.session?.takeIf { it.id == id } ?: return
            if (s.pending) {
                e.decide(id, Decision(emptySet()))
                return
            }
            s.cancelled = true
            s.uploads.forEach { it.abort() }
            s.transfer = s.transfer.copy(state = TransferState.CANCELLED, ended = System.currentTimeMillis())
            e.session = null
            s.transfer
        }
        record(e, snap)
        e.emit(Event.TransferUpdate(snap))
    }
}
