package com.vknxworks.sendctrl.data.crypto

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** What can't be opened is never written over, deleted, replaced by nothing or written unencrypted, and comes back. */
class KeptTest {
    private lateinit var dir: File
    private val file get() = File(dir, NAME)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private class Phone : KeyWrapper {
        var now = 0
        val dead = mutableSetOf<Int>()
        @Volatile var busy = false
        override fun wrap(plain: ByteArray) = if (busy) throw IOException("busy") else plain.reversedArray() + (++now).toByte()
        override fun unwrap(wrapped: ByteArray): ByteArray = when {
            busy -> throw IOException("busy")
            wrapped.last().toInt() in dead -> error("dead")
            else -> wrapped.dropLast(1).reversed().toByteArray()
        }
        override fun isBusy(error: Throwable) = error is IOException
        fun kill() { dead += 1..now }
    }

    private val phone = Phone()

    @Before fun setUp() { dir = Files.createTempDirectory("kept").toFile() }
    @After fun tearDown() { scope.cancel(); dir.deleteRecursively() }

    private fun kept(keys: DataKeyStore = DataKeyStore(dir, phone)) = KeptFile(
        dir, NAME, keys, emptyList(),
        decode = { s -> require(s.startsWith("[")); s.removePrefix("[").split(",").filter { it.isNotEmpty() } },
        encode = { it.joinToString(",", "[") },
        merge = { now, older -> now + older.filter { it !in now } },
    )

    private fun asides() = dir.listFiles()!!.filter { it.name.startsWith("$NAME.unreadable") }

    @Test fun aFirstStartIsEmptyAndWritesNothing() {
        assertEquals(emptyList<String>(), kept().load())
        assertFalse(file.exists())
    }

    @Test fun savedSealedAndReadBack() {
        assertTrue(kept().save(listOf("a", "b")))
        assertTrue(SealedFile.isSealed(file))
        val before = file.readBytes()
        assertEquals(listOf("a", "b"), kept().load())
        assertArrayEquals("reading writes nothing", before, file.readBytes())
    }

    @Test fun theOnlyCopyIsNeverWrittenOver() {
        kept().save(listOf("a"))
        val tmp = File(dir, file.name + ".tmp")
        val k = kept()
        assertEquals(listOf("a"), k.load())
        assertTrue(file.renameTo(tmp))
        val only = tmp.readBytes()
        // Nothing can be renamed in it: a storage fault.
        assertTrue(dir.setWritable(false))
        try {
            assertFalse(k.save(listOf("a", "b")))
            assertArrayEquals(only, tmp.readBytes())
            assertNull("not empty", kept().load())
        } finally {
            dir.setWritable(true)
        }
        assertTrue(k.save(listOf("a", "b")))
        assertEquals(listOf("a", "b"), kept().load())
    }

    @Test fun anOrdinaryFileIsSealed() {
        file.writeText("[a")
        assertEquals(listOf("a"), kept().load())
        assertTrue(SealedFile.isSealed(file))
        assertEquals(listOf("a"), kept().load())
    }

    @Test fun anOrdinaryFileStaysReadableWhileThePhoneIsBusy() {
        file.writeText("[a")
        phone.busy = true
        assertEquals(listOf("a"), kept().load())
        assertEquals("[a", file.readText())
    }

    @Test fun aLostKeyChangesNothingUntilStartEmptyAndItAllComesBack() {
        kept().save(listOf("a", "b"))
        val first = file.readBytes()
        phone.kill()
        kept().let { k ->
            assertNull(k.load())
            assertFalse(k.save(listOf("x")))
            assertArrayEquals(first, file.readBytes())
            assertTrue(k.startEmpty())
            assertFalse(file.exists())
            assertTrue(k.save(listOf("c")))
        }
        assertEquals(listOf("c"), kept().load())
        // It happens once more: the second one set aside never takes the place of the first.
        val second = file.readBytes()
        phone.kill()
        kept().let { k -> assertNull(k.load()); assertTrue(k.startEmpty()); assertTrue(k.save(listOf("d", "a"))) }
        assertEquals(2, asides().size)
        assertTrue(asides().any { it.readBytes().contentEquals(first) } && asides().any { it.readBytes().contentEquals(second) })

        phone.dead.clear()
        assertEquals(listOf("d", "a", "c", "b"), kept().load())
        assertTrue(asides().isEmpty())
        assertEquals(listOf("d", "a", "c", "b"), kept().load())
    }

