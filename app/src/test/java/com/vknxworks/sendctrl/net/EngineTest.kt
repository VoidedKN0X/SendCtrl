package com.vknxworks.sendctrl.net

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Two engines on 127.0.0.1 talking LocalSend to each other (HTTPS with client certificates, plain HTTP, v1),
 * as SendCtrl for Linux's interop checks do against the official CLI: discovery by register, files and folders,
 * messages, Quick save, accept some, decline, PIN, cancel on either side, busy, checksums, share via link.
 */
class EngineTest {
    class Peer(name: String, slowWrites: Boolean = false, cfg: (Config) -> Config = { it }) {
        val dir: File = Files.createTempDirectory("sendctrl-$name").toFile()
        val events = LinkedBlockingQueue<Event>()
        val history = CopyOnWriteArrayList<String>()
        val pins = LinkedBlockingQueue<String?>()
        val decisions = LinkedBlockingQueue<Decision>()
        val engine: Engine = Engine(
            cfg(Config(alias = name, model = "Test", port = 0, loopbackOnly = true, quickSave = QuickSave.ON)),
            Identity.generate(),
            java.util.UUID.randomUUID().toString(),
            if (!slowWrites) DirStorage(dir) else Storage { d, r, m, t ->
                val inner = DirStorage(dir).create(d, r, m, t)
                object : IncomingFile by inner {
                    override val output = object : java.io.FilterOutputStream(inner.output) {
                        override fun write(b: ByteArray, off: Int, len: Int) {
                            Thread.sleep(5)
                            out.write(b, off, len)
                        }
                    }
                }
            },
            object : HistorySink {
                override fun addFile(sender: String, saved: String, name: String, size: Long, mime: String) { history.add("file:$sender:$name:$size") }
                override fun addMessage(sender: String, text: String) { history.add("message:$sender:$text") }
            },
        ) { ev ->
            if (ev is Event.PinNeeded) ev.reply.complete(pins.poll(5, TimeUnit.SECONDS))
            events.add(ev)
        }

        init {
            engine.start()
            await<Event.Server>(10) { it.running }
        }

        val port get() = engine.boundPort

        inline fun <reified T : Event> await(seconds: Long = 20, crossinline ok: (T) -> Boolean = { true }): T {
            val end = System.currentTimeMillis() + seconds * 1000
            while (System.currentTimeMillis() < end) {
                val e = events.poll(100, TimeUnit.MILLISECONDS) ?: continue
                if (e is T && ok(e)) return e
            }
            throw AssertionError("no ${T::class.simpleName} within $seconds s")
        }

        fun ended(id: String, seconds: Long = 30): Transfer =
            await<Event.TransferUpdate>(seconds) { it.transfer.id == id && it.transfer.state.ended }.transfer

