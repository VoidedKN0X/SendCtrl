package com.vknxworks.sendctrl.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.vknxworks.sendctrl.net.IncomingFile
import com.vknxworks.sendctrl.net.Storage
import java.io.IOException
import java.io.OutputStream
import java.time.Instant

/**
 * Where received files go: Downloads/SendCtrl through MediaStore (no storage permission needed), or a folder you
 * picked (a Storage Access Framework tree you granted SendCtrl). Folders arrive with their folder structure; a name
 * that's taken gets " (1)", " (2)", … (MediaStore and the document providers do that themselves). A file shows up
 * only once it's complete: MediaStore keeps it pending until then, and a picked folder loses an unfinished file.
 */
class Saving(private val context: Context, private val folder: () -> String) : Storage {
    override fun create(destination: String?, relative: String, mime: String, modified: Instant?): IncomingFile {
        val parts = relative.split('/')
        val name = parts.last()
        val dirs = parts.dropLast(1)
        val type = mimeFor(name)
        val dest = destination ?: folder().ifEmpty { null }
        return if (dest == null) mediaStore(dirs, name, type) else tree(Uri.parse(dest), dirs, name, type)
    }

    private fun mediaStore(dirs: List<String>, name: String, type: String): IncomingFile {
        val r = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, type)
            put(MediaStore.Downloads.RELATIVE_PATH, (listOf(DEFAULT_FOLDER) + dirs).joinToString("/"))
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = r.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: throw IOException("MediaStore refused the file")
        val out = try {
            r.openOutputStream(uri, "w") ?: throw IOException("no stream")
        } catch (e: Exception) {
            r.delete(uri, null, null)
            throw e
        }
        return object : IncomingFile {
            override val output: OutputStream = out
            override fun commit(): String {
                out.close()
                r.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
                return uri.toString()
            }
            override fun abort() {
                runCatching { out.close() }
                runCatching { r.delete(uri, null, null) }
            }
        }
    }

    private fun tree(tree: Uri, dirs: List<String>, name: String, type: String): IncomingFile {
        val r = context.contentResolver
        var parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        for (d in dirs) parent = childDir(tree, parent, d)
        val doc = DocumentsContract.createDocument(r, parent, type, name) ?: throw IOException("the folder refused the file")
        val out = try {
            r.openOutputStream(doc, "w") ?: throw IOException("no stream")
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(r, doc) }
            throw e
        }
        return object : IncomingFile {
            override val output: OutputStream = out
            override fun commit(): String {
                out.close()
                return doc.toString()
            }
            override fun abort() {
                runCatching { out.close() }
                runCatching { DocumentsContract.deleteDocument(r, doc) }
            }
        }
    }

    /** The folder [name] in [parent], made when it isn't there. */
    private fun childDir(tree: Uri, parent: Uri, name: String): Uri {
        val r = context.contentResolver
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(parent))
        r.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                if (c.getString(1) == name && c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                    return DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
                }
            }
        }
        return DocumentsContract.createDocument(r, parent, DocumentsContract.Document.MIME_TYPE_DIR, name) ?: throw IOException("can't make the folder $name")
    }

    companion object {
        /** Downloads/SendCtrl, as on Linux. */
        const val DEFAULT_FOLDER = "Download/SendCtrl"

        /**
         * The type from the name's extension, so MediaStore and the folder keep the name as it is (they add an
         * extension when the type doesn't match it). Unknown extensions stay "application/octet-stream".
         */
        fun mimeFor(name: String): String {
            val ext = name.substringAfterLast('.', "").lowercase()
            if (ext.isEmpty()) return "application/octet-stream"
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }
    }
}
