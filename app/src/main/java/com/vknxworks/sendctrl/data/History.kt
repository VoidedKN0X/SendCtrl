package com.vknxworks.sendctrl.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.vknxworks.sendctrl.data.crypto.DataKeyStore
import com.vknxworks.sendctrl.data.crypto.SealedFile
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
 * The receive history, newest first (at most 500), sealed with the data key at rest. Written by the engine, also
 * while SendCtrl is in the background.
 */
class History(private val context: Context, private val keys: DataKeyStore, private val scope: CoroutineScope) : HistorySink {
    private val file = File(context.filesDir, "history.bin")
    private val tmp = File(context.filesDir, "history.bin.tmp")
    private val aside = File(context.filesDir, "history.bin.unreadable")
    private val json = Json { ignoreUnknownKeys = true }
    private val ser = ListSerializer(HistoryEntry.serializer())
    private val state = MutableStateFlow<List<HistoryEntry>>(emptyList())
    private var loaded = false

    val entries: StateFlow<List<HistoryEntry>> = state

    init {
        scope.launch(Dispatchers.IO) { synchronized(this@History) { load() } }
    }

    private fun load() {
        if (loaded) return
        loaded = true
        if (!file.exists()) return
        val key = keys.get(create = true) ?: return
        state.value = try {
            json.decodeFromString(ser, SealedFile.open(key, file.readBytes()).toString(Charsets.UTF_8))
        } catch (e: Exception) {
            runCatching { aside.delete(); file.renameTo(aside) }
            emptyList()
        }
    }

    private fun save(list: List<HistoryEntry>) {
        state.value = list
        val key = keys.get(create = true) ?: return
        val sealed = SealedFile.sealChecked(key, json.encodeToString(ser, list).toByteArray()) ?: return
        runCatching { SealedFile.writeAtomic(file, tmp, sealed) }
    }

    private fun change(f: (List<HistoryEntry>) -> List<HistoryEntry>) {
        synchronized(this) {
            load()
            save(f(state.value).take(MAX))
        }
    }

    private fun now() = System.currentTimeMillis() / 1000

    override fun addFile(sender: String, saved: String, name: String, size: Long, mime: String) =
        change { listOf(HistoryEntry(UUID.randomUUID().toString(), "file", name, saved, size, mime, sender, now())) + it }

    override fun addMessage(sender: String, text: String) =
        change { listOf(HistoryEntry(UUID.randomUUID().toString(), "message", sender = sender, time = now(), text = text, size = text.length.toLong(), mime = "text/plain")) + it }

    /** Removes the entry; with [deleteFile] the received file too. */
    fun remove(id: String, deleteFile: Boolean) {
        scope.launch(Dispatchers.IO) {
            var gone: HistoryEntry? = null
            change { list -> list.filterNot { e -> (e.id == id).also { if (it) gone = e } } }
            val e = gone
            if (deleteFile && e != null && e.path.isNotEmpty()) Files.delete(context, Uri.parse(e.path))
        }
    }

    /** Forgets the history (the files stay). */
    fun clear() {
        scope.launch(Dispatchers.IO) { change { emptyList() } }
    }

    /** At once, for "Forgot PIN?". */
    fun clearNow() = change { emptyList() }

    companion object {
        const val MAX = 500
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
