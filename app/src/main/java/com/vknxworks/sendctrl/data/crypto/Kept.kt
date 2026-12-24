package com.vknxworks.sendctrl.data.crypto

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * One file with things that exist nowhere else, encrypted at rest with the app's data key ([DataKeyStore], [SealedFile])
 * and never written unencrypted. (The same file in several Ctrl apps: only the package name differs.)
 *
 * - An ordinary file, from an earlier version, is still read, and is sealed then.
 * - A file that can't be opened is never written over ([shut]). Only [startEmpty], the user's own choice, moves it out
 *   of the way, under a name of its own (`<name>.unreadable-<time>`).
 * - What was kept aside and opens again joins what was saved since ([merge]), and is only deleted once that is on the
 *   disk and reads back the same.
 */
class KeptFile<T : Any>(
    private val dir: File,
    private val name: String,
    private val keys: DataKeyStore,
    private val empty: T,
    private val decode: (String) -> T,
    private val encode: (T) -> String,
    /** What is there now, with what an older copy has besides it. */
    val merge: (now: T, older: T) -> T,
) {
    private val file = File(dir, name)
    private val tmp = File(dir, "$name.tmp")

    /** There is a file and it can't be opened: nothing is written. */
    @Volatile
    var shut = false
        private set

    /** Copies that can't be opened are kept aside. Not a first save that was cut off: there was never more of it. */
    val hasAside: Boolean get() = asides().any { it.name.startsWith(name + ASIDE) }

    /** Reads the file; [empty] when there never was one, null when it can't be opened. */
    @Synchronized
    fun load(): T? {
        val own = readOwn()
        shut = own == null
        if (own == null) return null
        val back = asides().mapNotNull { f -> read(f)?.let { f to it } }
        val all = back.fold(own) { now, (_, more) -> merge(now, more) }
        val sealed = runCatching { file.readBytes() }.getOrNull()?.let { SealedFile.isSealed(it) && keys.isCurrent(it) }
        if ((back.isNotEmpty() || sealed == false) && save(all) && read(file)?.let(encode) == encode(all)) back.forEach { (f, _) -> f.delete() }
        return all
    }

    private fun readOwn(): T? {
        if (file.exists()) return read(file)
        if (!tmp.exists()) return empty
        // The app ended after writing a save and before it took the file's place: it is the newest copy.
        read(tmp)?.let { if (tmp.renameTo(file)) return it }
        // The key works and this doesn't open: a first save that was cut off halfway. Kept, but nothing to wait for.
        return if (keys.get(create = false) != null && setAside(tmp, CUT_OFF)) empty else null
    }

    private fun read(from: File): T? {
        val bytes = runCatching { from.readBytes() }.getOrNull() ?: return null
        val plain = if (SealedFile.isSealed(bytes)) keys.openSealed(bytes) ?: return null else bytes
        return runCatching { decode(String(plain, Charsets.UTF_8)) }.getOrNull()
    }

    /** Writes [value], sealed, in one step. False: nothing was written. */
    @Synchronized
    fun save(value: T): Boolean {
        if (shut) return false
        // An earlier save that never took the file's place is the only copy there is: not written over.
        if (!file.exists() && read(tmp) != null && !tmp.renameTo(file)) return false
        return runCatching {
            val sealed = keys.sealNew(encode(value).toByteArray(Charsets.UTF_8)) ?: return false
            SealedFile.writeAtomic(file, tmp, sealed)
            true
        }.getOrDefault(false)
    }

    /** Keeps what can't be opened aside, with its key, so new things can be saved. False: nothing changed that matters. */
    @Synchronized
    fun startEmpty(): Boolean {
        if (!shut) return true
        if (keys.startNew() == null) return false
        // A save that was cut off may be the newest copy there is: kept as well.
        if (tmp.exists() && !setAside(tmp)) return false
        if (file.exists() && !setAside(file)) return false
        shut = false
        return true
    }

    /** Deletes the file with every copy of it, also the ones that can't be opened. Throws when one stays. */
    @Synchronized
    fun wipe() {
        wipe(dir, name)
        shut = false
    }

    private fun setAside(from: File, mark: String = ASIDE): Boolean {
        var time = System.currentTimeMillis()
        while (File(dir, "$name$mark-$time").exists()) time++
        return from.renameTo(File(dir, "$name$mark-$time"))
    }

    /** Under every name earlier versions gave them, the newest first. */
    private fun asides(): List<File> =
        dir.listFiles().orEmpty().filter { it.isFile && (it.name.startsWith(name + ASIDE) || it.name.startsWith(name + CUT_OFF)) }
            .sortedByDescending { it.name }

    companion object {
        private const val ASIDE = ".unreadable"
        private const val CUT_OFF = ".cutoff"

        fun wipe(dir: File, name: String) {
            fun left() = dir.listFiles { f -> f.name == name || f.name == "$name.tmp" || f.name.startsWith(name + ASIDE) || f.name.startsWith(name + CUT_OFF) }.orEmpty()
            left().forEach { it.delete() }
            if (left().isNotEmpty()) throw java.io.IOException("not everything could be deleted")
        }
    }
}

/**
 * What a [KeptFile] holds, while the app runs. When the phone's secure storage doesn't answer it is asked again by
 * itself, further and further apart: for opening the file, and for saving what was changed meanwhile.
 *
 * With [goOn] the app can do without what the file holds: changes are taken while it can't be opened. They stay in
 * memory while the phone is only busy, and join the file once it opens. When the key is lost, the first change keeps
 * the file aside by itself and begins a new one ([aside] says so); it still joins if it ever opens again.
 */
