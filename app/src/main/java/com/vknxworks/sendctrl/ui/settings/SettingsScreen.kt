package com.vknxworks.sendctrl.ui.settings

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Numbers
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.NightsStay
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.sendctrl.BuildConfig
import com.vknxworks.sendctrl.R
import com.vknxworks.sendctrl.container
import com.vknxworks.sendctrl.data.lock.LockVault
import com.vknxworks.sendctrl.data.settings.AppSettings
import com.vknxworks.sendctrl.data.settings.DEVICE_TYPES
import com.vknxworks.sendctrl.data.settings.DISCOVERY_TIMEOUTS
import com.vknxworks.sendctrl.data.settings.LockTimeout
import com.vknxworks.sendctrl.net.QuickSave
import com.vknxworks.sendctrl.ui.common.copy
import com.vknxworks.sendctrl.ui.common.toast
import com.vknxworks.sendctrl.ui.components.CtrlAlertDialog
import com.vknxworks.sendctrl.ui.components.CtrlSquareButton
import com.vknxworks.sendctrl.ui.components.CtrlTextField
import com.vknxworks.sendctrl.ui.components.Group
import com.vknxworks.sendctrl.ui.components.GroupChoice
import com.vknxworks.sendctrl.ui.components.GroupRow
import com.vknxworks.sendctrl.ui.components.GroupSwitch
import com.vknxworks.sendctrl.ui.components.NameDialog
import com.vknxworks.sendctrl.ui.components.ScreenTopBar
import com.vknxworks.sendctrl.ui.lock.AppLock
import com.vknxworks.sendctrl.ui.lock.PinRequest
import com.vknxworks.sendctrl.ui.lock.findActivity
import com.vknxworks.sendctrl.ui.theme.CtrlColors
import com.vknxworks.sendctrl.ui.theme.PulseAccent
import com.vknxworks.sendctrl.ui.transfer.PinDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Downloads/SendCtrl", or the name of the folder you picked. */
fun destinationLabel(context: Context, dest: String?): String {
    if (dest.isNullOrEmpty()) return context.getString(R.string.downloads_sendctrl)
    val tree = Uri.parse(dest)
    return runCatching {
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: DocumentsContract.getTreeDocumentId(tree).substringAfter(':')
}

/** "Send with SendCtrl" in other apps' share menus (an activity alias that can be turned off). */
object ShareMenu {
    fun apply(context: Context, on: Boolean) {
        runCatching {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, "com.vknxworks.sendctrl.ShareTarget"),
                if (on) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
    }
}

/**
 * Settings, opened from the You page (tap the profile picture): receiving, sending, this device on the network,
 * the background, backup, look, privacy and security, and about. SendCtrl follows the phone's dark theme
 * setting (Ctrl / Signal), so there are no theme settings.
 */
@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val c = context.container
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    fun set(transform: (AppSettings) -> AppSettings) {
        c.appScope.launch { c.settings.update(transform) }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.settings))
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(top = 4.dp, bottom = 24.dp),
        ) {
            ReceiveGroup(settings, ::set)
            Group(stringResource(R.string.send)) {
                GroupSwitch(stringResource(R.string.create_checksums), stringResource(R.string.create_checksums_sub), checked = settings.createChecksums, icon = Icons.Outlined.VerifiedUser) { on -> set { it.copy(createChecksums = on) } }
            }
            NetworkGroup(settings, ::set)
            BackgroundGroup(settings, ::set)
            BackupGroup()
            PrivacyAndSecurityGroup(settings)
            AboutGroup()
        }
    }
}

