package com.vknxworks.sendctrl.ui.common

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.text.format.DateUtils
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.TextSnippet
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vknxworks.sendctrl.R
import com.vknxworks.sendctrl.data.Saving
import com.vknxworks.sendctrl.net.DeviceType
import com.vknxworks.sendctrl.ui.lock.AppLock
import com.vknxworks.sendctrl.ui.theme.CtrlColors
import com.vknxworks.sendctrl.ui.theme.Gutter
import com.vknxworks.sendctrl.ui.theme.PulseColors
import com.vknxworks.sendctrl.ui.theme.glass

/** "3.1 MB" (SI units, as on Linux). */
fun bytes(context: Context, n: Long): String = Formatter.formatFileSize(context, n.coerceAtLeast(0))

/** "14:03" today, "12 Dec, 14:03" before. */
fun whenText(context: Context, unixSeconds: Long): String {
    val ms = unixSeconds * 1000
    val flags = if (DateUtils.isToday(ms)) DateUtils.FORMAT_SHOW_TIME else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_NO_YEAR
    return DateUtils.formatDateTime(context, ms, flags)
}

/** "1:05" or "1:02:03". */
fun clock(secs: Long): String {
    val s = secs.coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun mimeIcon(mime: String): ImageVector = when {
    mime.startsWith("image") -> Icons.Outlined.Image
    mime.startsWith("video") -> Icons.Outlined.Movie
    mime.startsWith("audio") -> Icons.Outlined.Audiotrack
    mime.startsWith("text") -> Icons.AutoMirrored.Outlined.TextSnippet
    mime.contains("zip") || mime.contains("tar") || mime.contains("compressed") -> Icons.Outlined.FolderZip
    mime.contains("pdf") || mime.contains("document") -> Icons.Outlined.Description
    else -> Icons.AutoMirrored.Outlined.InsertDriveFile
}

fun deviceIcon(kind: DeviceType): ImageVector = when (kind) {
    DeviceType.MOBILE -> Icons.Outlined.PhoneAndroid
    DeviceType.DESKTOP -> Icons.Outlined.Computer
    DeviceType.WEB -> Icons.Outlined.Language
    DeviceType.HEADLESS -> Icons.Outlined.Terminal
    DeviceType.SERVER -> Icons.Outlined.Dns
}

fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
fun toast(context: Context, id: Int) = Toast.makeText(context, id, Toast.LENGTH_SHORT).show()

fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SendCtrl", text).apply { description.extras = android.os.PersistableBundle().apply { putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true) } })
    toast(context, R.string.copied)
}

/** The first web link in a message, for "Open link". */
fun firstLink(text: String): String? = Regex("""https?://[^\s<>"']+""").find(text)?.value?.trimEnd('.', ',', ')', ';', '!', '?')

fun openLink(context: Context, url: String) {
    try {
        AppLock.expectReturn()
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        toast(context, R.string.no_app_link)
    }
}

/** Opens a received file in another app. */
fun openFile(context: Context, uri: String, mime: String, name: String) {
    val u = Uri.parse(uri)
    if (!com.vknxworks.sendctrl.data.Files.exists(context, u)) {
        toast(context, R.string.file_gone)
        return
    }
    val type = mime.takeIf { it.contains('/') && it != "application/octet-stream" } ?: Saving.mimeFor(name)
    try {
        AppLock.expectReturn()
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(u, type)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (_: ActivityNotFoundException) {
        toast(context, R.string.no_app_file)
    }
}

/**
 * Shows the folder a received file is in, in the phone's Files app: Downloads/SendCtrl/… for files saved through
 * MediaStore, the picked folder otherwise.
 */
fun showFolder(context: Context, uri: String) {
    val u = Uri.parse(uri)
    val folder: Uri? = runCatching {
        if (DocumentsContract.isDocumentUri(context, u)) {
            val path = DocumentsContract.findDocumentPath(context.contentResolver, u)?.path
            val parent = path?.getOrNull(path.size - 2)
            if (parent != null) DocumentsContract.buildDocumentUriUsingTree(u, parent) else null
        } else {
            val rel = context.contentResolver.query(u, arrayOf(MediaStore.MediaColumns.RELATIVE_PATH), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            rel?.trimEnd('/')?.let { DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$it") }
        }
    }.getOrNull()
    val intents = listOfNotNull(
        folder?.let { Intent(Intent.ACTION_VIEW).setDataAndType(it, DocumentsContract.Document.MIME_TYPE_DIR) },
        Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS),
    )
    for (i in intents) {
        try {
            AppLock.expectReturn()
            context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
            return
        } catch (_: Exception) {
        }
    }
    toast(context, R.string.no_file_manager)
}

/** A row of choices in the pill look of the tab bar (Quick save, the send mode). */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = Gutter).glass(RoundedCornerShape(percent = 50)).padding(4.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (key, label) ->
            val on = key == selected
            val bg by animateColorAsState(if (on) PulseColors.TabFill else Color.Transparent, label = "seg-bg")
            val fg by animateColorAsState(if (on) PulseColors.TabInk else CtrlColors.Muted, label = "seg-fg")
            Box(
                Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(percent = 50)).background(bg)
                    .semantics { this.selected = on; role = Role.Tab }
                    .clickable { onPick(key) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = MaterialTheme.typography.labelLarge.fontSize * 0.6f, maxFontSize = MaterialTheme.typography.labelLarge.fontSize, stepSize = androidx.compose.ui.unit.TextUnit(1f, androidx.compose.ui.unit.TextUnitType.Sp)), modifier = Modifier.padding(horizontal = 8.dp))
            }
        }
    }
}
