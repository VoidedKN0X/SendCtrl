package com.vknxworks.sendctrl.ui.receive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material.icons.outlined.WifiTetheringOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.sendctrl.R
import com.vknxworks.sendctrl.container
import com.vknxworks.sendctrl.net.QuickSave
import com.vknxworks.sendctrl.ui.common.Segmented
import com.vknxworks.sendctrl.ui.common.toast
import com.vknxworks.sendctrl.ui.components.CtrlSquareButton
import com.vknxworks.sendctrl.ui.components.Group
import com.vknxworks.sendctrl.ui.components.GroupRow
import com.vknxworks.sendctrl.ui.components.SectionLabel
import com.vknxworks.sendctrl.ui.components.StatusTag
import com.vknxworks.sendctrl.ui.components.TabTitle
import com.vknxworks.sendctrl.ui.components.bottomClearance
import com.vknxworks.sendctrl.ui.history.EntryRow
import com.vknxworks.sendctrl.ui.nav.HistoryRoute
import com.vknxworks.sendctrl.ui.nav.LocalNavigator
import com.vknxworks.sendctrl.ui.nav.ReceiveRoute
import com.vknxworks.sendctrl.ui.nav.rememberTabListState
import com.vknxworks.sendctrl.ui.settings.destinationLabel
import com.vknxworks.sendctrl.ui.theme.CtrlColors
import com.vknxworks.sendctrl.ui.theme.CtrlHeroRing
import com.vknxworks.sendctrl.ui.theme.CtrlType
import com.vknxworks.sendctrl.ui.theme.Gutter
import kotlinx.coroutines.launch

/**
 * Receive: who you are to other devices (name, address, port and short device ID), whether SendCtrl is ready to
 * receive, Quick save (off, favourites, on) and the latest of what arrived.
 */