@Composable
private fun ReceiveGroup(settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val context = LocalContext.current
    val c = context.container
    var askPin by remember { mutableStateOf(false) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            val old = settings.destination
            // The folder from before keeps its access until the new one is saved.
            c.appScope.launch { if (c.settings.update { it.copy(destination = uri.toString()) }) release(context, old, uri.toString()) }
        }
    }
    Group(stringResource(R.string.receive)) {
        GroupSwitch(stringResource(R.string.receive_files), stringResource(R.string.receive_files_sub), checked = settings.receive, icon = Icons.Outlined.WifiTethering) { on -> set { it.copy(receive = on) } }
        GroupSwitch(stringResource(R.string.visible_receive_only), stringResource(R.string.visible_receive_only_sub), checked = settings.visibleOnReceiveOnly, icon = Icons.Outlined.VisibilityOff) { on -> set { it.copy(visibleOnReceiveOnly = on) } }
        GroupChoice(
            stringResource(R.string.quick_save),
            listOf(QuickSave.OFF to stringResource(R.string.off), QuickSave.FAVORITES to stringResource(R.string.from_favourites), QuickSave.ON to stringResource(R.string.on)),
            settings.quickSave,
            icon = Icons.Outlined.Download,
        ) { q -> set { it.copy(quickSave = q) } }
        GroupSwitch(stringResource(R.string.require_pin), stringResource(R.string.require_pin_sub), checked = settings.requirePin, icon = Icons.Outlined.Password) { on ->
            if (on) askPin = true
            else c.appScope.launch {
                withContext(Dispatchers.IO) { c.secrets.setReceivePin(null) }
                c.settings.update { it.copy(requirePin = false) }
                c.hub.pinChanged()
            }
        }
        GroupRow(
            stringResource(R.string.save_to),
            destinationLabel(context, settings.destination),
            icon = Icons.Outlined.Folder,
            onClick = { AppLock.expectReturn(); runCatching { pickFolder.launch(null) } },
            trailing = if (settings.destination.isEmpty()) null else ({
                CtrlSquareButton(Icons.Outlined.Restore, stringResource(R.string.back_to_downloads), onClick = {
                    val old = settings.destination
                    c.appScope.launch { if (c.settings.update { it.copy(destination = "") }) release(context, old, "") }
                }, size = 40.dp)
            }),
        )
        GroupSwitch(stringResource(R.string.save_to_history), stringResource(R.string.save_to_history_sub), checked = settings.saveHistory, icon = Icons.Outlined.History) { on -> set { it.copy(saveHistory = on) } }
        GroupSwitch(stringResource(R.string.verify_checksums), stringResource(R.string.verify_checksums_sub), checked = settings.verifyChecksums, icon = Icons.Outlined.GppGood) { on -> set { it.copy(verifyChecksums = on) } }
        GroupSwitch(stringResource(R.string.auto_finish), stringResource(R.string.auto_finish_sub), checked = settings.autoFinish, icon = Icons.Outlined.TaskAlt) { on -> set { it.copy(autoFinish = on) } }
    }
    if (askPin) {
        PinDialog(stringResource(R.string.receive_pin), stringResource(R.string.receive_pin_body), stringResource(R.string.save), onDismiss = { askPin = false }) { pin ->
            askPin = false
            c.appScope.launch {
                val ok = withContext(Dispatchers.IO) { c.secrets.setReceivePin(pin) }
                if (ok) {
                    c.settings.update { it.copy(requirePin = true) }
                    c.hub.pinChanged()
                } else withContext(Dispatchers.Main) { toast(context, R.string.pin_save_failed) }
            }
        }
    }
}

/** Gives up the folder permission SendCtrl no longer needs. */
private fun release(context: Context, old: String, now: String) {
    if (old.isEmpty() || old == now) return
    runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
}

/** A short value typed in a dialog: the port, the multicast address. */
@Composable
private fun ValueDialog(title: String, initial: String, number: Boolean, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    CtrlAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { CtrlTextField(text, { text = it.trim().take(32) }, Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Uri)) },
        confirmButton = { TextButton(onClick = { onDone(text) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = CtrlColors.Text) } },
    )
}

fun isMulticast(s: String): Boolean {
    val p = s.split('.').mapNotNull { it.toIntOrNull() }
    return p.size == 4 && s.split('.').size == 4 && p.all { it in 0..255 } && p[0] in 224..239
}