    @Test fun setAsideStaysWhileItCannotBeSavedTogether() {
        kept().save(listOf("a"))
        file.renameTo(File(dir, "$NAME.unreadable"))
        val keys = DataKeyStore(dir, phone)
        val k = kept(keys)
        File(dir, "$NAME.tmp").mkdir()
        File(dir, "$NAME.tmp/full").writeText("no save works")
        file.writeText("[b")
        assertEquals(listOf("b", "a"), k.load())
        assertEquals(1, asides().size)
    }

    @Test fun aFileSealedWithAKeyFromBeforeANewStartOpens() {
        val keys = DataKeyStore(dir, phone)
        kept(keys).save(listOf("a"))
        val other = File(dir, "other").apply { writeBytes(file.readBytes()) }
        phone.kill()
        DataKeyStore(dir, phone).startNew()
        phone.dead.clear()
        assertTrue(other.exists())
        assertEquals(listOf("a"), kept().load())
        assertTrue(DataKeyStore(dir, phone).isCurrent(file.readBytes()))
    }

    @Test fun startEmptyWhileBusyChangesNothing() {
        kept().save(listOf("a"))
        val before = file.readBytes()
        phone.busy = true
        kept().let { k -> assertNull(k.load()); assertFalse(k.startEmpty()); assertTrue(k.shut) }
        assertArrayEquals(before, file.readBytes())
        phone.busy = false
        assertEquals(listOf("a"), kept().load())
    }

    @Test fun aSaveThatWasCutOffIsUsed() {
        kept().save(listOf("a"))
        file.renameTo(File(dir, "$NAME.tmp"))
        assertEquals(listOf("a"), kept().load())
        assertTrue(file.exists())
    }

    @Test fun aFirstSaveCutOffHalfwayIsKeptAndTheAppStarts() {
        kept().save(listOf("a"))
        File(dir, "$NAME.tmp").writeBytes(file.readBytes().copyOf(30))
        file.delete()
        val k = kept()
        assertEquals(emptyList<String>(), k.load())
        assertEquals(30L, dir.listFiles()!!.single { it.name.startsWith("$NAME.cutoff") }.length())
        assertFalse("nothing to tell or to wait for", k.hasAside)
    }

    @Test fun aDamagedFileIsKept() {
        file.writeText("nonsense")
        kept().let { k -> assertNull(k.load()); assertFalse(k.save(listOf("x"))); assertEquals("nonsense", file.readText()); assertTrue(k.startEmpty()) }
        assertEquals("nonsense", asides().single().readText())
    }

    @Test fun wipeTakesEverything() {
        kept().save(listOf("a"))
        listOf("$NAME.cutoff-19", "$NAME.unreadable", "$NAME.unreadable.17", "$NAME.unreadable-18", "$NAME.tmp", "another.json").forEach { File(dir, it).writeText("x") }
        kept().wipe()
        assertEquals(listOf("another.json"), dir.list()!!.filter { !it.startsWith("data.key") })
    }

    private fun running(retries: List<Long>, seen: MutableList<List<String>> = mutableListOf(), goOn: Boolean = false): Kept<List<String>> {
        val keys = DataKeyStore(dir, phone)
        return Kept(kept(keys), emptyList(), keys, scope, { synchronized(seen) { seen += it } }, goOn = goOn, retries = retries).also { it.start() }
    }

    private fun wait(what: suspend () -> Unit) = runBlocking { withTimeout(5_000) { what() } }

    @Test fun aBusyPhoneIsAskedAgainByItself() = wait {
        kept().save(listOf("a"))
        phone.busy = true
        val seen = mutableListOf<List<String>>()
        val k = running(List(200) { 20L }, seen)
        k.unreadable.first { it }
        assertFalse("not offered for a phone that is only busy", k.mayStartEmpty.value)
        assertFalse(k.change { it + "x" })
        phone.busy = false
        k.unreadable.first { !it }
        assertEquals(listOf("a"), seen.last())
        assertTrue(k.change { it + "b" })
        assertEquals(listOf("a", "b"), kept().load())
    }

