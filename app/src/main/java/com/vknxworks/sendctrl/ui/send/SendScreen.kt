package com.vknxworks.sendctrl.ui.send

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.TextSnippet
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.sendctrl.R
import com.vknxworks.sendctrl.container
import com.vknxworks.sendctrl.data.Picks
import com.vknxworks.sendctrl.data.settings.Favorite
import com.vknxworks.sendctrl.data.settings.SendMode
import com.vknxworks.sendctrl.net.Device
import com.vknxworks.sendctrl.net.Item
import com.vknxworks.sendctrl.ui.common.Segmented
import com.vknxworks.sendctrl.ui.common.bytes
import com.vknxworks.sendctrl.ui.common.deviceIcon
import com.vknxworks.sendctrl.ui.common.mimeIcon
import com.vknxworks.sendctrl.ui.common.toast
import com.vknxworks.sendctrl.ui.components.CtrlAlertDialog
import com.vknxworks.sendctrl.ui.components.CtrlButton
import com.vknxworks.sendctrl.ui.components.CtrlSquareButton
import com.vknxworks.sendctrl.ui.components.CtrlTextField
import com.vknxworks.sendctrl.ui.components.Group
import com.vknxworks.sendctrl.ui.components.GroupRow
import com.vknxworks.sendctrl.ui.components.SectionLabel
import com.vknxworks.sendctrl.ui.components.TabTitle
import com.vknxworks.sendctrl.ui.components.bottomClearance
import com.vknxworks.sendctrl.ui.lock.AppLock
import com.vknxworks.sendctrl.ui.nav.FavoritesRoute
import com.vknxworks.sendctrl.ui.nav.LocalNavigator
import com.vknxworks.sendctrl.ui.nav.Navigator
import com.vknxworks.sendctrl.ui.nav.SelectionRoute
import com.vknxworks.sendctrl.ui.nav.SendRoute
import com.vknxworks.sendctrl.ui.nav.TransferRoute
import com.vknxworks.sendctrl.ui.nav.WebShareRoute
import com.vknxworks.sendctrl.ui.nav.rememberTabListState
import com.vknxworks.sendctrl.ui.theme.CtrlColors
import com.vknxworks.sendctrl.ui.theme.Gutter
import com.vknxworks.sendctrl.ui.theme.PulseColors
import com.vknxworks.sendctrl.ui.theme.glass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Adds [items] to the selection, or says there was nothing to send. */
fun addToSelection(context: Context, items: List<Item>) {
    val hub = context.container.hub
    if (items.isEmpty()) {
        toast(context, R.string.nothing_to_send)
        return
    }
    hub.selection.value = hub.selection.value + items
}

/** Sends the selection to [devices] and shows the progress (one device) or says how many (several). */
fun sendTo(context: Context, nav: Navigator, devices: List<Device>) {
    val hub = context.container.hub
    if (hub.selection.value.isEmpty()) {
        toast(context, R.string.pick_first)
        return
    }
    if (devices.isEmpty()) return
    val ids = hub.send(devices)
    if (devices.size == 1) ids.firstOrNull()?.let { nav.navigate(TransferRoute(it)) }
    else toast(context, context.getString(R.string.sending_to_n, devices.size))
}

/** The four ways to pick something: files, a folder, a text, the clipboard. */
@Composable
fun rememberPickers(): Pickers {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var composing by remember { mutableStateOf(false) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch { addToSelection(context, withContext(Dispatchers.IO) { Picks.items(context, uris) }) }
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch { addToSelection(context, withContext(Dispatchers.IO) { Picks.folder(context, uri) }) }
    }
    if (composing) {
        TextDialog(stringResource(R.string.text), stringResource(R.string.add), onDismiss = { composing = false }) { text ->
            composing = false
            addToSelection(context, listOf(Item.text(text)))
        }
    }
    return Pickers(
        files = { AppLock.expectReturn(); runCatching { files.launch(arrayOf("*/*")) } },
        folder = { AppLock.expectReturn(); runCatching { folder.launch(null) } },
        text = { composing = true },
        paste = {
            val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
            scope.launch {
                val items = withContext(Dispatchers.IO) { Picks.clip(context, clip) }
                if (items.isEmpty()) toast(context, R.string.clipboard_empty) else addToSelection(context, items)
            }
        },
    )
}

class Pickers(val files: () -> Unit, val folder: () -> Unit, val text: () -> Unit, val paste: () -> Unit)

/** Text to send: shown as a message on the other device (a .txt file when it's long). */
@Composable
fun TextDialog(title: String, confirm: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    CtrlAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.text_note), style = MaterialTheme.typography.bodyMedium)
                CtrlTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 320.dp), minLines = 4)
            }
        },
        confirmButton = { TextButton(onClick = { onDone(text) }, enabled = text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = CtrlColors.Text) } },
    )
}