@Composable
private fun NetworkGroup(settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val context = LocalContext.current
    var editing by remember { mutableStateOf<String?>(null) }
    Group(stringResource(R.string.network), footer = stringResource(R.string.network_footer)) {
        GroupRow(stringResource(R.string.device_name), settings.alias, icon = Icons.Outlined.Badge, onClick = { editing = "alias" })
        GroupRow(stringResource(R.string.device_model), settings.deviceModel, icon = Icons.Outlined.PhoneAndroid, onClick = { editing = "model" })
        val types = mapOf("mobile" to R.string.type_mobile, "desktop" to R.string.type_desktop, "web" to R.string.type_web, "headless" to R.string.type_headless, "server" to R.string.type_server)
        GroupChoice(stringResource(R.string.device_type), DEVICE_TYPES.map { it to stringResource(types.getValue(it)) }, settings.deviceType, icon = Icons.Outlined.Category) { t -> set { it.copy(deviceType = t) } }
        GroupRow(stringResource(R.string.port), settings.port.toString(), icon = Icons.Outlined.Numbers, onClick = { editing = "port" })
        GroupSwitch(stringResource(R.string.encryption), stringResource(R.string.encryption_sub), checked = settings.https, icon = Icons.Outlined.Lock) { on ->
            set { it.copy(https = on) }
            if (!on) Toast.makeText(context, R.string.encryption_off_toast, Toast.LENGTH_LONG).show()
        }
        GroupRow(stringResource(R.string.multicast_address), settings.multicastGroup, icon = Icons.Outlined.Hub, onClick = { editing = "group" })
        GroupChoice(
            stringResource(R.string.discovery_timeout),
            DISCOVERY_TIMEOUTS.map { it to if (it < 1000) "$it ms" else "${it / 1000} s" },
            settings.discoveryTimeoutMs,
            icon = Icons.Outlined.HourglassTop,
        ) { t -> set { it.copy(discoveryTimeoutMs = t) } }
    }
    when (editing) {
        "alias" -> NameDialog(stringResource(R.string.device_name), settings.alias, onDismiss = { editing = null }) { v ->
            editing = null
            set { it.copy(alias = v) }
        }
        "model" -> NameDialog(stringResource(R.string.device_model), settings.deviceModel, onDismiss = { editing = null }) { v ->
            editing = null
            set { it.copy(deviceModel = v) }
        }
        "port" -> ValueDialog(stringResource(R.string.port), settings.port.toString(), number = true, onDismiss = { editing = null }) { v ->
            editing = null
            val n = v.toIntOrNull()
            if (n == null || n !in 1024..65535) toast(context, R.string.port_range) else set { it.copy(port = n) }
        }
        "group" -> ValueDialog(stringResource(R.string.multicast_address), settings.multicastGroup, number = false, onDismiss = { editing = null }) { v ->
            editing = null
            if (!isMulticast(v)) toast(context, R.string.multicast_hint) else set { it.copy(multicastGroup = v) }
        }
    }
}

@Composable
private fun BackgroundGroup(settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val context = LocalContext.current
    val c = context.container
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }
    Group(stringResource(R.string.background)) {
        GroupSwitch(stringResource(R.string.run_in_background), stringResource(R.string.run_in_background_sub), checked = settings.background, icon = Icons.Outlined.NightsStay) { on ->
            if (on && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                runCatching { notify.launch(Manifest.permission.POST_NOTIFICATIONS) }
            }
            set { it.copy(background = on) }
        }
        GroupSwitch(stringResource(R.string.share_menu), stringResource(R.string.share_menu_sub), checked = settings.shareMenu, icon = Icons.Outlined.Share) { on ->
            set { it.copy(shareMenu = on) }
            ShareMenu.apply(context, on)
        }
        GroupRow(stringResource(R.string.stop_sendctrl), stringResource(R.string.stop_sendctrl_sub), icon = Icons.Outlined.PowerSettingsNew, onClick = {
            set { it.copy(background = false) }
            c.hub.stopAll()
            context.findActivity()?.finishAndRemoveTask()
        })
    }
}

@Composable
private fun AboutGroup() {
    val context = LocalContext.current
    val c = context.container
    val fp by c.hub.fingerprint.collectAsStateWithLifecycle()
    Group(stringResource(R.string.about), footer = stringResource(R.string.about_localsend)) {
        GroupRow(stringResource(R.string.version), BuildConfig.VERSION_NAME, icon = Icons.Outlined.Info)
        GroupRow(stringResource(R.string.device_id), fp, icon = Icons.Outlined.Fingerprint, trailing = {
            CtrlSquareButton(Icons.Outlined.ContentCopy, stringResource(R.string.copy), onClick = { copy(context, fp) }, size = 40.dp)
        })
        if (fp.isNotEmpty() && !c.hub.identitySaved) {
            GroupRow(stringResource(R.string.identity_unsaved), stringResource(R.string.identity_unsaved_sub), icon = Icons.Outlined.WarningAmber, iconTint = CtrlColors.Error)
        }
    }
}

