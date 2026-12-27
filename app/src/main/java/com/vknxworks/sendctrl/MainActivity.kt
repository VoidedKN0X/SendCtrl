package com.vknxworks.sendctrl

import com.vknxworks.sendctrl.data.KeptPicks
import com.vknxworks.sendctrl.ui.components.SettingsNotice
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vknxworks.sendctrl.ui.lock.AppLockGate
import com.vknxworks.sendctrl.ui.lock.GuardWindow
import com.vknxworks.sendctrl.ui.lock.AppLock
import com.vknxworks.sendctrl.ui.lock.lockCovering
import com.vknxworks.sendctrl.ui.nav.AppRoot
import com.vknxworks.sendctrl.ui.theme.SendCtrlTheme
import android.net.Uri
import com.vknxworks.sendctrl.data.Picks
import com.vknxworks.sendctrl.net.Item
import com.vknxworks.sendctrl.service.Notifier
import com.vknxworks.sendctrl.ui.nav.MessageRoute
import com.vknxworks.sendctrl.ui.nav.OpenRequests
import com.vknxworks.sendctrl.ui.nav.RequestRoute
import com.vknxworks.sendctrl.ui.nav.SendRoute
import com.vknxworks.sendctrl.ui.nav.TransferRoute
import com.vknxworks.sendctrl.ui.send.addToSelection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val KEY_HANDLED_INTENTS = "handled_intents"
private const val KEY_PICKS = "picks"

class MainActivity : ComponentActivity() {

    override fun onResume() {
        super.onResume()
        // The lock's time-away check (side trips such as a file picker end here).
        val c = container
        AppLock.onMainScreenShown(c.vault.enabled, c.settings.settings.value.lockTimeout.millis)
    }

    // Intents already taken, kept across process death: a task whose process Android ended in the background comes
    // back with the intent that reopened it (a notification, a shortcut, a shared or opened file) as its own, and
    // that one must be taken; one taken before the process ended must not be taken twice.
    private var handledIntents: List<String> = emptyList()

    private fun intentKey(i: Intent): String =
        listOf(i.action, i.dataString, i.type, i.extras?.keySet()?.sorted()?.joinToString(",") { k -> "$k=${i.extras?.get(k)}" })
            .joinToString("|")

    private fun isNewIntent(i: Intent?): Boolean = i?.action != null && i.action != Intent.ACTION_MAIN && intentKey(i) !in handledIntents

    private fun markHandled(i: Intent?) {
        if (i != null) handledIntents = (handledIntents - intentKey(i) + intentKey(i)).takeLast(10)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBundle(KEY_PICKS, container.hub.picksBefore ?: KeptPicks.save(container.hub.toKeep(), getString(R.string.text)))
        outState.putStringArrayList(KEY_HANDLED_INTENTS, ArrayList(handledIntents))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        markHandled(intent)
        take(intent)
    }

