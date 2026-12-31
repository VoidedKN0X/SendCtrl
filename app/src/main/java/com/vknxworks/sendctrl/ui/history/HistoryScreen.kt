package com.vknxworks.sendctrl.ui.history

import android.net.Uri
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.sendctrl.R
import com.vknxworks.sendctrl.container
import com.vknxworks.sendctrl.data.Files
import com.vknxworks.sendctrl.data.HistoryEntry
import com.vknxworks.sendctrl.ui.common.bytes
import com.vknxworks.sendctrl.ui.common.copy
import com.vknxworks.sendctrl.ui.common.mimeIcon
import com.vknxworks.sendctrl.ui.common.openFile
import com.vknxworks.sendctrl.ui.common.showFolder
import com.vknxworks.sendctrl.ui.common.whenText
import com.vknxworks.sendctrl.ui.components.ConfirmDialog
import com.vknxworks.sendctrl.ui.components.CtrlAlertDialog
import com.vknxworks.sendctrl.ui.components.CtrlBottomSheet
import com.vknxworks.sendctrl.ui.components.CtrlSquareButton
import com.vknxworks.sendctrl.ui.components.Group
import com.vknxworks.sendctrl.ui.components.GroupRow
import com.vknxworks.sendctrl.ui.components.MessageView
import com.vknxworks.sendctrl.ui.components.ScreenTopBar
import com.vknxworks.sendctrl.ui.nav.LocalNavigator
import com.vknxworks.sendctrl.ui.nav.MessageRoute
import com.vknxworks.sendctrl.ui.theme.CtrlColors
import com.vknxworks.sendctrl.ui.theme.Gutter

/** One received file or message: tap to open it, ⋮ for more. */
@Composable
fun EntryRow(e: HistoryEntry) {
    val context = LocalContext.current
    val c = context.container
    val nav = LocalNavigator.current
    var menu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val title = if (e.isMessage) e.text.lineSequence().firstOrNull().orEmpty().take(80) else e.name
    val sub = if (e.isMessage) "${e.sender} · ${whenText(context, e.time)}" else "${e.sender} · ${bytes(context, e.size)} · ${whenText(context, e.time)}"
    fun open() {
        if (e.isMessage) nav.navigate(MessageRoute(c.hub.showMessage(e.sender, e.text)))
        else if (e.path.isNotEmpty()) openFile(context, e.path, e.mime, e.name)
    }
    GroupRow(
        title,
        sub,
        icon = if (e.isMessage) Icons.AutoMirrored.Outlined.Send else mimeIcon(e.mime),
        onClick = ::open,
        trailing = { CtrlSquareButton(Icons.Outlined.MoreVert, stringResource(R.string.more), onClick = { menu = true }, size = 40.dp) },
    )
    if (menu) {
        CtrlBottomSheet(onDismissRequest = { menu = false }) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = Gutter, vertical = 8.dp))
                if (e.isMessage) {
                    GroupRow(stringResource(R.string.copy), icon = Icons.Outlined.ContentCopy, onClick = { menu = false; copy(context, e.text) })
                } else if (e.path.isNotEmpty()) {
                    GroupRow(stringResource(R.string.open), icon = Icons.AutoMirrored.Outlined.OpenInNew, onClick = { menu = false; open() })
                    GroupRow(stringResource(R.string.show_in_folder), icon = Icons.Outlined.Folder, onClick = { menu = false; showFolder(context, e.path) })
                }
                GroupRow(stringResource(R.string.delete), icon = Icons.Outlined.Delete, iconTint = CtrlColors.Error, onClick = {
                    menu = false
                    if (e.isMessage || e.path.isEmpty()) c.history.remove(e.id, false) else deleting = true
                })
                Spacer(Modifier.navigationBarsPadding().height(12.dp))
            }
        }
    }
    if (deleting) {
        // The file may be gone already: then only the entry goes.
        val exists = remember(e.path) { Files.exists(context, Uri.parse(e.path)) }
        if (!exists) {
            deleting = false
            c.history.remove(e.id, false)
        } else {
            CtrlAlertDialog(
                onDismissRequest = { deleting = false },
                title = { Text(stringResource(R.string.delete_from_history), style = MaterialTheme.typography.titleLarge) },
                text = { Text(stringResource(R.string.also_delete_file, e.name), style = MaterialTheme.typography.bodyMedium) },
                confirmButton = {
                    TextButton(onClick = { deleting = false; c.history.remove(e.id, true) }) { Text(stringResource(R.string.delete_file_too), color = CtrlColors.Error) }
                },
                dismissButton = {
                    TextButton(onClick = { deleting = false; c.history.remove(e.id, false) }) { Text(stringResource(R.string.history_only), color = CtrlColors.Text) }
                },
                guard = true,
            )
        }
    }
}

/** The receive history: open a file, show it in its folder, copy a message, delete, clear. */
@Composable
fun HistoryScreen() {
    val context = LocalContext.current
    val c = context.container
    val list by c.history.entries.collectAsStateWithLifecycle()
    val aside by c.history.aside.collectAsStateWithLifecycle()
    var clearing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.history)) {
            if (list.isNotEmpty() || aside) CtrlSquareButton(Icons.Outlined.DeleteSweep, stringResource(R.string.clear_history), onClick = { clearing = true })
        }
        com.vknxworks.sendctrl.ui.common.HistoryUnreadable()
        if (list.isEmpty()) {
            MessageView(Icons.Outlined.History, stringResource(R.string.nothing_received), stringResource(R.string.history_empty_body))
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Group {
                        list.forEach { e -> androidx.compose.runtime.key(e.id) { EntryRow(e) } }
                    }
                }
                item { Spacer(Modifier.navigationBarsPadding().height(24.dp)) }
            }
        }
    }
    if (clearing) {
        ConfirmDialog(
            title = stringResource(R.string.clear_history_title),
            body = stringResource(R.string.clear_history_body) + if (aside) " " + stringResource(R.string.clear_history_aside) else "",
            confirm = stringResource(R.string.clear),
            onDismiss = { clearing = false },
            onConfirm = { clearing = false; c.history.clear() },
        )
    }
}