/** Privacy and security: the shared Ctrl series app lock, then hiding SendCtrl in screenshots. */
@Composable
private fun PrivacyAndSecurityGroup(settings: AppSettings) {
    val context = LocalContext.current
    val c = context.container
    val bioAvailable = remember { AppLock.biometricAvailable(context) }
    val lockOn = c.vault.enabled
    Group(androidx.compose.ui.res.stringResource(R.string.pulse_appearance)) {
        GroupSwitch(
            androidx.compose.ui.res.stringResource(R.string.pulse_wallpaper),
            androidx.compose.ui.res.stringResource(R.string.pulse_wallpaper_subtitle),
            checked = PulseAccent.enabled,
            onChange = { PulseAccent.set(it) },
        )
        GroupSwitch(
            androidx.compose.ui.res.stringResource(R.string.island_reduce_transparency),
            androidx.compose.ui.res.stringResource(R.string.island_reduce_transparency_subtitle),
            checked = PulseAccent.reduceTransparency,
            onChange = { PulseAccent.changeReduceTransparency(it) },
        )
    }
    Group(stringResource(R.string.group_privacy), footer = stringResource(R.string.privacy_footer)) {
        GroupSwitch(
            stringResource(R.string.app_lock),
            stringResource(R.string.app_lock_subtitle),
            checked = lockOn,
            icon = Icons.Outlined.Lock,
        ) { on -> AppLock.request = if (on) PinRequest.ENABLE else PinRequest.DISABLE }
        if (lockOn) {
            GroupRow(
                stringResource(R.string.lock_change_pin),
                stringResource(R.string.lock_change_pin_subtitle, LockVault.PIN_MIN),
                icon = Icons.Outlined.Password,
                showChevron = true,
                onClick = { AppLock.request = PinRequest.CHANGE },
            )
            GroupSwitch(
                stringResource(R.string.lock_fingerprint),
                stringResource(if (bioAvailable || c.vault.biometricEnabled) R.string.lock_fingerprint_subtitle else R.string.lock_fingerprint_unavailable),
                checked = c.vault.biometricEnabled,
                icon = Icons.Outlined.Fingerprint,
            ) { on ->
                if (!on) {
                    c.vault.disableBiometric()
                } else if (bioAvailable) {
                    val activity = context.findActivity()
                    val cipher = c.vault.biometricEnrolCipher()
                    if (activity == null || cipher == null) {
                        Toast.makeText(context, context.getString(R.string.lock_fingerprint_setup_failed), Toast.LENGTH_SHORT).show()
                    } else {
                        AppLock.biometricPrompt(
                            activity,
                            context.getString(R.string.lock_fingerprint_enable_title),
                            context.getString(R.string.lock_fingerprint_enable_subtitle),
                            cipher,
                        ) { unlocked ->
                            if (!c.vault.finishBiometricEnrol(unlocked)) {
                                Toast.makeText(context, context.getString(R.string.lock_fingerprint_setup_failed), Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }
            GroupChoice(
                stringResource(R.string.lock_again),
                LockTimeout.entries.map { it to stringResource(it.label) },
                settings.lockTimeout,
                icon = Icons.Outlined.Timer,
            ) { t -> c.appScope.launch { c.settings.update { it.copy(lockTimeout = t) } } }
        }
        GroupSwitch(
            stringResource(R.string.hide_screenshots),
            stringResource(R.string.hide_screenshots_subtitle),
            checked = settings.hideScreenshots,
            icon = Icons.Outlined.VisibilityOff,
        ) { on -> c.appScope.launch { c.settings.update { it.copy(hideScreenshots = on) } } }
        GroupSwitch(
            stringResource(R.string.hide_recents),
            stringResource(R.string.hide_recents_subtitle),
            checked = settings.hideRecents,
            icon = Icons.Outlined.Layers,
        ) { on -> c.appScope.launch { c.settings.update { it.copy(hideRecents = on) } } }
    }
}