    @Test fun startEmptyIsOfferedWhenTheKeyIsLostOrTryingAgainFailed() = wait {
        kept().save(listOf("a"))
        phone.busy = true
        running(emptyList()).let { k -> k.unreadable.first { it }; k.retry(); k.mayStartEmpty.first { it }; assertFalse(k.startEmpty()); assertTrue(k.unreadable.value) }
        phone.busy = false
        phone.kill()
        running(emptyList()).let { k -> k.mayStartEmpty.first { it }; assertTrue(k.startEmpty()); assertTrue(k.change { it + "n" }) }
        assertEquals(listOf("n"), kept().load())
        assertEquals(1, asides().size)
    }

    @Test fun aChangeThatCannotBeSavedIsTriedAgain() = wait {
        phone.busy = true
        val k = running(List(200) { 20L })
        assertTrue(k.change { it + "a" })
        assertFalse(file.exists())
        phone.busy = false
        while (!file.exists()) delay(10)
        assertEquals(listOf("a"), kept().load())
    }

    @Test fun aChangeThatWaitsIsWrittenByFlushOrTheNextChange() = wait {
        val k = running(emptyList())
        assertTrue(k.change(save = false) { it + "a" })
        assertFalse(file.exists())
        k.flush()
        assertEquals(listOf("a"), kept().load())
        k.wipe()
        assertFalse(file.exists())
        assertTrue(k.change { it + "b" })
        assertEquals(listOf("b"), kept().load())
    }

    @Test fun goingOnWhileBusyWaitsAndJoinsWhatIsThere() = wait {
        kept().save(listOf("a"))
        val before = file.readBytes()
        phone.busy = true
        val seen = mutableListOf<List<String>>()
        val k = running(List(200) { 20L }, seen, goOn = true)
        assertTrue(k.change { it + "b" })
        assertEquals("shown at once", listOf("b"), seen.last())
        assertTrue(k.unreadable.value && k.aside.value)
        assertArrayEquals(before, file.readBytes())
        assertTrue(asides().isEmpty())
        phone.busy = false
        k.unreadable.first { !it }
        k.flush()
        assertEquals(listOf("b", "a"), kept().load())
        assertEquals(listOf("b", "a"), seen.last())
        assertFalse(k.aside.value)
    }

    @Test fun goingOnWithoutTheKeyKeepsTheFileAsideAtTheFirstChange() = wait {
        kept().save(listOf("a"))
        val before = file.readBytes()
        phone.kill()
        val k = running(emptyList(), goOn = true)
        k.unreadable.first { it }
        assertArrayEquals("only looking changes nothing", before, file.readBytes())
        assertTrue(k.change { it + "b" })
        assertFalse(k.unreadable.value)
        assertTrue(k.aside.value)
        assertArrayEquals(before, asides().single().readBytes())
        assertTrue(SealedFile.isSealed(file))
        phone.dead.clear()
        val again = running(emptyList(), goOn = true)
        again.ready.first { it }
        assertFalse(again.aside.value)
        assertEquals(listOf("b", "a"), kept().load())
    }

    @Test fun aChangeIsSeenAtOnceWhileAnEarlierOneIsStillBeingWritten() = wait {
        val seen = java.util.Collections.synchronizedList(mutableListOf<List<String>>())
        val slow = object : KeyWrapper by phone { override fun wrap(plain: ByteArray): ByteArray { Thread.sleep(400); return phone.wrap(plain) } }
        val keys = DataKeyStore(dir, slow)
        val k = Kept(kept(keys), emptyList(), keys, scope, { seen += it }, retries = emptyList()).also { it.start() }
        k.ready.first { it }
        k.post { it + "a" }
        delay(50)
        k.post { it + "b" }
        assertEquals(listOf("a", "b"), seen.last())
        assertFalse("the first is still being written", file.exists())
        k.flush()
        assertEquals(listOf("a", "b"), kept().load())
    }

    @Test fun manyChangesAtOnceAreAllKept() = wait {
        val k = running(emptyList())
        k.ready.first { it }
        val jobs = (1..50).map { n -> scope.launch { k.change { it + "$n" } } }
        jobs.forEach { it.join() }
        assertEquals((1..50).map { "$it" }.toSet(), kept().load()!!.toSet())
    }

    private companion object { const val NAME = "things.json" }
}