        fun files(): List<String> = dir.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).path }.sorted().toList()

        fun close() {
            engine.close()
            dir.deleteRecursively()
        }
    }

    private val peers = ArrayList<Peer>()
    private fun peer(name: String, cfg: (Config) -> Config = { it }) = Peer(name, cfg = cfg).also { peers.add(it) }

    @After
    fun tearDown() = peers.forEach { it.close() }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun src(): File {
        val d = Files.createTempDirectory("sendctrl-src").toFile()
        File(d, "hello.txt").writeText("Hello from SendCtrl\n")
        File(d, "big.bin").writeBytes(ByteArray(3 * 1024 * 1024 + 123) { (it * 31 % 251).toByte() })
        File(d, "Folder/sub").mkdirs()
        File(d, "Folder/a.txt").writeText("a")
        File(d, "Folder/sub/b.txt").writeText("bb")
        return d
    }

    @Test
    fun registerOverHttpsProvesBothSides() {
        val a = peer("Alpha")
        val b = peer("Beta")
        val d = b.engine.probe("127.0.0.1", a.port)
        assertEquals(a.engine.identity.fingerprint, d.fingerprint)
        assertEquals("Alpha", d.alias)
        assertTrue(d.https)
        assertEquals("2.2", d.version)
        // Alpha learnt Beta from Beta's client certificate.
        val seen = a.await<Event.Devices> { l -> l.list.any { it.fingerprint == b.engine.identity.fingerprint } }
        assertEquals("Beta", seen.list.first().alias)
    }

    @Test
    fun pinnedFingerprintMismatchFails() {
        val a = peer("Alpha")
        val b = peer("Beta")
        val wrong = "A".repeat(64)
        val r = runCatching { Discovery.register(b.engine, "127.0.0.1", a.port, true, wrong) }
        assertTrue(r.isFailure)
    }

    @Test
    fun sendsFilesAndFoldersWithChecksums() {
        val a = peer("Alpha")
        val b = peer("Beta") { it.copy(createChecksums = true) }
        val s = src()
        val dev = b.engine.probe("127.0.0.1", a.port)
        val items = Item.fromPaths(listOf(File(s, "hello.txt"), File(s, "big.bin"), File(s, "Folder")))
        val id = b.engine.send(dev, items)
        val t = b.ended(id)
        assertEquals(TransferState.FINISHED, t.state)
        val inT = a.await<Event.TransferUpdate> { it.transfer.incoming && it.transfer.state.ended }.transfer
        assertEquals(TransferState.FINISHED, inT.state)
        assertEquals(listOf("Folder/a.txt", "Folder/sub/b.txt", "big.bin", "hello.txt"), a.files())
        assertEquals(sha(File(s, "big.bin").readBytes()), sha(File(a.dir, "big.bin").readBytes()))
        assertEquals(4, a.history.size)
        assertTrue(a.history.contains("file:Beta:b.txt:2"))
        // Again: names that are taken get " (1)".
        b.ended(b.engine.send(dev, Item.fromPaths(listOf(File(s, "hello.txt")))))
        assertTrue(File(a.dir, "hello (1).txt").exists())
        s.deleteRecursively()
    }

    @Test
    fun plainHttp() {
        val a = peer("Alpha") { it.copy(https = false) }
        val b = peer("Beta") { it.copy(https = false) }
        val dev = b.engine.probe("127.0.0.1", a.port)
        assertFalse(dev.https)
        assertEquals(a.engine.httpToken, dev.fingerprint)
        val id = b.engine.send(dev, listOf(Item("x.bin", 3, "application/octet-stream", open = { byteArrayOf(1, 2, 3).inputStream() })))
        assertEquals(TransferState.FINISHED, b.ended(id).state)
        assertArrayEquals(byteArrayOf(1, 2, 3), File(a.dir, "x.bin").readBytes())
    }

    @Test
    fun httpsSenderFindsHttpReceiver() {
        val a = peer("Alpha") { it.copy(https = false) }
        val b = peer("Beta")
        // By address: the own protocol first, then the other.
        val dev = b.engine.probe("127.0.0.1", a.port)
        assertFalse(dev.https)
    }

    @Test
    fun messageIsShownNotSaved() {
        val a = peer("Alpha")
        val b = peer("Beta")
        val dev = b.engine.probe("127.0.0.1", a.port)
        val id = b.engine.send(dev, listOf(Item.text("Hi there https://example.org")))
        val t = b.ended(id)
        assertEquals(TransferState.FINISHED, t.state)
        assertEquals("Hi there https://example.org", t.message)
        val m = a.await<Event.Message>()
        assertEquals("Hi there https://example.org", m.text)
        assertEquals("Beta", m.sender.alias)
        assertEquals(listOf("message:Beta:Hi there https://example.org"), a.history.toList())
        assertTrue(a.files().isEmpty())
        // Long text arrives as a .txt file.
        val long = "y".repeat(Dto.MAX_MESSAGE_BYTES + 10)
        assertEquals(TransferState.FINISHED, b.ended(b.engine.send(dev, listOf(Item.text(long)))).state)
        assertEquals(1, a.files().size)
        assertTrue(a.files()[0].endsWith(".txt"))
    }

    @Test
    fun acceptSomeAndDecline() {
        val a = peer("Alpha") { it.copy(quickSave = QuickSave.OFF) }
        val b = peer("Beta")
        val dev = b.engine.probe("127.0.0.1", a.port)
        val items = listOf(
            Item("one.txt", 1, "text/plain", open = { "1".byteInputStream() }),
            Item("two.txt", 1, "text/plain", open = { "2".byteInputStream() }),
        )
        val id = b.engine.send(dev, items)
        val req = a.await<Event.Incoming>().request
        assertTrue(req.verified)
        assertEquals(listOf("one.txt", "two.txt"), req.files.map { it.fileName })
        val other = File(a.dir, "elsewhere")
        a.engine.decide(req.session, Decision(setOf(req.files[1].id), other.path))
        val t = b.ended(id)
        assertEquals(TransferState.FINISHED, t.state)
        assertEquals(listOf(FileState.SKIPPED, FileState.DONE), t.files.map { it.state })
        assertEquals("2", File(other, "two.txt").readText())
        assertFalse(File(a.dir, "one.txt").exists())

        val id2 = b.engine.send(dev, items)
        val r2 = a.await<Event.Incoming>().request
        a.engine.decide(r2.session, Decision(emptySet()))
        assertEquals(TransferState.DECLINED, b.ended(id2).state)
        a.await<Event.RequestGone> { it.session == r2.session }
    }

    @Test
    fun favouritesQuickSave() {
        val b = peer("Beta")
        val a = peer("Alpha") { it.copy(quickSave = QuickSave.FAVORITES, favorites = setOf(b.engine.identity.fingerprint)) }
        val dev = b.engine.probe("127.0.0.1", a.port)
        val id = b.engine.send(dev, listOf(Item.text("x".repeat(Dto.MAX_MESSAGE_BYTES + 1))))
        assertEquals(TransferState.FINISHED, b.ended(id).state)
        assertTrue(a.events.none { it is Event.Incoming })
    }

    @Test
    fun pinAskedAgainWhenWrongThenRefused() {
        val a = peer("Alpha") { it.copy(pin = "4321") }
        val b = peer("Beta")
        val dev = b.engine.probe("127.0.0.1", a.port)
        b.pins.add("1111")
        b.pins.add("4321")
        val id = b.engine.send(dev, listOf(Item.text("secret")))
        assertFalse(b.await<Event.PinNeeded>().wrong)
        assertTrue(b.await<Event.PinNeeded>().wrong)
        assertEquals(TransferState.FINISHED, b.ended(id).state)
        a.await<Event.Message> { it.text == "secret" }
        // Giving up at the PIN question cancels.
        val c = peer("Gamma")
        val dev2 = c.engine.probe("127.0.0.1", a.port)
        c.pins.add("")
        assertEquals(TransferState.CANCELLED, c.ended(c.engine.send(dev2, listOf(Item.text("x")))).state)
        // Three wrong tries from one address, then refused (the fourth gets 429).
        repeat(4) { b.pins.add("0000") }
        val id2 = b.engine.send(dev, listOf(Item.text("again")))
        val t = b.ended(id2)
        assertEquals(TransferState.FAILED, t.state)
        assertEquals("too-many-pins", t.error)
    }

    /** A body that trickles in, so a transfer can be cancelled half-way. */
    private fun slow(size: Int): () -> InputStream = {
        object : InputStream() {
            var left = size
            override fun read(): Int = if (left-- > 0) 7 else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) return -1
                Thread.sleep(20)
                val n = minOf(len, left, 8192)
                left -= n
                return n
            }
        }
    }

    @Test
    fun senderCancelsMidway() {
        val a = peer("Alpha")
        val b = peer("Beta")
        val dev = b.engine.probe("127.0.0.1", a.port)
        val id = b.engine.send(dev, listOf(Item("slow.bin", 4_000_000, "application/octet-stream", open = slow(4_000_000))))
        b.await<Event.TransferUpdate> { it.transfer.id == id && it.transfer.files[0].done > 0 }
        b.engine.cancel(id)
        assertEquals(TransferState.CANCELLED, b.ended(id).state)
        val inT = a.await<Event.TransferUpdate> { it.transfer.incoming && it.transfer.state.ended }.transfer
        assertEquals(TransferState.CANCELLED_BY_PEER, inT.state)
        Thread.sleep(500)
        // The partial file is gone.
        assertTrue(a.files().toString(), a.files().isEmpty())
    }

    @Test
    fun receiverCancelsMidway() {
        val a = peer("Alpha")
        val b = peer("Beta")
        val dev = b.engine.probe("127.0.0.1", a.port)
        val id = b.engine.send(dev, listOf(Item("slow.bin", 4_000_000, "application/octet-stream", open = slow(4_000_000))))
        val running = a.await<Event.TransferUpdate> { it.transfer.incoming && it.transfer.files[0].done > 0 }.transfer
        a.engine.cancel(running.id)
        assertEquals(TransferState.CANCELLED, a.ended(running.id).state)
        assertEquals(TransferState.CANCELLED_BY_PEER, b.ended(id).state)
        Thread.sleep(500)
        assertTrue(a.files().isEmpty())
    }

    @Test
    fun withdrawnWhileAsking() {
        val a = peer("Alpha") { it.copy(quickSave = QuickSave.OFF) }
        val b = peer("Beta")
        val dev = b.engine.probe("127.0.0.1", a.port)
        val id = b.engine.send(dev, listOf(Item("f.bin", 1, "application/octet-stream", open = { byteArrayOf(1).inputStream() })))
        val req = a.await<Event.Incoming>().request
        b.engine.cancel(id)
        assertEquals(TransferState.CANCELLED, b.ended(id).state)
        a.await<Event.RequestGone>(10) { it.session == req.session }
        assertNull(a.engine.transfer(req.session))
    }

    @Test
    fun busyWithAnotherSession() {
        val a = peer("Alpha") { it.copy(quickSave = QuickSave.OFF) }
        val b = peer("Beta")
        val c = peer("Gamma")
        val one = listOf(Item("f.bin", 1, "application/octet-stream", open = { byteArrayOf(1).inputStream() }))
        b.engine.send(b.engine.probe("127.0.0.1", a.port), one)
        val req = a.await<Event.Incoming>().request
        val t = c.ended(c.engine.send(c.engine.probe("127.0.0.1", a.port), one))
        assertEquals(TransferState.FAILED, t.state)
        assertEquals("busy", t.error)
        a.engine.decide(req.session, Decision(emptySet()))
    }

    @Test
    fun checksumMismatchIsRefused() {
        val a = peer("Alpha")
        val b = peer("Beta")
        val dev = b.engine.probe("127.0.0.1", a.port)
        // By hand: a prepare-upload with a wrong SHA-256, then the upload.
        val req = PrepareUploadRequest(b.engine.info(), mapOf("f" to FileDto("f", "c.bin", 3, "application/octet-stream", sha256 = "0".repeat(64))))
        val base = "https://127.0.0.1:${a.port}/api/localsend/v2"
        val r = HttpCall(b.engine.identity, dev.fingerprint).execute("POST", "$base/prepare-upload", Body.bytes(Dto.json.encodeToString(PrepareUploadRequest.serializer(), req).toByteArray(), "application/json"))
        assertEquals(200, r.status)
        val p = Dto.json.decodeFromString(PrepareUploadResponse.serializer(), r.text())
        val u = HttpCall(b.engine.identity, dev.fingerprint).execute("POST", "$base/upload?sessionId=${p.sessionId}&fileId=f&token=${p.files["f"]}", Body.bytes(byteArrayOf(1, 2, 3), "application/octet-stream"))
        assertEquals(422, u.status)
        assertTrue(a.files().isEmpty())
        // A wrong token or a stranger's upload: 403.
        val bad = HttpCall(b.engine.identity, dev.fingerprint).execute("POST", "$base/upload?sessionId=${p.sessionId}&fileId=f&token=nope", Body.bytes(byteArrayOf(1), "application/octet-stream"))
        assertTrue(bad.status == 403)
    }

    @Test
    fun clientWithoutCertificateIsNotVerified() {
        val a = peer("Alpha") { it.copy(quickSave = QuickSave.FAVORITES) }
        val b = peer("Beta")
        // A claim that doesn't match the client certificate is refused.
        val forged = PrepareUploadRequest(b.engine.info().copy(fingerprint = "F".repeat(64)), mapOf("f" to FileDto("f", "x.bin", 1)))
        val r = HttpCall(b.engine.identity, null).execute("POST", "https://127.0.0.1:${a.port}/api/localsend/v2/prepare-upload", Body.bytes(Dto.json.encodeToString(PrepareUploadRequest.serializer(), forged).toByteArray(), "application/json"))
        assertEquals(403, r.status)
    }

    @Test
    fun protocolV1() {
        // A v1-only device: no v2 routes, plain HTTP, file types as categories, tokens as a plain map.
        val got = CopyOnWriteArrayList<String>()
        val v1 = HttpServer(0, true, null) { req ->
            got.add("${req.method} ${req.path}")
            when (req.path) {
                "/api/localsend/v1/info" -> HttpResponse.json("""{"alias":"Old Phone","deviceModel":null,"deviceType":"mobile","fingerprint":"v1-fp"}""")
                "/api/localsend/v1/send-request" -> {
                    val body = Dto.json.decodeFromString(PrepareUploadRequest.serializer(), req.readBody().toString(Charsets.UTF_8))
                    got.add("type=" + body.files.values.first().fileType)
                    HttpResponse.json("{" + body.files.keys.joinToString(",") { "\"$it\":\"tok-$it\"" } + "}")
                }
                "/api/localsend/v1/send" -> {
                    got.add("token=" + req.query["token"] + " session=" + req.query["sessionId"] + " bytes=" + req.readBody().size)
                    HttpResponse.status(200)
                }
                else -> HttpResponse.status(404)
            }
        }
        try {
            val b = peer("Beta") { it.copy(https = false) }
            val dev = b.engine.probe("127.0.0.1", v1.port)
            assertEquals("1.0", dev.version)
            assertTrue(dev.isV1)
            assertFalse(dev.https)
            assertEquals("Old Phone", dev.alias)
            val id = b.engine.send(dev, listOf(Item("p.jpg", 4, "image/jpeg", open = { byteArrayOf(1, 2, 3, 4).inputStream() })))
            assertEquals(TransferState.FINISHED, b.ended(id).state)
            assertTrue(got.toString(), got.contains("type=image"))
            assertTrue(got.toString(), got.any { it.startsWith("token=tok-") && it.endsWith("session=null bytes=4") })
            assertTrue(got.contains("POST /api/localsend/v2/register"))
        } finally {
            v1.close()
        }
        // And our own v1 routes, for old senders.
        val a = peer("Alpha") { it.copy(https = false) }
        val b = peer("Old") { it.copy(https = false) }
        val old = Device.fromInfo(InfoDto(alias = "Alpha", fingerprint = a.engine.httpToken, port = a.port), "127.0.0.1", a.engine.httpToken)
        assertTrue(old.isV1)
        val id = b.engine.send(old, listOf(Item("v1.bin", 2, "application/octet-stream", open = { byteArrayOf(5, 6).inputStream() })))
        assertEquals(TransferState.FINISHED, b.ended(id).state)
        assertArrayEquals(byteArrayOf(5, 6), File(a.dir, "v1.bin").readBytes())
        val info = HttpCall(b.engine.identity, null).execute("GET", "http://127.0.0.1:${a.port}/api/localsend/v1/info")
        assertTrue(info.text().contains("\"alias\":\"Alpha\""))
    }

    @Test
    fun multicastAnnouncementGetsAnHttpAnswer() {
        val a = peer("Alpha")
        val b = peer("Beta")
        // Beta's announcement as Alpha hears it over multicast: Alpha adds Beta and registers with it over HTTPS.
        val text = Dto.json.encodeToString(InfoDto.serializer(), b.engine.info(true))
        var answered: InfoDto? = null
        Discovery.handleAnnouncement(a.engine, text, "127.0.0.1") { answered = it }
        a.await<Event.Devices> { l -> l.list.any { it.alias == "Beta" } }
        b.await<Event.Devices> { l -> l.list.any { it.alias == "Alpha" && it.fingerprint == a.engine.identity.fingerprint } }
        assertNull(answered)
        // Its own announcement and empty fingerprints are ignored.
        Discovery.handleAnnouncement(a.engine, Dto.json.encodeToString(InfoDto.serializer(), a.engine.info(true)), "127.0.0.1") {}
        assertTrue(a.engine.devices.none { it.alias == "Alpha" })
        // When the HTTP answer fails, the answer goes over multicast (announce: false).
        val gone = b.engine.info(true).copy(port = 1, fingerprint = "Z".repeat(64))
        Discovery.handleAnnouncement(a.engine, Dto.json.encodeToString(InfoDto.serializer(), gone), "127.0.0.1") { answered = it }
        val end = System.currentTimeMillis() + 10_000
        while (answered == null && System.currentTimeMillis() < end) Thread.sleep(50)
        assertEquals(false, answered?.announce)
        assertEquals(false, answered?.announcement)
    }

    /**
     * The multicast socket binds the configured port and joins the group (0.1.0 bound port -1 by mistake, so
     * multicast never started and devices were only found by scanning). Without any multicast-capable network on
     * the machine, the only acceptable failure is "no network".
     */
    @Test
    fun multicastStartsOnTheConfiguredPort() {
        val port = java.net.ServerSocket(0).use { it.localPort }
        val a = peer("Alpha") { it.copy(loopbackOnly = false, multicastPort = port) }
        val end = System.currentTimeMillis() + 10_000
        while (!a.engine.multicastOk && a.engine.multicastError == null && System.currentTimeMillis() < end) Thread.sleep(50)
        val err = a.engine.multicastError
        assertTrue("multicast: $err", a.engine.multicastOk || err!!.contains("no network for multicast"))
        if (a.engine.multicastOk) {
            // Something else can't take the port: it's ours.
            val udp = runCatching { java.net.DatagramSocket(port).close() }
            assertTrue(udp.isFailure)
        }
    }

    @Test
    fun scanFindsThePeer() {
        val a = peer("Alpha")
        val b = peer("Beta") { it.copy(testPeerPort = a.port) }
        b.engine.scan()
        b.await<Event.Scanning> { it.on }
        b.await<Event.Devices> { l -> l.list.any { it.alias == "Alpha" } }
        b.await<Event.Scanning> { !it.on }
    }

    @Test
    fun shareViaLink() {
        val a = peer("Alpha")
        val s = src()
        a.engine.startWebShare(Item.fromPaths(listOf(File(s, "hello.txt"))) + Item.text("a note"), autoAccept = false)
        // The server comes back on plain HTTP.
        a.await<Event.Server> { it.running }
        val deadline = System.currentTimeMillis() + 5000
        while (a.engine.servingHttps && System.currentTimeMillis() < deadline) Thread.sleep(50)
        val port = a.port
        val browser = Identity.generate()
        val page = HttpCall(browser, null).execute("GET", "http://127.0.0.1:$port/")
        assertEquals(200, page.status)
        assertTrue(page.text().contains("prepare-download"))
        val t = Thread {
            val r = a.await<Event.Web>()
            a.engine.decideWeb(r.request.session, true)
        }.apply { start() }
        val prep = HttpCall(browser, null).execute("POST", "http://127.0.0.1:$port/api/localsend/v2/prepare-download")
        t.join()
        assertEquals(200, prep.status)
        val d = Dto.json.decodeFromString(PrepareDownloadResponse.serializer(), prep.text())
        assertEquals("Alpha", d.info.alias)
        assertEquals(2, d.files.size)
        assertEquals(listOf("127.0.0.1"), a.engine.webClients)
        val hello = d.files.values.first { it.fileName == "hello.txt" }
        val dl = HttpCall(browser, null).execute("GET", "http://127.0.0.1:$port/api/localsend/v2/download?sessionId=${d.sessionId}&fileId=${hello.id}")
        assertEquals("Hello from SendCtrl\n", dl.text())
        assertEquals("a note", d.files.values.first { it.preview != null }.preview)
        // No session, no file.
        assertEquals(403, HttpCall(browser, null).execute("GET", "http://127.0.0.1:$port/api/localsend/v2/download?sessionId=nope&fileId=${hello.id}").status)
        // A reload with the session asks nothing again.
        val again = HttpCall(browser, null).execute("POST", "http://127.0.0.1:$port/api/localsend/v2/prepare-download?sessionId=${d.sessionId}")
        assertEquals(200, again.status)
        a.engine.stopWebShare()
        val end = System.currentTimeMillis() + 5000
        while (!a.engine.servingHttps && System.currentTimeMillis() < end) Thread.sleep(50)
        assertTrue(a.engine.servingHttps)
        s.deleteRecursively()
    }

    @Test
    fun webShareDeclinedAndPin() {
        val a = peer("Alpha") { it.copy(pin = "77") }
        a.engine.startWebShare(listOf(Item.text("x")), autoAccept = true)
        val end = System.currentTimeMillis() + 5000
        while (a.engine.servingHttps && System.currentTimeMillis() < end) Thread.sleep(50)
        Thread.sleep(300)
        val browser = Identity.generate()
        val url = "http://127.0.0.1:${a.port}/api/localsend/v2/prepare-download"
        assertEquals(401, HttpCall(browser, null).execute("POST", url).status)
        assertEquals(200, HttpCall(browser, null).execute("POST", "$url?pin=77").status)
        a.engine.setWebAutoAccept(false)
        val t = Thread {
            val r = a.await<Event.Web>()
            a.engine.decideWeb(r.request.session, false)
        }.apply { start() }
        assertEquals(403, HttpCall(browser, null).execute("POST", "$url?pin=77").status)
        t.join()
        assertNotNull(a.engine.webClients.firstOrNull())
    }
}