@Composable
private fun PickTile(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.glass().clickable(onClick = onClick).padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = CtrlColors.Text)
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** A short line for an item: a text's first line, or the file's name. */
fun itemTitle(i: Item, max: Int = 60): String =
    if (i.isText) (i.preview ?: i.name).lineSequence().firstOrNull().orEmpty().take(max) else i.name

/**
 * Send: pick files, a folder, a text or the clipboard, then tap a nearby device (or tick several in "Multiple", or
 * share by link). Refresh announces this phone again; Scan asks every address of the network (only when you tap
 * it); + adds a device by its address.
 */
@Composable
fun SendScreen() {
    val context = LocalContext.current
    val c = context.container
    val nav = LocalNavigator.current
    val hub = c.hub
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val selection by hub.selection.collectAsStateWithLifecycle()
    val devices by hub.devices.collectAsStateWithLifecycle()
    val picked by hub.picked.collectAsStateWithLifecycle()
    val scanning by hub.scanning.collectAsStateWithLifecycle()
    val pickers = rememberPickers()
    var adding by remember { mutableStateOf(false) }

    val lost by hub.lostPicks.collectAsStateWithLifecycle()
    lost?.let { (names, all) ->
        val more = if (all > names.size) listOf(stringResource(R.string.and_n_more, all - names.size)) else emptyList()
        CtrlAlertDialog(
            onDismissRequest = { hub.lostPicks.value = null },
            title = { Text(stringResource(R.string.picks_lost_title)) },
            text = { Text(stringResource(R.string.picks_lost_body) + "\n\n" + (names + more).joinToString("\n"), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { hub.lostPicks.value = null }) { Text(stringResource(android.R.string.ok)) } },
        )
    }

    // Discovering: announce whenever this tab comes on screen (the others answer by registering with us).
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_RESUME) c.appScope.launch { hub.engine().announce() }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    Column(Modifier.fillMaxSize()) {
        TabTitle(stringResource(R.string.tab_send), Modifier.statusBarsPadding()) {
            CtrlSquareButton(Icons.Outlined.FavoriteBorder, stringResource(R.string.favourites), onClick = { nav.navigate(FavoritesRoute) })
        }
        LazyColumn(state = rememberTabListState(SendRoute), modifier = Modifier.fillMaxSize()) {
            item { com.vknxworks.sendctrl.ui.common.IdentityUnreadable() }
            item { com.vknxworks.sendctrl.ui.common.SettingsShut() }
            item {
                SectionLabel(stringResource(R.string.selection), Modifier.padding(start = Gutter + 16.dp, top = 4.dp, bottom = 8.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = Gutter), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PickTile(Icons.AutoMirrored.Outlined.InsertDriveFile, stringResource(R.string.file), Modifier.weight(1f), pickers.files)
                    PickTile(Icons.Outlined.Folder, stringResource(R.string.folder), Modifier.weight(1f), pickers.folder)
                    PickTile(Icons.AutoMirrored.Outlined.TextSnippet, stringResource(R.string.text), Modifier.weight(1f), pickers.text)
                    PickTile(Icons.Outlined.ContentPaste, stringResource(R.string.paste), Modifier.weight(1f), pickers.paste)
                }
            }
            if (selection.isNotEmpty()) {
                item {
                    Group {
                        val count = if (selection.size == 1) stringResource(R.string.one_item) else stringResource(R.string.n_items, selection.size)
                        GroupRow(
                            count,
                            bytes(context, selection.sumOf { it.size }),
                            icon = Icons.AutoMirrored.Outlined.ViewList,
                            wordButton = true, trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { nav.navigate(SelectionRoute) }) { Text(stringResource(R.string.edit), color = CtrlColors.AccentText) }
                                    CtrlSquareButton(Icons.Outlined.ClearAll, stringResource(R.string.clear), onClick = { hub.selection.value = emptyList() }, size = 40.dp)
                                }
                            },
                        )
                        selection.take(3).forEach { i ->
                            GroupRow(itemTitle(i), bytes(context, i.size), icon = if (i.isText) Icons.AutoMirrored.Outlined.TextSnippet else mimeIcon(i.mime))
                        }
                        if (selection.size > 3) GroupRow(stringResource(R.string.and_n_more, selection.size - 3))
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(start = Gutter + 16.dp, end = Gutter, top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel(stringResource(R.string.nearby_devices), Modifier.weight(1f))
                    if (scanning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = CtrlColors.AccentText)
                    IconButton(onClick = { hub.refresh() }) { Icon(Icons.Outlined.Refresh, stringResource(R.string.refresh), tint = CtrlColors.Text) }
                    IconButton(onClick = { hub.scan(); toast(context, R.string.scanning_toast) }) { Icon(Icons.Outlined.Lan, stringResource(R.string.scan), tint = CtrlColors.Text) }
                    IconButton(onClick = { adding = true }) { Icon(Icons.Outlined.Add, stringResource(R.string.add_by_address), tint = CtrlColors.Text) }
                }
                Segmented(
                    listOf(SendMode.SINGLE to stringResource(R.string.mode_single), SendMode.MULTIPLE to stringResource(R.string.mode_multiple), SendMode.LINK to stringResource(R.string.mode_link)),
                    settings.sendMode,
                ) { m ->
                    hub.picked.value = emptySet()
                    c.appScope.launch { c.settings.update { it.copy(sendMode = m) } }
                }
                Spacer(Modifier.height(4.dp))
            }
            item {
                if (settings.sendMode == SendMode.LINK) {
                    Group {
                        GroupRow(stringResource(R.string.share_via_link), stringResource(R.string.share_via_link_sub), icon = Icons.Outlined.Language, showChevron = true, onClick = {
                            if (selection.isEmpty()) toast(context, R.string.pick_first)
                            else {
                                hub.startWebShare(selection, settings.webAutoAccept)
                                nav.navigate(WebShareRoute)
                            }
                        })
                    }
                } else {
                    val multiple = settings.sendMode == SendMode.MULTIPLE
                    Group {
                        if (devices.isEmpty()) {
                            GroupRow(stringResource(R.string.looking_for_devices), stringResource(R.string.looking_hint), icon = Icons.Outlined.Wifi)
                        }
                        devices.forEach { d ->
                            androidx.compose.runtime.key(d.fingerprint) {
                                DeviceRow(d, multiple, d.fingerprint in picked, settings.favorites.any { it.fingerprint == d.fingerprint }) {
                                    if (multiple) hub.picked.value = if (d.fingerprint in picked) picked - d.fingerprint else picked + d.fingerprint
                                    else sendTo(context, nav, listOf(d))
                                }
                            }
                        }
                    }
                    if (multiple) {
                        val n = devices.count { it.fingerprint in picked }
                        CtrlButton(
                            if (n == 1) stringResource(R.string.send_to_one) else stringResource(R.string.send_to_n, n),
                            onClick = { sendTo(context, nav, devices.filter { it.fingerprint in picked }) },
                            enabled = n > 0 && selection.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 8.dp),
                        )
                    }
                }
            }
            item { Spacer(Modifier.bottomClearance()) }
        }
    }
    if (adding) AddByAddressDialog(settings.port) { adding = false }
}

