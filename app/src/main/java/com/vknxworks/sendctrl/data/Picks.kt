package com.vknxworks.sendctrl.data

import android.content.ClipData
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.vknxworks.sendctrl.net.Item
import com.vknxworks.sendctrl.net.Names

/** Things to send from what Android hands over: picked files, a picked folder, shared items, the clipboard. */
object Picks {
    /** A file from a content URI (the file picker, another app's share), or null when it can't be read. */
    fun item(context: Context, uri: Uri, name: String? = null): Item? {
        val r = context.contentResolver
        var display: String? = null
        var size = -1L
        var modified = 0L
        runCatching {
            r.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { display = c.getString(it) }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let { size = c.getLong(it) }
                    c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED).takeIf { it >= 0 && !c.isNull(it) }?.let { modified = c.getLong(it) }
                }
            }
        }
        if (size < 0) size = runCatching { r.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L }.getOrDefault(-1L)
        if (size < 0) {
            // Some providers don't know: count.
            size = runCatching { r.openInputStream(uri)?.use { s -> var n = 0L; val b = ByteArray(64 * 1024); while (true) { val k = s.read(b); if (k < 0) break; n += k }; n } ?: -1L }.getOrDefault(-1L)
        }
        if (size < 0) return null
        val base = display ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        val mime = r.getType(uri)?.takeIf { it.contains('/') } ?: Saving.mimeFor(base)
        return Item(
            name = name ?: base,
            size = size,
            mime = mime,
            open = { r.openInputStream(uri) ?: throw java.io.IOException("can't read $base") },
            modified = Names.iso(modified),
            uri = uri.toString(),
        )
    }

    fun items(context: Context, uris: List<Uri>): List<Item> = uris.mapNotNull { item(context, it) }

    /** Everything in a picked folder (a tree URI), with "Folder/sub/file" names. */
    fun folder(context: Context, tree: Uri): List<Item> {
        val r = context.contentResolver
        val out = ArrayList<Item>()
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val rootName = runCatching {
            r.query(DocumentsContract.buildDocumentUriUsingTree(tree, rootId), arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: "Folder"
        fun walk(docId: String, prefix: String, depth: Int) {
            if (depth > 32) return
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val rows = ArrayList<Triple<String, String, String>>()
            runCatching {
                r.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use { c ->
                    while (c.moveToNext()) rows.add(Triple(c.getString(0), c.getString(1) ?: "file", c.getString(2) ?: ""))
                }
            }
            for ((id, name, mime) in rows.sortedBy { it.second }) {
                val path = "$prefix/$name"
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) walk(id, path, depth + 1)
                else item(context, DocumentsContract.buildDocumentUriUsingTree(tree, id), path)?.let(out::add)
            }
        }
        walk(rootId, rootName, 0)
        return out
    }

    /** The clipboard: files (content URIs) or text. */
    fun clip(context: Context, clip: ClipData?): List<Item> {
        clip ?: return emptyList()
        val uris = (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
        if (uris.isNotEmpty()) return items(context, uris)
        val text = (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).coerceToText(context)?.toString() }.joinToString("\n")
        return if (text.isBlank()) emptyList() else listOf(Item.text(text))
    }
}