class Kept<T : Any>(
    private val file: KeptFile<T>,
    private val empty: T,
    private val keys: DataKeyStore,
    private val scope: CoroutineScope,
    private val onChange: (T) -> Unit,
    private val goOn: Boolean = false,
    /** Told when a change can't be saved for now, also not at a second try. It is kept in memory and tried again. */
    private val onNotSaved: () -> Unit = {},
    private val retries: List<Long> = listOf(300L, 1_000L, 4_000L, 15_000L, 60_000L, 300_000L),
) {
    /** One at a time on the disk. [value] and [unsaved] have a lock of their own (this object), held only for a moment. */
    private val lock = Mutex()
    private var value = empty
    private var unsaved = false
    private var savingAgain = false

    private val _ready = MutableStateFlow(false)
    /** The file has been read, or can't be opened ([unreadable]). */
    val ready: StateFlow<Boolean> = _ready

    private val _unreadable = MutableStateFlow(false)
    /** There is a file and it can't be opened. It stays as it is, and nothing is saved while this is true. */
    val unreadable: StateFlow<Boolean> = _unreadable

    private val _mayStartEmpty = MutableStateFlow(false)
    /** [unreadable], and not only because the phone's secure storage is busy; or it still was after "Try again". */
    val mayStartEmpty: StateFlow<Boolean> = _mayStartEmpty

    private val _aside = MutableStateFlow(false)
    /** Something that can't be opened is there still: the file itself, or a copy kept aside. */
    val aside: StateFlow<Boolean> = _aside

    /** Reads the file. Once, when whoever listens is ready to. */
    fun start() {
        scope.launch(Dispatchers.IO) {
            open()
            for (pause in retries) {
                if (!_unreadable.value) break
                delay(pause)
                keys.reset()
                open()
            }
        }
    }

    private suspend fun open() = lock.withLock {
        // Opened, or started empty, in the meantime.
        if (_ready.value && !_unreadable.value) return@withLock
        val loaded = file.load()
        if (loaded == null) {
            _aside.value = true
            if (keys.state != DataKeyStore.State.BUSY) _mayStartEmpty.value = true
            _unreadable.value = true
        } else {
            opened(loaded)
            if (unsaved) write()
        }
        _ready.value = true
    }

    private fun opened(loaded: T) = synchronized(this) {
        // Changed while it couldn't be opened ([goOn]).
        value = if (unsaved) file.merge(value, loaded) else loaded
        onChange(value)
        begun()
    }

    private fun emptied() = synchronized(this) {
        value = empty
        unsaved = false
        onChange(value)
        begun()
    }

    /** There is a file to save to again. */
    private fun begun() {
        _unreadable.value = false
        _mayStartEmpty.value = false
        _aside.value = file.hasAside
    }

    /** "Try again". */
    fun retry() {
        scope.launch(Dispatchers.IO) {
            keys.reset()
            open()
            if (_unreadable.value) _mayStartEmpty.value = true
        }
    }

    /** The user's choice: keeps what can't be opened aside and starts empty. False: it didn't work, nothing changed. */
    suspend fun startEmpty(): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        lock.withLock {
            if (!_unreadable.value) return@withLock true
            if (!file.startEmpty()) return@withLock false
            emptied()
            true
        }
    }

    /**
     * Changes what is kept, after the first read. False when nothing changed: the file can't be opened (not with
     * [goOn]). It shows at once ([onChange]), before it is written. Without [save] it is written with the next change, or
     * by [flush].
     */
    suspend fun change(save: Boolean = true, transform: (T) -> T): Boolean {
        _ready.first { it }
        if (!apply(transform)) return false
        if (save) flush()
        return true
    }

    private fun apply(transform: (T) -> T): Boolean = synchronized(this) {
        if (_unreadable.value && !goOn) return false
        val next = transform(value)
        if (next !== value) {
            value = next
            unsaved = true
            onChange(next)
        }
        true
    }

    /** [change] without waiting for the disk: seen at once by whoever asks next, and written in the background. */
    fun post(transform: (T) -> T) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            _ready.first { it }
            // The writing never on the thread this was called from.
            if (apply(transform)) scope.launch(Dispatchers.IO) { flush() }
        }
    }

    /** Writes a change that waits. */
    suspend fun flush() = lock.withLock { if (unsaved && (goOn || !_unreadable.value)) write() }

    private suspend fun write() {
        if (!withContext(NonCancellable + Dispatchers.IO) { saveNow() } && !savingAgain) {
            savingAgain = true
            scope.launch(Dispatchers.IO) { saveAgain() }
        }
    }

    /** Call it with [lock] held. False: it isn't on the disk. */
    private fun saveNow(): Boolean {
        if (_unreadable.value) {
            if (!goOn) return false
            val loaded = file.load()
            if (loaded != null) opened(loaded)
            else if (keys.state == DataKeyStore.State.BUSY || !file.startEmpty()) return false
            begun()
        }
        val now = synchronized(this) { value }
        if (!file.save(now)) return false
        synchronized(this) { if (value === now) unsaved = false }
        return true
    }

    private suspend fun saveAgain() {
        // Not for a moment's hiccup: only when a second try fails too.
        if (retries.isEmpty()) runCatching { onNotSaved() }
        for ((i, pause) in retries.withIndex()) {
            delay(pause)
            keys.reset()
            val done = lock.withLock {
                if (unsaved) saveNow()
                if (!unsaved) savingAgain = false
                !savingAgain
            }
            if (done) return
            if (i == 0) runCatching { onNotSaved() }
        }
        lock.withLock { savingAgain = false }
    }

    /** Deletes everything, also what can't be opened ("Forgot PIN?"). Throws when a file stays. */
    suspend fun wipe() {
        _ready.first { it }
        lock.withLock {
            withContext(NonCancellable + Dispatchers.IO) { file.wipe() }
            emptied()
        }
    }
}
