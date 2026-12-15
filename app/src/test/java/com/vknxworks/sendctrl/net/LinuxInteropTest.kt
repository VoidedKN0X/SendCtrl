package com.vknxworks.sendctrl.net

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * SendCtrl for Android against SendCtrl for Linux (a different LocalSend implementation: Rust, rustls, hyper), on
 * 127.0.0.1 only. Opt-in: SENDCTRL_LINUX_PEER=<a sendctrl binary built with --features testhooks>. The Linux side
 * runs as a test instance (SENDCTRL_TEST=1) with its own settings and keys in a temporary folder.
 */
class LinuxInteropTest {
    private val bin = System.getenv("SENDCTRL_LINUX_PEER")
    private lateinit var work: File
    private val procs = ArrayList<Process>()
    private val peers = ArrayList<EngineTest.Peer>()

    @Before
    fun setUp() {
        assumeTrue("SENDCTRL_LINUX_PEER not set", bin != null && File(bin).canExecute())
        work = Files.createTempDirectory("sendctrl-interop").toFile()
    }

    @After
    fun tearDown() {
        procs.forEach { it.destroyForcibly() }
        peers.forEach { it.close() }
        if (::work.isInitialized) work.deleteRecursively()
    }

    private fun linux(name: String, port: Int, args: List<String>, env: Map<String, String> = emptyMap(), settings: String? = null): Pair<Process, LinkedBlockingQueue<String>> {
        val home = File(work, name).apply { mkdirs() }
        if (settings != null) File(home, "config/sendctrl-test").apply { mkdirs() }.resolve("settings.json").writeText(settings)
        val pb = ProcessBuilder(listOf(bin!!, "--headless") + args).redirectErrorStream(true)
        pb.environment().apply {
            put("SENDCTRL_TEST", "1"); put("SENDCTRL_TEST_PORT", port.toString()); put("SENDCTRL_TEST_MCAST_PORT", (port + 1).toString())
            put("SENDCTRL_TEST_ALIAS", "Linux $name"); put("SENDCTRL_TEST_DEST", File(home, "recv").path)
            put("XDG_CONFIG_HOME", File(home, "config").path); put("XDG_DATA_HOME", File(home, "data").path); put("XDG_CACHE_HOME", File(home, "cache").path)
            put("DBUS_SESSION_BUS_ADDRESS", "disabled:"); put("LANG", "C")
            putAll(env)
        }
        val p = pb.start()
        procs.add(p)
        val lines = LinkedBlockingQueue<String>()
        Thread { p.inputStream.bufferedReader().forEachLine { lines.add(it) } }.apply { isDaemon = true }.start()
        return p to lines
    }

    private fun LinkedBlockingQueue<String>.waitFor(seconds: Long = 30, ok: (String) -> Boolean): String {
        val end = System.currentTimeMillis() + seconds * 1000
        val seen = ArrayList<String>()
        while (System.currentTimeMillis() < end) {
            val l = poll(200, TimeUnit.MILLISECONDS) ?: continue
            seen.add(l)
            if (ok(l)) return l
        }
        throw AssertionError("no matching line; got: $seen")
    }

