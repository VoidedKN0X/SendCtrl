package com.vknxworks.sendctrl.net

import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Share via link (LocalSend's download API, protocol section 5): devices without LocalSend open
 * http://<phone>:<port> in a browser and download what you picked. As in the official apps the server runs on
 * plain HTTP while sharing (browsers refuse self-signed certificates), and every browser must be accepted unless
 * "Accept automatically" is on.
 */
internal object Web {
    val PAGE: ByteArray by lazy {
        Web::class.java.getResourceAsStream("/web/index.html")?.use { it.readBytes() } ?: "<!DOCTYPE html><title>SendCtrl</title>".toByteArray()
    }

    fun index() = HttpResponse(200, PAGE, "text/html; charset=utf-8")

    private fun fileDto(id: String, i: Item) = FileDto(id, i.name, i.size, i.mime, preview = i.preview)

    fun prepareDownload(e: Engine, req: HttpRequest): HttpResponse {
        if (!e.webSharing) return HttpResponse.status(403, "Not sharing")
        Server.checkPin(e, req.query["pin"], req.peer)?.let { return it }
        val agent = req.headers["user-agent"].orEmpty()
        // A known session (the page was reloaded): no new question.
        val known = req.query["sessionId"]?.takeIf { sid ->
            synchronized(e.lock) { e.web?.sessions?.get(sid)?.let { it.first == req.peer && it.second } == true }
        }
        val session = known ?: run {
            val sid = UUID.randomUUID().toString()
            val wait = synchronized(e.lock) {
                val w = e.web ?: return HttpResponse.status(403, "Not sharing")
                if (w.autoAccept) {
                    w.sessions[sid] = req.peer to true
                    null
                } else {
                    CompletableFuture<Boolean>().also {
                        w.pending[sid] = it
                        w.sessions[sid] = req.peer to false
                    }
                }
            }
            if (wait != null) {
                e.emit(Event.Web(WebRequest(sid, req.peer, agent)))
                val ok = runCatching { wait.get(300, TimeUnit.SECONDS) }.getOrDefault(false)
                synchronized(e.lock) {
                    e.web?.let { w ->
                        w.pending.remove(sid)
                        if (ok) w.sessions[sid] = req.peer to true else w.sessions.remove(sid)
                    }
                }
                e.emit(Event.WebShare)
                if (!ok) return HttpResponse.status(403, "Rejected")
            } else {
                e.emit(Event.WebShare)
            }
            sid
        }
        val files = synchronized(e.lock) { e.web?.items?.map { (id, i) -> id to fileDto(id, i) }?.toMap().orEmpty() }
        val body = PrepareDownloadResponse(e.infoBody(), session, files)
        return HttpResponse.json(Dto.json.encodeToString(PrepareDownloadResponse.serializer(), body))
    }

    fun download(e: Engine, req: HttpRequest): HttpResponse {
        val sid = req.query["sessionId"]
        val fid = req.query["fileId"]
        if (sid == null || fid == null) return HttpResponse.status(400, "Missing parameters")
        val item = synchronized(e.lock) {
            val w = e.web ?: return HttpResponse.status(403, "Not sharing")
            if (w.sessions[sid]?.let { it.first == req.peer && it.second } != true) return HttpResponse.status(403, "Invalid session")
            w.items[fid] ?: return HttpResponse.status(404, "Unknown file")
        }
        val name = Names.base(item.name)
        val ascii = name.replace('"', '_').replace('\\', '_').filter { it.code in 0x20..0x7E }
        val encoded = Http.enc(name).replace("+", "%20")
        return HttpResponse(
            200,
            contentType = item.mime,
            stream = { item.stream() },
            length = item.size,
            extraHeaders = mapOf("Content-Disposition" to "attachment; filename=\"$ascii\"; filename*=UTF-8''$encoded"),
        )
    }
}
