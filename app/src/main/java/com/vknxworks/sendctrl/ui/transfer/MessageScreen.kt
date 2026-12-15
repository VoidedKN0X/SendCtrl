package com.vknxworks.sendctrl.ui.transfer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.vknxworks.sendctrl.R
import com.vknxworks.sendctrl.container
import com.vknxworks.sendctrl.net.Item
import com.vknxworks.sendctrl.ui.common.copy
import com.vknxworks.sendctrl.ui.common.firstLink
import com.vknxworks.sendctrl.ui.common.openLink
import com.vknxworks.sendctrl.ui.components.CtrlButton
import com.vknxworks.sendctrl.ui.components.CtrlSecondaryButton
import com.vknxworks.sendctrl.ui.components.ScreenTopBar
import com.vknxworks.sendctrl.ui.nav.LocalNavigator
import com.vknxworks.sendctrl.ui.nav.TransferRoute
import com.vknxworks.sendctrl.ui.send.TextDialog
import com.vknxworks.sendctrl.ui.theme.Gutter
import com.vknxworks.sendctrl.ui.theme.glass

/** A text or link that arrived: copy it, open the link, or reply to its sender. */
@Composable
fun MessageScreen(id: String) {
    val context = LocalContext.current
    val c = context.container
    val nav = LocalNavigator.current
    val m = remember(id) { c.hub.message(id) }
    var replying by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.message))
        if (m == null) return@Column
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            val sender = m.sender
            if (sender != null) PeerHeader(sender, stringResource(R.string.sent_you_a_message))
            else Text(m.alias, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = Gutter, vertical = 8.dp))
            SelectionContainer(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 12.dp).glass().padding(18.dp)) {
                Text(m.text, style = MaterialTheme.typography.bodyLarge)
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CtrlButton(stringResource(R.string.copy), onClick = { copy(context, m.text) }, modifier = Modifier.fillMaxWidth())
                firstLink(m.text)?.let { link ->
                    CtrlSecondaryButton(onClick = { openLink(context, link) }, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(stringResource(R.string.open_link)) }
                }
                if (sender != null) {
                    CtrlSecondaryButton(onClick = { replying = true }, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(stringResource(R.string.reply)) }
                }
            }
            Spacer(Modifier.navigationBarsPadding().height(24.dp))
        }
    }
    val sender = m?.sender
    if (replying && sender != null) {
        TextDialog(stringResource(R.string.reply), stringResource(R.string.send), onDismiss = { replying = false }) { text ->
            replying = false
            c.hub.send(listOf(sender), listOf(Item.text(text))).firstOrNull()?.let { nav.navigate(TransferRoute(it)) }
        }
    }
}
