package com.vknxworks.sendctrl.ui.transfer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.sendctrl.R
import com.vknxworks.sendctrl.container
import com.vknxworks.sendctrl.ui.common.copy
import com.vknxworks.sendctrl.ui.components.CtrlButton
import com.vknxworks.sendctrl.ui.components.CtrlSquareButton
import com.vknxworks.sendctrl.ui.components.Group
import com.vknxworks.sendctrl.ui.components.GroupRow
import com.vknxworks.sendctrl.ui.components.GroupSwitch
import com.vknxworks.sendctrl.ui.components.ScreenTopBar
import com.vknxworks.sendctrl.ui.nav.LocalNavigator
import com.vknxworks.sendctrl.ui.theme.CtrlColors
import com.vknxworks.sendctrl.ui.theme.CtrlHeroRing
import com.vknxworks.sendctrl.ui.theme.CtrlType
import com.vknxworks.sendctrl.ui.theme.Gutter
import kotlinx.coroutines.launch

/**
 * Share via link: the web address(es) to open, the browsers that may download, "Accept automatically", and Stop.
 * Leaving the screen stops sharing and switches back to HTTPS.
 */
@Composable
fun WebShareScreen() {
    val context = LocalContext.current
    val c = context.container
    val nav = LocalNavigator.current
    val hub = c.hub
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val addresses by hub.addresses.collectAsStateWithLifecycle()
    val clients by hub.webClients.collectAsStateWithLifecycle()
    val port by hub.port.collectAsStateWithLifecycle()
    val count = remember { hub.selection.value.size }
    DisposableEffect(Unit) { onDispose { hub.stopWebShare() } }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.share_via_link))
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = Gutter), horizontalAlignment = Alignment.CenterHorizontally) {
                    CtrlHeroRing(1f, size = 150.dp, stroke = 10.dp) { Icon(Icons.Outlined.Language, null, Modifier.size(42.dp), tint = CtrlColors.Text) }
                    Text(stringResource(R.string.open_this_address), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                }
            }
            item {
                Group {
                    if (addresses.isEmpty()) GroupRow(stringResource(R.string.no_network), stringResource(R.string.connect_first), icon = Icons.Outlined.WifiOff)
                    addresses.forEach { a ->
                        val url = "http://$a:${port.takeIf { it > 0 } ?: settings.port}"
                        GroupRow(url, icon = Icons.Outlined.Language, trailing = { CtrlSquareButton(Icons.Outlined.ContentCopy, stringResource(R.string.copy), onClick = { copy(context, url) }, size = 40.dp) })
                    }
                }
                Text(
                    if (count == 1) stringResource(R.string.one_item_shared) else stringResource(R.string.n_items_shared, count),
                    style = CtrlType.Data, color = CtrlColors.Muted, modifier = Modifier.padding(horizontal = Gutter + 16.dp),
                )
            }
            item {
                Group(stringResource(R.string.browsers)) {
                    if (clients.isEmpty()) GroupRow(stringResource(R.string.no_browser), icon = Icons.Outlined.HourglassEmpty)
                    clients.forEach { GroupRow(it, stringResource(R.string.can_download), icon = Icons.Outlined.Language) }
                }
                Group {
                    GroupSwitch(stringResource(R.string.accept_automatically), stringResource(R.string.accept_automatically_sub), checked = settings.webAutoAccept, icon = Icons.Outlined.TaskAlt) { on ->
                        hub.setWebAutoAccept(on)
                        c.appScope.launch { c.settings.update { it.copy(webAutoAccept = on) } }
                    }
                }
                CtrlButton(stringResource(R.string.stop_sharing), onClick = { nav.back() }, modifier = Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 12.dp))
                Spacer(Modifier.navigationBarsPadding().height(12.dp))
            }
        }
    }
}
