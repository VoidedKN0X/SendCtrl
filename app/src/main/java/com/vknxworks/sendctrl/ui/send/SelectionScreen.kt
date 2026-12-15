package com.vknxworks.sendctrl.ui.send

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TextSnippet
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.sendctrl.R
import com.vknxworks.sendctrl.container
import com.vknxworks.sendctrl.ui.common.bytes
import com.vknxworks.sendctrl.ui.common.mimeIcon
import com.vknxworks.sendctrl.ui.components.CtrlSquareButton
import com.vknxworks.sendctrl.ui.components.Group
import com.vknxworks.sendctrl.ui.components.GroupRow
import com.vknxworks.sendctrl.ui.components.MessageView
import com.vknxworks.sendctrl.ui.components.ScreenTopBar

/** The whole selection, to take things out or add more files. */
@Composable
fun SelectionScreen() {
    val context = LocalContext.current
    val hub = context.container.hub
    val items by hub.selection.collectAsStateWithLifecycle()
    val pickers = rememberPickers()
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.selection)) {
            CtrlSquareButton(Icons.AutoMirrored.Outlined.NoteAdd, stringResource(R.string.add_files), onClick = pickers.files)
        }
        if (items.isEmpty()) {
            MessageView(Icons.AutoMirrored.Outlined.ViewList, stringResource(R.string.nothing_picked))
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Group {
                        items.forEachIndexed { i, it ->
                            GroupRow(
                                itemTitle(it, 200),
                                bytes(context, it.size),
                                icon = if (it.isText) Icons.AutoMirrored.Outlined.TextSnippet else mimeIcon(it.mime),
                                trailing = {
                                    CtrlSquareButton(Icons.Outlined.Close, stringResource(R.string.remove), onClick = {
                                        hub.selection.value = hub.selection.value.filterIndexed { k, _ -> k != i }
                                    }, size = 40.dp)
                                },
                            )
                        }
                    }
                }
                item { Spacer(Modifier.navigationBarsPadding().height(24.dp)) }
            }
        }
    }
}
