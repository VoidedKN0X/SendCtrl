package com.vknxworks.sendctrl.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.vknxworks.sendctrl.container
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Accept and Decline on SendCtrl's own notifications (not exported: no other app can send these). */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val session = intent.getStringExtra(EXTRA_SESSION) ?: return
        val hub = context.container.hub
        when (intent.action) {
            ACCEPT -> hub.acceptAll(session)
            DECLINE -> hub.decide(session, emptySet())
            WEB_ACCEPT -> hub.decideWeb(session, true)
            WEB_DECLINE -> hub.decideWeb(session, false)
            CANCEL -> hub.cancel(session)
        }
    }

    companion object {
        const val EXTRA_SESSION = "session"
        const val ACCEPT = "com.vknxworks.sendctrl.ACCEPT"
        const val DECLINE = "com.vknxworks.sendctrl.DECLINE"
        const val WEB_ACCEPT = "com.vknxworks.sendctrl.WEB_ACCEPT"
        const val WEB_DECLINE = "com.vknxworks.sendctrl.WEB_DECLINE"
        const val CANCEL = "com.vknxworks.sendctrl.CANCEL"
    }
}

/** "Run in the background" also starts receiving when the phone starts (as Linux starts it at login). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val c = context.container
        val done = goAsync()
        c.appScope.launch {
            try {
                c.settings.loaded.first { it }
                if (c.settings.settings.value.background) ReceiveService.start(context.applicationContext)
            } finally {
                done.finish()
            }
        }
    }
}
