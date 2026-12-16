package com.vknxworks.sendctrl.ui.transfer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.sendctrl.R
import com.vknxworks.sendctrl.container
import com.vknxworks.sendctrl.ui.components.CtrlAlertDialog
import com.vknxworks.sendctrl.ui.components.CtrlTextField
import com.vknxworks.sendctrl.ui.theme.CtrlColors

/** A PIN typed into a dialog (the receiver's PIN when sending, your own receive PIN in Settings). */
@Composable
fun PinDialog(title: String, body: String, confirm: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    com.vknxworks.sendctrl.ui.lock.SecretScreen()
    var pin by remember { mutableStateOf("") }
    CtrlAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(body, style = MaterialTheme.typography.bodyMedium)
                CtrlTextField(pin, { pin = it.trim().take(64) }, Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
        },
        confirmButton = { TextButton(onClick = { onDone(pin) }, enabled = pin.isNotEmpty()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = CtrlColors.Text) } },
        guard = true,
    )
}

/** What the engine asks while any screen shows: a receiver's PIN, a browser that wants the shared files. */
@Composable
fun RootDialogs() {
    val c = LocalContext.current.container
    val pin by c.hub.pinPrompt.collectAsStateWithLifecycle()
    val web by c.hub.webRequests.collectAsStateWithLifecycle()
    pin?.let { p ->
        val body = if (p.wrong) stringResource(R.string.pin_wrong_body, p.peer) else stringResource(R.string.pin_body, p.peer)
        androidx.compose.runtime.key(p) {
            PinDialog(stringResource(R.string.pin), body, stringResource(R.string.send), onDismiss = { c.hub.answerPin(null) }) { c.hub.answerPin(it) }
        }
    }
    web.firstOrNull()?.let { r ->
        CtrlAlertDialog(
            onDismissRequest = { c.hub.decideWeb(r.session, false) },
            title = { Text(stringResource(R.string.web_request_title), style = MaterialTheme.typography.titleLarge) },
            text = { Text(if (r.agent.isEmpty()) r.ip else "${r.ip} · ${browserName(r.agent)}", style = MaterialTheme.typography.bodyMedium) },
            confirmButton = { TextButton(onClick = { c.hub.decideWeb(r.session, true) }) { Text(stringResource(R.string.accept)) } },
            dismissButton = { TextButton(onClick = { c.hub.decideWeb(r.session, false) }) { Text(stringResource(R.string.decline), color = CtrlColors.Text) } },
        )
    }
}

fun browserName(agent: String): String =
    listOf("Firefox" to "Firefox", "Edg" to "Edge", "Chrome" to "Chrome", "Safari" to "Safari").firstOrNull { agent.contains(it.first) }?.second ?: agent.take(40)
