package com.vknxworks.sendctrl.ui.send

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.sendctrl.R
import com.vknxworks.sendctrl.container
import com.vknxworks.sendctrl.data.settings.Favorite
import com.vknxworks.sendctrl.net.DeviceType
import com.vknxworks.sendctrl.ui.common.deviceIcon
import com.vknxworks.sendctrl.ui.common.toast
import com.vknxworks.sendctrl.ui.components.CtrlSquareButton
import com.vknxworks.sendctrl.ui.components.Group
import com.vknxworks.sendctrl.ui.components.GroupRow
import com.vknxworks.sendctrl.ui.components.NameDialog
import com.vknxworks.sendctrl.ui.components.ScreenTopBar
import com.vknxworks.sendctrl.ui.nav.LocalNavigator
import com.vknxworks.sendctrl.ui.theme.CtrlColors
import com.vknxworks.sendctrl.ui.theme.Gutter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Favourite devices: send to them by their last address (also when they don't show up nearby), rename, remove.
 * With Quick save set to Favourites their requests are accepted by themselves.
 */
@Composable
fun FavoritesScreen() {
    val context = LocalContext.current
    val c = context.container
    val nav = LocalNavigator.current
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val devices by c.hub.devices.collectAsStateWithLifecycle()
    var renaming by remember { mutableStateOf<Favorite?>(null) }

    fun sendTo(f: Favorite) {
        if (c.hub.selection.value.isEmpty()) {
            toast(context, R.string.pick_first)
            return
        }
        // Nearby right now: send there. Otherwise ask its last address.
        devices.firstOrNull { it.fingerprint == f.fingerprint }?.let {
            sendTo(context, nav, listOf(it))
            return
        }
        toast(context, context.getString(R.string.looking_for, f.alias))
        c.appScope.launch {
            val d = withContext(Dispatchers.IO) { c.hub.probe(f.ip, f.port) }
            withContext(Dispatchers.Main) {
                when {
                    d == null -> toast(context, context.getString(R.string.not_reachable, f.alias))
                    d.fingerprint != f.fingerprint -> toast(context, context.getString(R.string.another_device_answers, f.alias))
                    else -> sendTo(context, nav, listOf(d))
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.favourites))
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Group {
                    if (settings.favorites.isEmpty()) GroupRow(stringResource(R.string.no_favourites), icon = Icons.Outlined.FavoriteBorder)
                    settings.favorites.forEach { f ->
                        val nearby = devices.any { it.fingerprint == f.fingerprint }
                        GroupRow(
                            f.alias,
                            "${f.ip}:${f.port}" + if (nearby) " · ${stringResource(R.string.nearby)}" else "",
                            icon = deviceIcon(DeviceType.parse(f.kind)),
                            onClick = { sendTo(f) },
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CtrlSquareButton(Icons.Outlined.Edit, stringResource(R.string.rename), onClick = { renaming = f }, size = 40.dp)
                                    CtrlSquareButton(Icons.Outlined.Delete, stringResource(R.string.remove), onClick = {
                                        c.appScope.launch { c.settings.update { s -> s.copy(favorites = s.favorites.filterNot { it.fingerprint == f.fingerprint }) } }
                                    }, size = 40.dp, tint = CtrlColors.Error)
                                }
                            },
                        )
                    }
                }
                Text(stringResource(R.string.favourites_note), style = MaterialTheme.typography.bodySmall, color = CtrlColors.Muted, modifier = Modifier.padding(start = Gutter + 16.dp, end = Gutter + 4.dp))
            }
            item { Spacer(Modifier.navigationBarsPadding().height(24.dp)) }
        }
    }
    renaming?.let { f ->
        NameDialog(stringResource(R.string.rename), f.alias, onDismiss = { renaming = null }) { name ->
            renaming = null
            c.appScope.launch { c.settings.update { s -> s.copy(favorites = s.favorites.map { if (it.fingerprint == f.fingerprint) it.copy(alias = name) else it }) } }
        }
    }
}
