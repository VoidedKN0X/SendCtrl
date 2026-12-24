package com.vknxworks.sendctrl.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.vknxworks.sendctrl.data.crypto.DataKeyStore
import com.vknxworks.sendctrl.data.crypto.Kept
import com.vknxworks.sendctrl.data.crypto.KeptFile
import com.vknxworks.sendctrl.net.HistorySink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** One thing that arrived: a file (where it was saved) or a message. The same fields as SendCtrl for Linux. */
@Serializable
data class HistoryEntry(
    val id: String = "",
    /** "file" or "message". */
    val kind: String = "file",
    val name: String = "",
    /** Where the file is: a content URI. */
    val path: String = "",
    val size: Long = 0,
    val mime: String = "",
    val sender: String = "",
    /** Unix seconds. */
    val time: Long = 0,
    val text: String = "",
) {
    val isMessage get() = kind == "message"
}

/**
 * The receive history, newest first (at most 500), sealed with the data key at rest and never written unencrypted
 * ([Kept]). Written by the engine, also while SendCtrl is in the background. While it can't be opened, what arrives is
 * kept in memory and joins it later; if its key is really lost it is kept aside and a new history starts.
 */
class History(
    private val dir: File,
    keys: DataKeyStore,
    private val scope: CoroutineScope,
    private val deleteFile: (String) -> Unit = {},
    onNotSaved: () -> Unit = {},
    retries: List<Long>? = null,
) : HistorySink {
    private val state = MutableStateFlow<List<HistoryEntry>>(emptyList())
    private val kept = file(dir, keys).let { f ->
        if (retries == null) Kept(f, emptyList(), keys, scope, onChange = { state.value = it }, goOn = true, onNotSaved = onNotSaved)
        else Kept(f, emptyList(), keys, scope, onChange = { state.value = it }, goOn = true, onNotSaved = onNotSaved, retries = retries)
    }

    val entries: StateFlow<List<HistoryEntry>> = state
    /** The history can't be opened now. What arrives meanwhile joins it later. */
    val unreadable: StateFlow<Boolean> = kept.unreadable
    /** There is an earlier history that can't be opened: the one in use, or one kept aside. */
    val aside: StateFlow<Boolean> = kept.aside

    init {
        kept.start()
    }

    /** "Try again". */
    fun retry() = kept.retry()

    /** A history that an old one joined can be longer: it keeps that length, and doesn't lose all of the rest at once. */
    private fun limit(size: Int) = maxOf(MAX, size)

    private fun change(f: (List<HistoryEntry>) -> List<HistoryEntry>) = kept.post { f(it).take(limit(it.size)) }

    private fun now() = System.currentTimeMillis() / 1000

    override fun addFile(sender: String, saved: String, name: String, size: Long, mime: String) =
        change { listOf(HistoryEntry(UUID.randomUUID().toString(), "file", name, saved, size, mime, sender, now())) + it }

    override fun addMessage(sender: String, text: String) =
        change { listOf(HistoryEntry(UUID.randomUUID().toString(), "message", sender = sender, time = now(), text = text, size = text.length.toLong(), mime = "text/plain")) + it }

    /** Removes the entry; with [deleteFile] the received file too. */
    fun remove(id: String, deleteFile: Boolean) {
        val gone = state.value.firstOrNull { it.id == id }
        change { list -> list.filterNot { it.id == id } }
        if (deleteFile && gone != null && gone.path.isNotEmpty()) scope.launch(Dispatchers.IO) { this@History.deleteFile(gone.path) }
    }

    /** Forgets the history, also one that can't be opened (the files stay). */
    fun clear() {
        scope.launch(Dispatchers.IO) { kept.wipe() }
    }

    /** At once, for "Forgot PIN?". */
    suspend fun clearNow() = kept.wipe()

    companion object {
        const val MAX = 500
        private val json = Json { ignoreUnknownKeys = true }
        private val ser = ListSerializer(HistoryEntry.serializer())

        fun file(dir: File, keys: DataKeyStore) = KeptFile(
            dir, "history.bin", keys, emptyList(),
            decode = { json.decodeFromString(ser, it) }, encode = { json.encodeToString(ser, it) },
            merge = { now, older -> (now + older).distinctBy { it.id }.sortedByDescending { it.time } },
        )
    }
}

/** Received files: whether they're still there, and deleting them. */
object Files {
    fun exists(context: Context, uri: Uri): Boolean = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { it.moveToFirst() } ?: false
    }.getOrDefault(false)

    fun delete(context: Context, uri: Uri): Boolean = runCatching {
        if (DocumentsContract.isDocumentUri(context, uri)) DocumentsContract.deleteDocument(context.contentResolver, uri)
        else context.contentResolver.delete(uri, null, null) > 0
    }.getOrDefault(false)
}
