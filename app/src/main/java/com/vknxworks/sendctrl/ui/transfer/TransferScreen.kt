package com.vknxworks.sendctrl.ui.transfer

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.SyncAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.sendctrl.R
import com.vknxworks.sendctrl.container
import com.vknxworks.sendctrl.net.FileState
import com.vknxworks.sendctrl.net.Transfer
import com.vknxworks.sendctrl.net.TransferState
import com.vknxworks.sendctrl.ui.common.bytes
import com.vknxworks.sendctrl.ui.common.clock
import com.vknxworks.sendctrl.ui.common.mimeIcon
import com.vknxworks.sendctrl.ui.common.showFolder
import com.vknxworks.sendctrl.ui.components.CtrlButton
import com.vknxworks.sendctrl.ui.components.CtrlSecondaryButton
import com.vknxworks.sendctrl.ui.components.Group
import com.vknxworks.sendctrl.ui.components.GroupRow
import com.vknxworks.sendctrl.ui.components.ScreenTopBar
import com.vknxworks.sendctrl.ui.nav.LocalNavigator
import com.vknxworks.sendctrl.ui.theme.CtrlColors
import com.vknxworks.sendctrl.ui.theme.CtrlHeroRing
import com.vknxworks.sendctrl.ui.theme.CtrlType
import com.vknxworks.sendctrl.ui.theme.Gutter
import kotlinx.coroutines.delay

@Composable
fun stateText(t: Transfer): String = when (t.state) {
    TransferState.WAITING -> if (t.incoming) stringResource(R.string.waiting) else stringResource(R.string.waiting_for, t.peer.alias)
    TransferState.RUNNING -> stringResource(if (t.incoming) R.string.receiving else R.string.sending)
    TransferState.FINISHED -> stringResource(if (t.message != null) R.string.message_delivered else R.string.done)
    TransferState.DECLINED -> stringResource(R.string.state_declined, t.peer.alias)
    TransferState.CANCELLED -> stringResource(R.string.cancelled)
    TransferState.CANCELLED_BY_PEER -> stringResource(R.string.state_peer_cancelled, t.peer.alias)
    TransferState.FAILED -> when (val e = t.error) {
        "busy" -> stringResource(R.string.state_busy, t.peer.alias)
        "too-many-pins" -> stringResource(R.string.too_many_pins)
        null, "" -> stringResource(R.string.some_failed)
        else -> stringResource(R.string.failed_error, e)
    }
}

/**
 * A transfer's progress, either way: the percentage in the ring, speed and time left, every file with its state,
 * Cancel while it runs and Done (or Open folder) when it's over. With "Auto finish" a finished receive closes itself.
 */
@Composable
fun TransferScreen(id: String) {
    val context = LocalContext.current
    val c = context.container
    val nav = LocalNavigator.current
    val all by c.hub.transfers.collectAsStateWithLifecycle()
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val t = all[id] ?: c.hub.transfer(id)
    // Speed over the last second or so, smoothed (as on Linux).
    var speed by remember { mutableStateOf(0.0) }
    var mark by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var markBytes by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(t?.state) {
        while (t != null && !t.state.ended) {
            delay(500)
            now = System.currentTimeMillis()
        }
    }
    val done = t?.done ?: 0L
    LaunchedEffect(done, now) {
        val dt = (System.currentTimeMillis() - mark) / 1000.0
        if (dt >= 0.8) {
            val inst = (done - markBytes).coerceAtLeast(0) / dt
            speed = if (speed == 0.0) inst else speed * 0.6 + inst * 0.4
            mark = System.currentTimeMillis()
            markBytes = done
        }
    }
    var closed by remember { mutableStateOf(false) }
    LaunchedEffect(t?.state) {
        if (t != null && t.incoming && t.state == TransferState.FINISHED && settings.autoFinish && !closed) {
            closed = true
            delay(1200)
            nav.back()
        }
    }

    Column(Modifier.fillMaxSize()) {
        val title = when {
            t == null -> stringResource(R.string.transfer)
            t.incoming -> stringResource(R.string.from_name, t.peer.alias)
            else -> stringResource(R.string.to_name, t.peer.alias)
        }
        ScreenTopBar(title)
        if (t == null) return@Column
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                val total = t.total
                val frac = if (total == 0L) (if (t.state == TransferState.FINISHED) 1f else 0f) else (t.done.toFloat() / total)
                Column(Modifier.fillMaxWidth().padding(horizontal = Gutter), horizontalAlignment = Alignment.CenterHorizontally) {
                    CtrlHeroRing(frac, size = 200.dp, stroke = 14.dp) {
                        Text("${(frac * 100).toInt().coerceIn(0, 100)}%", style = MaterialTheme.typography.displaySmall)
                    }
                    Text(stateText(t), style = MaterialTheme.typography.titleMedium, color = if (t.state.ended && t.state != TransferState.FINISHED) CtrlColors.Error else CtrlColors.Text, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(6.dp))
                    val parts = mutableListOf("${bytes(context, t.done)} / ${bytes(context, total)}")
                    if (t.state == TransferState.RUNNING && speed > 0) {
                        parts += "${bytes(context, speed.toLong())}/s"
                        parts += stringResource(R.string.time_left, clock(((total - t.done).coerceAtLeast(0) / speed).toLong()))
                    }
                    if (t.state.ended) parts += stringResource(R.string.took, clock(((if (t.ended > 0) t.ended else now) - t.started) / 1000))
                    Text(parts.joinToString(" · "), style = CtrlType.Data, color = CtrlColors.Muted, textAlign = TextAlign.Center)
                    Text("${t.peer.ip}:${t.peer.port}", style = CtrlType.Data, color = CtrlColors.Muted)
                }
            }
            item {
                Group(stringResource(R.string.files)) {
                    t.files.forEach { f ->
                        val detail = when (f.state) {
                            FileState.RUNNING -> "${bytes(context, f.done)} / ${bytes(context, f.size)}"
                            FileState.SKIPPED -> stringResource(R.string.skipped)
                            FileState.FAILED -> stringResource(R.string.failed)
                            else -> bytes(context, f.size)
                        }
                        val (icon, tint) = when (f.state) {
                            FileState.DONE -> Icons.Outlined.CheckCircle to CtrlColors.AccentText
                            FileState.FAILED -> Icons.Outlined.ErrorOutline to CtrlColors.Error
                            FileState.SKIPPED -> Icons.Outlined.Block to CtrlColors.Muted
                            FileState.RUNNING -> Icons.Outlined.SyncAlt to CtrlColors.Text
                            FileState.WAITING -> Icons.Outlined.HourglassEmpty to CtrlColors.Muted
                        }
                        GroupRow(f.name, detail, icon = mimeIcon(f.mime), trailing = { Icon(icon, null, Modifier.size(20.dp), tint = tint) })
                    }
                }
            }
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!t.state.ended) {
                        CtrlSecondaryButton(onClick = { c.hub.cancel(t.id) }, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(stringResource(R.string.cancel)) }
                    } else {
                        val saved = t.files.firstOrNull { it.saved != null }?.saved
                        if (t.incoming && saved != null) {
                            CtrlSecondaryButton(onClick = { showFolder(context, saved) }, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(stringResource(R.string.open_folder)) }
                        }
                        CtrlButton(stringResource(R.string.done), onClick = { nav.back() }, modifier = Modifier.fillMaxWidth())
                    }
                }
                Spacer(Modifier.navigationBarsPadding().height(12.dp))
            }
        }
    }
}