    /**
     * What SendCtrl was opened for: a notification (a request, a message, a transfer), or files and text another app
     * shares ("Send with SendCtrl"), which go into the selection on the Send tab.
     */
    private fun take(intent: Intent?) {
        intent ?: return
        val c = container
        intent.getStringExtra(Notifier.EXTRA_REQUEST)?.let { s ->
            if (c.hub.requests.value.containsKey(s)) OpenRequests.pending.value = RequestRoute(s)
        }
        intent.getStringExtra(Notifier.EXTRA_MESSAGE)?.let { OpenRequests.pending.value = MessageRoute(it) }
        intent.getStringExtra(Notifier.EXTRA_TRANSFER)?.let { OpenRequests.pending.value = TransferRoute(it) }
        listOf(Notifier.EXTRA_REQUEST, Notifier.EXTRA_MESSAGE, Notifier.EXTRA_TRANSFER).forEach { intent.removeExtra(it) }
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return
        val uris: List<Uri> = if (intent.action == Intent.ACTION_SEND) {
            listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        } else {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        }
        val text = if (uris.isEmpty()) intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() else null
        // Once only, also after the activity is recreated.
        intent.action = null
        val app = applicationContext
        c.appScope.launch {
            val items = withContext(Dispatchers.IO) {
                if (text != null) listOf(Item.text(text)) else Picks.items(app, uris)
            }
            withContext(Dispatchers.Main) {
                addToSelection(app, items)
                OpenRequests.pending.value = SendRoute
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handledIntents = savedInstanceState?.getStringArrayList(KEY_HANDLED_INTENTS).orEmpty()
        if (savedInstanceState == null || isNewIntent(intent)) {
            markHandled(intent)
            take(intent)
        }
        enableEdgeToEdge()
        val c = container
        // What was picked before Android ended the app comes first; what was just picked is added behind it.
        if (c.hub.picksAsked.compareAndSet(false, true)) savedInstanceState?.getBundle(KEY_PICKS)?.let { b ->
            c.hub.picksBefore = b
            val app = applicationContext
            c.appScope.launch {
                val (items, lost, all) = withContext(Dispatchers.IO) { KeptPicks.read(app, b) }
                withContext(Dispatchers.Main) {
                    // Gone when "Forgot PIN?" came in between.
                    if (c.hub.picksBefore === b) {
                        c.hub.selection.value = items + c.hub.selection.value
                        if (all > 0) c.hub.lostPicks.value = lost to all
                        c.hub.picksBefore = null
                    }
                }
            }
        }
        // Hidden from screenshots until the saved settings say otherwise, and no frame drawn before they're in.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val firstFrame = FirstFrameGate(this)
        setContent {
            // Follows the phone's dark theme setting. Status and navigation bars take the background colour,
            // with light icons in dark and dark icons in light.
            val dark = isSystemInDarkTheme()
            DisposableEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT) else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
                onDispose { }
            }
            // Read before the settings: once this is true, the settings read below are the saved ones.
            val loaded by c.settings.loaded.collectAsStateWithLifecycle()
            val settings by c.settings.settings.collectAsStateWithLifecycle()
            SideEffect { if (loaded) firstFrame.ready = true }
            // "Hide in screenshots": FLAG_SECURE (also blanks the Recents preview). Always on, whatever the
            // switch says, while the lock screen or a PIN screen shows.
            val secure = !loaded || settings.hideScreenshots || lockCovering(c.vault) || com.vknxworks.sendctrl.ui.lock.SecretScreens.showing > 0
            // "Hide in recent apps": a blank Recents card; screenshots still work. Always with the app lock on,
            // so Recents never shows what's behind the lock.
            val blankRecents = settings.hideRecents || c.vault.enabled
            // No overlays over the lock and PIN screens, and their content hidden from accessibility misuse.
            GuardWindow(lockCovering(c.vault), sensitive = true)
            LaunchedEffect(secure, blankRecents) {
                if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                setRecentsScreenshotEnabled(!blankRecents)
            }
            SendCtrlTheme(dark) {
                // Nothing of the app is shown while the app lock is locked.
                AppLockGate {
                    AppRoot()
                    if (AppLock.request == null) SettingsNotice(c.settings.safe)
                }
            }
        }
    }
}

/** The Ctrl / Signal backgrounds behind the status and navigation bars: dark #08080A, light #F5F5F1. */
private val DARK_BAR = android.graphics.Color.rgb(8, 8, 10)
private val LIGHT_BAR = android.graphics.Color.rgb(245, 245, 241)

/**
 * Holds back the window's first frame until the saved settings have been applied to what is drawn, so the
 * app doesn't flash its default settings first. The system's start screen stays up for those few
 * milliseconds; after [MAX_WAIT_MS] the frame is drawn regardless.
 */
internal class FirstFrameGate(activity: ComponentActivity) {
    /** Set once a composition has run with the saved settings. */
    @Volatile
    var ready = false

    init {
        val content: View = activity.findViewById(android.R.id.content)
        val started = SystemClock.uptimeMillis()
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!ready && SystemClock.uptimeMillis() - started < MAX_WAIT_MS) return false
                content.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        })
    }

    private companion object {
        const val MAX_WAIT_MS = 500L
    }
}
