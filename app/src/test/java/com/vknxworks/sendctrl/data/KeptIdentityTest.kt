package com.vknxworks.sendctrl.data

import com.vknxworks.sendctrl.data.crypto.DataKeyStore
import com.vknxworks.sendctrl.data.crypto.KeyWrapper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files as JFiles

/** This phone's identity, the receive PIN and the history when the secure storage works, is busy, or lost its key. */
class KeptIdentityTest {
    private class Phone : KeyWrapper {
        var busy = false
        private var now = 0
        var dead = emptySet<Int>()
        fun kill() { dead = (1..now).toSet() }
        override fun wrap(plain: ByteArray) = if (busy) throw IOException("busy") else plain.reversedArray() + (++now).toByte()
        override fun unwrap(wrapped: ByteArray): ByteArray = when {
            busy -> throw IOException("busy")
            wrapped.last().toInt() in dead -> throw IllegalStateException("lost")
            else -> wrapped.dropLast(1).reversed().toByteArray()
        }
        override fun isBusy(error: Throwable) = error is IOException
    }

    private lateinit var dir: File
    private val phone = Phone()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val secretsFile get() = File(dir, "secrets.bin")
    private val historyFile get() = File(dir, "history.bin")

    @Before fun setUp() { dir = JFiles.createTempDirectory("send").toFile() }
    @After fun tearDown() { runBlocking { scope.coroutineContext.job.cancelAndJoin() }; dir.deleteRecursively() }

    private fun secrets() = Secrets(dir, DataKeyStore(dir, phone), scope, retries = emptyList())
    private fun history() = History(dir, DataKeyStore(dir, phone), scope, retries = emptyList())
    private fun until(what: () -> Boolean) = runBlocking { withTimeout(5_000) { while (!what()) delay(10) } }
    private fun Secrets.id() = runBlocking { withTimeout(5_000) { identity().fingerprint } }
    private fun asides(name: String) = dir.listFiles()!!.filter { it.name.startsWith("$name.unreadable") }

    @Test fun madeOnceAndKeptWithThePin() {
        val s = secrets()
        val id = s.id()
        assertTrue(s.saved)
        assertTrue(runBlocking { s.setReceivePin("4321") })
        val again = secrets()
        assertEquals(id, again.id())
        assertEquals("4321", again.receivePin())
    }

    @Test fun aBusyPhoneGetsNoOtherIdentityAndTheSameOneComesBack() {
        val id = secrets().id()
        val before = secretsFile.readBytes()
        phone.busy = true
        val s = secrets()
        until { s.unreadable.value }
        assertFalse(s.mayStartNew.value)
        val waiting = scope.async { s.identity().fingerprint }
        assertNull(runBlocking { withTimeoutOrNull(300) { waiting.await() } })
        assertFalse(runBlocking { s.setReceivePin("1111") })
        assertArrayEquals(before, secretsFile.readBytes())
        phone.busy = false
        s.retry()
        assertEquals(id, runBlocking { withTimeout(5_000) { waiting.await() } })
    }

    @Test fun aLostKeyMakesNoNewIdentityUntilYouChooseItAndTheOldOneComesBack() {
        val first = secrets()
        val id = first.id()
        runBlocking { first.setReceivePin("4321") }
        phone.kill()
        val before = secretsFile.readBytes()
        val s = secrets()
        until { s.unreadable.value }
        assertTrue(s.mayStartNew.value)
        assertNull(runBlocking { withTimeoutOrNull(300) { s.identity() } })
        assertArrayEquals(before, secretsFile.readBytes())
        assertTrue(runBlocking { s.startNew() })
        val new = s.id()
        assertNotEquals(id, new)
        assertNull(s.receivePin())
        assertArrayEquals(before, asides("secrets.bin").single().readBytes())
        assertEquals(new, secrets().id())
        // The key works again: other devices know the first one. The other is kept in the same file.
        phone.dead = emptySet()
        val back = secrets()
        assertEquals(id, back.id())
        assertEquals("4321", back.receivePin())
        assertEquals(0, asides("secrets.bin").size)
        assertEquals(1, Secrets.file(dir, DataKeyStore(dir, phone)).load()!!.others.size)
    }

    @Test fun somethingThatIsNoIdentityIsKept() {
        secretsFile.writeText("""{"cert":"AAAA","key":"AAAA","pin":"1"}""")
        val s = secrets()
        until { s.unreadable.value }
        assertEquals("""{"cert":"AAAA","key":"AAAA","pin":"1"}""", secretsFile.readText())
    }

    @Test fun whatArrivesWhileThePhoneIsBusyJoinsTheHistory() {
        history().addMessage("Alice", "one")
        until { historyFile.exists() }
        val before = historyFile.readBytes()
        phone.busy = true
        val h = history()
        until { h.unreadable.value }
        h.addFile("Bob", "content://two", "two.txt", 2, "text/plain")
        until { h.entries.value.size == 1 }
        assertArrayEquals(before, historyFile.readBytes())
        phone.busy = false
        h.retry()
        until { h.entries.value.size == 2 }
        until { history().let { x -> until { x.entries.value.isNotEmpty() }; x.entries.value.map { it.sender }.toSet() == setOf("Alice", "Bob") } }
    }

    @Test fun aLostHistoryIsKeptAsideNextToAnEarlierOne() {
        history().addMessage("Alice", "one")
        until { historyFile.exists() }
        File(dir, "history.bin.unreadable").writeText("SENDCTRL-REST1 an earlier one")
        phone.kill()
        val h = history()
        until { h.unreadable.value && h.aside.value }
        h.addMessage("Bob", "two")
        until { asides("history.bin").size == 2 && historyFile.exists() }
        assertEquals("SENDCTRL-REST1 an earlier one", File(dir, "history.bin.unreadable").readText())
        phone.dead = emptySet()
        val back = history()
        until { back.entries.value.size == 2 }
        assertEquals(1, asides("history.bin").size)
        // Clearing is the user's own choice and leaves nothing.
        runBlocking { back.clearNow() }
        assertFalse(historyFile.exists())
        assertEquals(0, asides("history.bin").size)
    }
}