@Composable
private fun DeviceRow(d: Device, multiple: Boolean, checked: Boolean, favourite: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    GroupRow(
        d.alias,
        listOfNotNull(d.model, d.ip).joinToString(" · "),
        icon = deviceIcon(d.kind),
        onClick = onClick,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { toggleFavourite(context, d) }) {
                    Icon(if (favourite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder, stringResource(R.string.favourite), tint = if (favourite) PulseColors.Strong else CtrlColors.Muted)
                }
                if (multiple) Checkbox(checked, { onClick() }, colors = CheckboxDefaults.colors(checkedColor = PulseColors.Strong, checkmarkColor = PulseColors.OnStrong))
            }
        },
    )
}

fun toggleFavourite(context: Context, d: Device) {
    val c = context.container
    val added = c.settings.settings.value.favorites.none { it.fingerprint == d.fingerprint }
    c.appScope.launch {
        c.settings.update { s ->
            if (s.favorites.any { it.fingerprint == d.fingerprint }) s.copy(favorites = s.favorites.filterNot { it.fingerprint == d.fingerprint })
            else s.copy(favorites = s.favorites + Favorite(d.fingerprint, d.alias, d.ip, d.port, d.https, d.kind.key))
        }
    }
    toast(context, if (added) R.string.added_to_favourites else R.string.removed_from_favourites)
}

/** Adds a device by its address (IP, or IP:port). */
@Composable
fun AddByAddressDialog(defaultPort: Int, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val c = context.container
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf(defaultPort.toString()) }
    val portOk = port.isEmpty() || port.toIntOrNull() in 1..65535
    CtrlAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_by_address), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.add_by_address_note), style = MaterialTheme.typography.bodyMedium)
                CtrlTextField(host, { host = it.trim() }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.ip_address)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                CtrlTextField(port, { port = it.trim().take(9) }, Modifier.fillMaxWidth(), isError = !portOk, label = { Text(stringResource(R.string.port)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
        },
        confirmButton = {
            TextButton(enabled = host.isNotBlank() && portOk, onClick = {
                onDismiss()
                var h = host
                var p = port.toIntOrNull() ?: 53317
                val i = h.lastIndexOf(':')
                if (i > 0 && !h.substring(0, i).contains(':')) {
                    h.substring(i + 1).toIntOrNull()?.let { p = it; h = h.substring(0, i) }
                }
                toast(context, context.getString(R.string.looking_for, h))
                c.appScope.launch {
                    val d = withContext(Dispatchers.IO) { c.hub.probe(h, p) }
                    withContext(Dispatchers.Main) {
                        toast(context, if (d != null) context.getString(R.string.found_name, d.alias) else context.getString(R.string.no_device_at, "$h:$p"))
                    }
                }
            }) { Text(stringResource(R.string.add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = CtrlColors.Text) } },
    )
}
