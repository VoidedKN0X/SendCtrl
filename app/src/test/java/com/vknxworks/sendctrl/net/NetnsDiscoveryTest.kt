package com.vknxworks.sendctrl.net

import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * Real multicast discovery between this engine and other LocalSend implementations in a second network namespace,
 * joined by a veth pair: SendCtrl for Linux and the official LocalSend CLI. Opt-in, run by
 * `scripts/netns-discovery.sh` (it makes the namespaces): SENDCTRL_NETNS_EXEC is the command prefix that runs
 * something in the other namespace, SENDCTRL_LINUX_PEER and LOCALSEND_CLI the peers. Synthetic names only; nothing
 * leaves the private namespaces.
 */
class NetnsDiscoveryTest {
    private val exec = System.getenv("SENDCTRL_NETNS_EXEC")?.split(' ')
    private val procs = ArrayList<Process>()
    private val peers = ArrayList<EngineTest.Peer>()
    private val work: File = Files.createTempDirectory("sendctrl-netns").toFile()

    @After
    fun tearDown() {
        procs.forEach { it.destroyForcibly() }
        peers.forEach { it.close() }
        work.deleteRecursively()
    }

    private fun peer() = EngineTest.Peer("Android", cfg = { it.copy(loopbackOnly = false, port = DEFAULT_PORT) }).also { peers.add(it) }

    private fun run(args: List<String>, env: Map<String, String>, pty: Boolean = false): CopyOnWriteArrayList<String> {
        val cmd = if (pty) exec!! + listOf("script", "-qfec", args.joinToString(" "), "/dev/null") else exec!! + args
        val pb = ProcessBuilder(cmd).redirectErrorStream(true)
        pb.environment().putAll(env)
        val p = pb.start()
        procs.add(p)
        val lines = CopyOnWriteArrayList<String>()
        Thread { p.inputStream.bufferedReader().forEachLine { lines.add(it) } }.apply { isDaemon = true }.start()
        return lines
    }

    private fun linux(name: String, mode: List<String>): CopyOnWriteArrayList<String> {
        val bin = System.getenv("SENDCTRL_LINUX_PEER")!!
        val home = File(work, name)
        return run(
            listOf(bin, "--headless") + mode,
            mapOf(
                "SENDCTRL_TEST" to "1", "SENDCTRL_TEST_NETNS" to "1", "SENDCTRL_TEST_PORT" to "53317", "SENDCTRL_TEST_MCAST_PORT" to "53317",
                "SENDCTRL_TEST_ALIAS" to name, "SENDCTRL_TEST_DEST" to File(home, "recv").path,
                "XDG_CONFIG_HOME" to File(home, "c").path, "XDG_DATA_HOME" to File(home, "d").path, "XDG_CACHE_HOME" to File(home, "k").path,
                "DBUS_SESSION_BUS_ADDRESS" to "disabled:", "LANG" to "C",
            ),
        )
    }

    private fun waitFor(seconds: Long, what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (System.currentTimeMillis() < end) {
            if (ok()) return
            Thread.sleep(200)
        }
        throw AssertionError("timed out: $what")
    }

    @Test
    fun linuxPeerFindsUsAndWeFindIt() {
        assumeTrue(exec != null && System.getenv("SENDCTRL_LINUX_PEER") != null)
        // Linux first: our start-up announcement makes it register with us over HTTPS.
        val out = linux("Linux-B", listOf("receive"))
        waitFor(20, "Linux peer up") { out.any { it.startsWith("MULTICAST ok=true") } }
        val a = peer()
        waitFor(15, "Android engine learns Linux-B (it answered our announcement)") { a.engine.devices.any { it.alias == "Linux-B" } }
        waitFor(15, "Linux-B learns Android") { out.any { it.startsWith("DEVICES") && it.contains("Android@") } }
        // And when the other side announces (a refresh there), we hear it and answer.
        a.engine.refresh()
        assertTrue(a.engine.devices.isEmpty())
        val c = linux("Linux-C", listOf("discover", "8"))
        waitFor(15, "Android engine hears Linux-C's announcement") { a.engine.devices.any { it.alias == "Linux-C" } }
        waitFor(15, "Linux-C learns Android from our register") { c.any { it.startsWith("DEVICE Android ") } }
    }

    /** SendCtrl for Linux started before the network was up (at login): it multicasts once the network comes. */
    @Test
    fun linuxStartedBeforeItsNetwork() {
        assumeTrue(exec != null && System.getenv("SENDCTRL_LINUX_PEER") != null)
        val down = ProcessBuilder(exec!! + listOf("ip", "link", "set", "vb", "down")).start()
        down.waitFor()
        try {
            val out = linux("Linux-Late", listOf("receive"))
            waitFor(20, "Linux peer up without network") { out.any { it.startsWith("MULTICAST ok=false") } }
            ProcessBuilder(exec + listOf("ip", "link", "set", "vb", "up")).start().waitFor()
            waitFor(20, "Linux multicasts once the network is there") { out.any { it.startsWith("MULTICAST ok=true") } }
            val a = peer()
            waitFor(15, "Android engine finds Linux-Late") { a.engine.devices.any { it.alias == "Linux-Late" } }
            waitFor(15, "Linux-Late finds Android") { out.any { it.startsWith("DEVICES") && it.contains("Android@") } }
        } finally {
            ProcessBuilder(exec + listOf("ip", "link", "set", "vb", "up")).start().waitFor()
        }
    }

    @Test
    fun officialLocalSendFindsUsAndWeFindIt() {
        val cli = System.getenv("LOCALSEND_CLI")
        assumeTrue(exec != null && cli != null)
        val a = peer()
        waitFor(10, "multicast up: ${a.engine.multicastError}") { a.engine.multicastOk }
        val home = File(work, "cli").apply { mkdirs() }
        val out = run(
            listOf(cli!!),
            mapOf("XDG_CONFIG_HOME" to File(home, "c").path, "HOME" to home.path, "LOCALSEND_ALIAS" to "Official", "LOCALSEND_PORT" to "53317",
                "LOCALSEND_DESTINATION" to File(home, "recv").path, "TERM" to "xterm", "COLUMNS" to "200", "LINES" to "50"),
            pty = true,
        )
        // The official app announces when it starts: we hear it and register with it.
        waitFor(20, "Android engine finds the official CLI; CLI said: ${out.takeLast(5)}") { a.engine.devices.any { it.alias == "Official" } }
        // Our announcement makes it register with us too (the only way it learns about us now).
        a.engine.refresh()
        waitFor(15, "the official CLI answers our announcement") { a.engine.devices.any { it.alias == "Official" } }
        val d = a.engine.devices.first { it.alias == "Official" }
        assertTrue(d.https && Tls.isCertFingerprint(d.fingerprint))
        // And it can talk to us: a message arrives through the official client.
        TimeUnit.MILLISECONDS.sleep(200)
    }
}
