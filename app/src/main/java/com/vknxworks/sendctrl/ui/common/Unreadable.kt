package com.vknxworks.sendctrl.ui.common

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.sendctrl.R
import com.vknxworks.sendctrl.container
import com.vknxworks.sendctrl.ui.components.ConfirmDialog
import com.vknxworks.sendctrl.ui.theme.Gutter
import com.vknxworks.sendctrl.ui.components.PillButton
import com.vknxworks.sendctrl.ui.components.WarningCard
import com.vknxworks.sendctrl.ui.theme.CtrlColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Why SendCtrl neither receives nor sends: this phone's identity can't be opened. Nothing while it can. */
@Composable
fun IdentityUnreadable() {
    val app = LocalContext.current.applicationContext
    val c = app.container
    val shut by c.secrets.unreadable.collectAsStateWithLifecycle()
    val mayStart by c.secrets.mayStartNew.collectAsStateWithLifecycle()
    var asking by remember { mutableStateOf(false) }
    if (!shut) return
    Column(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        WarningCard(stringResource(R.string.identity_unreadable), Icons.Outlined.Lock)
        PillButton(stringResource(R.string.unreadable_try), { c.secrets.retry() }, Modifier.fillMaxWidth())
        if (mayStart) {
            TextButton(onClick = { asking = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.identity_start_new), color = CtrlColors.Muted) }
        }
    }
    if (asking) {
        ConfirmDialog(
            title = stringResource(R.string.identity_start_title),
            body = stringResource(R.string.identity_start_body),
            confirm = stringResource(R.string.identity_start_new),
            onDismiss = { asking = false },
            onConfirm = {
                asking = false
                c.appScope.launch {
                    if (!c.secrets.startNew()) withContext(Dispatchers.Main) { Toast.makeText(app, R.string.start_empty_failed, Toast.LENGTH_LONG).show() }
                }
            },
        )
    }
}

/** Why SendCtrl neither receives nor sends: its settings can't be read. The button brings the question about them back. */
@Composable
fun SettingsShut() {
    val c = LocalContext.current.container
    val shut by c.settings.safe.unreadable.collectAsStateWithLifecycle()
    if (!shut) return
    Column(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        WarningCard(stringResource(R.string.settings_shut), Icons.Outlined.Lock)
        // A change that is refused asks again.
        PillButton(stringResource(R.string.unreadable_try), { c.appScope.launch { if (!c.settings.safe.tryAgain()) c.settings.update { it } } }, Modifier.fillMaxWidth())
    }
}

/** An earlier history that can't be opened: it is kept, and what arrives now goes on. */
@Composable
fun HistoryUnreadable() {
    val c = LocalContext.current.container
    val shut by c.history.unreadable.collectAsStateWithLifecycle()
    val aside by c.history.aside.collectAsStateWithLifecycle()
    if (!shut && !aside) return
    WarningCard(
        stringResource(if (shut) R.string.history_unreadable else R.string.history_aside), Icons.Outlined.Lock,
        Modifier.padding(horizontal = Gutter, vertical = 8.dp).then(if (shut) Modifier.clickable { c.history.retry() } else Modifier),
    )
}