@Composable
fun ReceiveScreen() {
    val context = LocalContext.current
    val c = context.container
    val nav = LocalNavigator.current
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val server by c.hub.server.collectAsStateWithLifecycle()
    val addresses by c.hub.addresses.collectAsStateWithLifecycle()
    val fp by c.hub.fingerprint.collectAsStateWithLifecycle()
    val port by c.hub.port.collectAsStateWithLifecycle()
    val history by c.history.entries.collectAsStateWithLifecycle()
    // Not while this phone's identity can't be opened: there is no engine then.
    val ready = server.running && settings.receive
    // "Visible only while Receive is open" (Settings): the hub knows when this tab is on screen.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        c.hub.receiveOpen.value = true
        onPauseOrDispose { c.hub.receiveOpen.value = false }
    }
    // First start: offer to protect receiving with a PIN (once; Settings > Require PIN does the same later).
    var askPin by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val loaded by c.settings.loaded.collectAsStateWithLifecycle()
    // Not over the page that says this phone's identity can't be opened: no PIN can be saved then.
    val secretsRead by c.secrets.ready.collectAsStateWithLifecycle()
    val secretsShut by c.secrets.unreadable.collectAsStateWithLifecycle()
    if (loaded && secretsRead && !secretsShut && !settings.pinOffered && !settings.requirePin && !askPin) {
        com.vknxworks.sendctrl.ui.components.CtrlAlertDialog(
            onDismissRequest = { c.appScope.launch { c.settings.update { it.copy(pinOffered = true) } } },
            title = { androidx.compose.material3.Text(stringResource(R.string.pin_offer_title), style = androidx.compose.material3.MaterialTheme.typography.titleLarge) },
            text = { androidx.compose.material3.Text(stringResource(R.string.pin_offer_body)) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { askPin = true }) { androidx.compose.material3.Text(stringResource(R.string.pin_offer_set)) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { c.appScope.launch { c.settings.update { it.copy(pinOffered = true) } } }) { androidx.compose.material3.Text(stringResource(R.string.pin_offer_later), color = com.vknxworks.sendctrl.ui.theme.CtrlColors.Text) } },
        )
    }
    if (askPin) {
        com.vknxworks.sendctrl.ui.transfer.PinDialog(stringResource(R.string.receive_pin), stringResource(R.string.receive_pin_body), stringResource(R.string.save), onDismiss = { askPin = false; c.appScope.launch { c.settings.update { it.copy(pinOffered = true) } } }) { pin ->
            askPin = false
            c.appScope.launch {
                val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { c.secrets.setReceivePin(pin) }
                c.settings.update { it.copy(pinOffered = true, requirePin = ok || it.requirePin) }
                if (ok) c.hub.pinChanged()
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TabTitle(stringResource(R.string.tab_receive), Modifier.statusBarsPadding()) {
            CtrlSquareButton(Icons.Outlined.History, stringResource(R.string.history), onClick = { nav.navigate(HistoryRoute) })
        }
        LazyColumn(state = rememberTabListState(ReceiveRoute), modifier = Modifier.fillMaxSize()) {
            item { com.vknxworks.sendctrl.ui.common.IdentityUnreadable() }
            item { com.vknxworks.sendctrl.ui.common.SettingsShut() }
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = Gutter), horizontalAlignment = Alignment.CenterHorizontally) {
                    CtrlHeroRing(if (ready) 1f else 0f, size = 200.dp, stroke = 14.dp) {
                        Icon(if (ready) Icons.Outlined.WifiTethering else Icons.Outlined.WifiTetheringOff, null, Modifier.size(54.dp), tint = if (ready) CtrlColors.Text else CtrlColors.Muted)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(settings.alias, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(6.dp))
                    val addr = if (addresses.isEmpty()) stringResource(R.string.no_network) else addresses.joinToString(" · ")
                    Text("$addr · ${stringResource(R.string.port_word)} ${if (port > 0) port else settings.port} · #${fp.take(4)}", style = CtrlType.Data, color = CtrlColors.Muted, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    StatusTag(stringResource(if (ready) R.string.ready_to_receive else R.string.not_receiving), ready)
                    Spacer(Modifier.height(10.dp))
                    val shut by c.hub.unreadable.collectAsStateWithLifecycle()
                    val settingsShut by c.settings.safe.unreadable.collectAsStateWithLifecycle()
                    val hint = when {
                        settingsShut -> stringResource(R.string.settings_shut)
                        shut -> stringResource(R.string.identity_unreadable_notify)
                        server.error != null -> stringResource(R.string.listen_failed, port.takeIf { it > 0 } ?: settings.port, server.error ?: "")
                        !settings.receive -> stringResource(R.string.receiving_off)
                        !server.multicast -> stringResource(R.string.no_network_hint)
                        else -> stringResource(R.string.receive_hint)
                    }
                    Text(hint, style = MaterialTheme.typography.bodyMedium, color = CtrlColors.Muted, textAlign = TextAlign.Center)
                }
            }
            item {
                SectionLabel(stringResource(R.string.quick_save), Modifier.padding(start = Gutter + 16.dp, top = 22.dp, bottom = 8.dp))
                val labels = mapOf(QuickSave.OFF to R.string.off, QuickSave.FAVORITES to R.string.favourites, QuickSave.ON to R.string.on)
                Segmented(QuickSave.entries.map { it to stringResource(labels.getValue(it)) }, settings.quickSave) { q ->
                    c.appScope.launch { c.settings.update { it.copy(quickSave = q) } }
                    if (q == QuickSave.ON) toast(context, R.string.quick_save_on_toast)
                }
                Text(
                    stringResource(R.string.quick_save_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = CtrlColors.Muted,
                    modifier = Modifier.padding(start = Gutter + 16.dp, end = Gutter + 4.dp, top = 8.dp),
                )
            }
            item {
                Spacer(Modifier.height(8.dp))
                Group(stringResource(R.string.recently_received)) {
                    if (history.isEmpty()) {
                        GroupRow(stringResource(R.string.nothing_received), stringResource(R.string.files_saved_in, destinationLabel(context, settings.destination)), icon = Icons.Outlined.Download)
                    } else {
                        history.take(5).forEach { EntryRow(it) }
                        GroupRow(stringResource(R.string.see_all), showChevron = true, onClick = { nav.navigate(HistoryRoute) })
                    }
                }
            }
            item { Spacer(Modifier.bottomClearance()) }
        }
    }
}
