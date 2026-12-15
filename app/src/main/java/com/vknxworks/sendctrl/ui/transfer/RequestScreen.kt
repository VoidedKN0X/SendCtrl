package com.vknxworks.sendctrl.ui.transfer

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.sendctrl.R
import com.vknxworks.sendctrl.container
import com.vknxworks.sendctrl.net.Device
import com.vknxworks.sendctrl.ui.common.bytes
import com.vknxworks.sendctrl.ui.common.deviceIcon
import com.vknxworks.sendctrl.ui.common.mimeIcon
import com.vknxworks.sendctrl.ui.common.toast
import com.vknxworks.sendctrl.ui.components.CtrlButton
import com.vknxworks.sendctrl.ui.components.CtrlSecondaryButton
import com.vknxworks.sendctrl.ui.components.Group
import com.vknxworks.sendctrl.ui.components.GroupRow
import com.vknxworks.sendctrl.ui.components.ScreenTopBar
import com.vknxworks.sendctrl.ui.lock.AppLock
import com.vknxworks.sendctrl.ui.nav.LocalNavigator
import com.vknxworks.sendctrl.ui.nav.TransferRoute
import com.vknxworks.sendctrl.ui.settings.destinationLabel
import com.vknxworks.sendctrl.ui.theme.CtrlColors
import com.vknxworks.sendctrl.ui.theme.CtrlType
import com.vknxworks.sendctrl.ui.theme.Gutter
import com.vknxworks.sendctrl.ui.theme.PulseColors

/** The other device: its type, name, model and address, and what it wants. */
@Composable
fun PeerHeader(d: Device, line: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).clip(RoundedCornerShape(24.dp)).background(PulseColors.Strong), contentAlignment = Alignment.Center) {
            Icon(deviceIcon(d.kind), null, Modifier.size(32.dp), tint = PulseColors.OnStrong)
        }
        Spacer(Modifier.height(12.dp))
        Text(d.alias, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(listOfNotNull(d.model, d.ip).joinToString(" · "), style = CtrlType.Data, color = CtrlColors.Muted, textAlign = TextAlign.Center)
        if (line.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(line, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        }
    }
}

/**
 * An incoming request: who sends what, tick the files you want, another folder for this transfer if you like,
 * then Accept or Decline. Back declines, as in the official apps.
 */
@Composable
fun RequestScreen(session: String) {
    val context = LocalContext.current
    val c = context.container
    val nav = LocalNavigator.current
    val requests by c.hub.requests.collectAsStateWithLifecycle()
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val r = remember { requests[session] }
    var checked by rememberSaveable { mutableStateOf(r?.files?.map { it.id }?.toSet() ?: emptySet()) }
    var dest by rememberSaveable { mutableStateOf<String?>(null) }
    var answered by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            dest = uri.toString()
        }
    }

    // Withdrawn by the sender or answered from the notification: nothing to show any more.
    LaunchedEffect(requests[session] == null) {
        if (requests[session] == null && !answered) {
            if (r != null) toast(context, context.getString(R.string.withdrew, r.sender.alias))
            nav.back()
        }
    }
    fun answer(accept: Boolean) {
        if (answered) return
        answered = true
        val ids = if (accept) checked else emptySet()
        c.hub.decide(session, ids, dest)
        nav.back()
        if (accept && ids.isNotEmpty()) nav.navigate(TransferRoute(session))
    }
    BackHandler { answer(false) }
    if (r == null) return

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.incoming_request), showBack = false)
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                val total = r.files.sumOf { it.size }
                PeerHeader(r.sender, if (r.files.size == 1) stringResource(R.string.wants_file, bytes(context, total)) else stringResource(R.string.wants_files, r.files.size, bytes(context, total)))
                if (!r.verified) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 6.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.GppMaybe, null, Modifier.size(18.dp), tint = CtrlColors.Error)
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.not_verified), style = MaterialTheme.typography.bodySmall, color = CtrlColors.Error)
                    }
                }
            }
            item {
                Group(stringResource(R.string.files)) {
                    r.files.forEach { f ->
                        val on = f.id in checked
                        GroupRow(
                            f.fileName,
                            bytes(context, f.size),
                            icon = mimeIcon(f.fileType),
                            onClick = { checked = if (on) checked - f.id else checked + f.id },
                            trailing = { Checkbox(on, { checked = if (on) checked - f.id else checked + f.id }, colors = CheckboxDefaults.colors(checkedColor = PulseColors.Strong, checkmarkColor = PulseColors.OnStrong)) },
                        )
                    }
                }
            }
            item {
                Group(stringResource(R.string.save_to)) {
                    GroupRow(destinationLabel(context, dest ?: settings.destination), icon = Icons.Outlined.Folder, showChevron = true, onClick = {
                        AppLock.expectReturn()
                        runCatching { pick.launch(null) }
                    })
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CtrlSecondaryButton(onClick = { answer(false) }, modifier = Modifier.weight(1f).height(56.dp)) { Text(stringResource(R.string.decline)) }
                    CtrlButton(stringResource(R.string.accept), onClick = { answer(true) }, modifier = Modifier.weight(1f), enabled = checked.isNotEmpty())
                }
                Spacer(Modifier.navigationBarsPadding().height(12.dp))
            }
        }
    }
}