    private fun sha(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

    private fun files(): File {
        val d = File(work, "files")
        File(d, "Folder/sub").mkdirs()
        File(d, "hello.txt").writeText("Hello from SendCtrl for Android\n")
        File(d, "big.bin").writeBytes(ByteArray(5 * 1024 * 1024 + 77) { (it * 7 % 253).toByte() })
        File(d, "Folder/a.txt").writeText("a")
        File(d, "Folder/sub/b.txt").writeText("bb")
        return d
    }

    @Test
    fun androidSendsToLinuxOverHttps() {
        val (_, out) = linux("recv", 53611, listOf("receive"))
        val fp = out.waitFor { it.startsWith("READY") }.substringAfter("fingerprint ").trim()
        out.waitFor { it.startsWith("SERVER running=true") }
        val a = EngineTest.Peer("Android") { it.copy(createChecksums = true) }.also { peers.add(it) }
        val dev = a.engine.probe("127.0.0.1", 53611)
        assertEquals(fp, dev.fingerprint)
        assertEquals("Linux recv", dev.alias)
        assertTrue(dev.https)
        val src = files()
        val id = a.engine.send(dev, Item.fromPaths(listOf(File(src, "hello.txt"), File(src, "big.bin"), File(src, "Folder"))))
        assertEquals(TransferState.FINISHED, a.ended(id, 60).state)
        out.waitFor { it.startsWith("TRANSFER in") && it.contains("Finished") }
        val recv = File(work, "recv/recv")
        assertEquals(sha(File(src, "big.bin")), sha(File(recv, "big.bin")))
        assertEquals("bb", File(recv, "Folder/sub/b.txt").readText())
        // A message.
        assertEquals(TransferState.FINISHED, a.ended(a.engine.send(dev, listOf(Item.text("hi from Android")))).state)
        out.waitFor { it == "MESSAGE from Android: hi from Android" }
    }

    @Test
    fun linuxSendsToAndroid() {
        val a = EngineTest.Peer("Android") { it.copy(pin = "2468") }.also { peers.add(it) }
        val src = files()
        val (p, out) = linux("send", 53621, listOf("send", "127.0.0.1:${a.port}", File(src, "hello.txt").path, File(src, "big.bin").path, File(src, "Folder").path), mapOf("SENDCTRL_TEST_PIN" to "2468"))
        out.waitFor { it.startsWith("DEVICE Android") }
        out.waitFor { it.startsWith("PIN NEEDED") }
        assertTrue(p.waitFor(60, TimeUnit.SECONDS))
        assertEquals(0, p.exitValue())
        val t = a.await<Event.TransferUpdate>(30) { it.transfer.incoming && it.transfer.state.ended }.transfer
        assertEquals(TransferState.FINISHED, t.state)
        assertTrue(t.peer.fingerprint.length == 64)
        assertEquals(sha(File(src, "big.bin")), sha(File(a.dir, "big.bin")))
        assertEquals("bb", File(a.dir, "Folder/sub/b.txt").readText())
        // A text message from Linux.
        val (p2, _) = linux("send2", 53623, listOf("send", "127.0.0.1:${a.port}", "text:Hello Android"), mapOf("SENDCTRL_TEST_PIN" to "2468"))
        assertTrue(p2.waitFor(30, TimeUnit.SECONDS))
        assertEquals("Hello Android", a.await<Event.Message>().text)
    }

    @Test
    fun linuxPinAndPlainHttp() {
        val (_, out) = linux("pin", 53631, listOf("receive"), mapOf("SENDCTRL_TEST_RECEIVE_PIN" to "9999"), settings = """{"https": false}""")
        out.waitFor { it.startsWith("SERVER running=true") }
        val a = EngineTest.Peer("Android").also { peers.add(it) }
        val dev = a.engine.probe("127.0.0.1", 53631)
        assertTrue("plain HTTP device: $dev", !dev.https)
        a.pins.add("1234")
        a.pins.add("9999")
        val id = a.engine.send(dev, listOf(Item("x.bin", 3, "application/octet-stream", open = { byteArrayOf(1, 2, 3).inputStream() })))
        assertEquals(false, a.await<Event.PinNeeded>().wrong)
        assertEquals(true, a.await<Event.PinNeeded>().wrong)
        assertEquals(TransferState.FINISHED, a.ended(id).state)
        out.waitFor { it.startsWith("TRANSFER in") && it.contains("Finished") }
    }

    @Test
    fun androidScansAndLinuxRegisters() {
        val a = EngineTest.Peer("Android").also { peers.add(it) }
        val (_, out) = linux("scan", 53641, listOf("receive"))
        out.waitFor { it.startsWith("SERVER running=true") }
        // Android's HTTP discovery finds Linux; Linux learns Android from the register request.
        val b = EngineTest.Peer("Scanner") { it.copy(testPeerPort = 53641) }.also { peers.add(it) }
        b.engine.scan()
        b.await<Event.Devices> { l -> l.list.any { it.alias == "Linux scan" } }
        out.waitFor { it.startsWith("DEVICES") && it.contains("Scanner@127.0.0.1") }
        assertTrue(a.engine.devices.isEmpty())
    }

    @Test
    fun linuxCancelsMidway() {
        // A receiver that writes slowly, so there is time to cancel.
        val a = EngineTest.Peer("Android", slowWrites = true).also { peers.add(it) }
        val big = File(work, "huge.bin").apply { outputStream().use { o -> val b = ByteArray(1 shl 20); repeat(40) { o.write(b) } } }
        val (p, out) = linux("cancel", 53651, listOf("send", "127.0.0.1:${a.port}", big.path), mapOf("SENDCTRL_TEST_CANCEL_MS" to "700"))
        out.waitFor { it.startsWith("CANCELLING") }
        p.waitFor(30, TimeUnit.SECONDS)
        val t = a.await<Event.TransferUpdate>(30) { it.transfer.incoming && it.transfer.state.ended }.transfer
        assertTrue("state ${t.state}", t.state == TransferState.CANCELLED_BY_PEER || t.state == TransferState.FAILED)
        Thread.sleep(500)
        assertTrue(a.files().isEmpty())
    }
}
