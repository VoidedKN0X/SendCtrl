package com.vknxworks.sendctrl.service

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.vknxworks.sendctrl.container
import com.vknxworks.sendctrl.net.Transfer

/**
 * Keeps SendCtrl receiving with its screen closed: only with "Run in the background" on, or while a transfer still
 * runs. A foreground service of the "connected device" type (other devices on your network talk to this phone),
 * with a quiet notification that says so and shows a running transfer's progress. No wake lock: when the phone
 * sleeps deeply, Android may hold the network back, as with LocalSend.
 */
class ReceiveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Notifier.channels(this)
        val n = Notifier.service(this, null)
        val ok = runCatching { startForeground(Notifier.SERVICE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) }.isSuccess
        if (!ok) {
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        container.hub.start()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    companion object {
        @Volatile private var running = false

        fun start(context: Context) {
            if (running) return
            // Android only lets an app start this while it's on screen (or from its boot receiver).
            runCatching { context.startForegroundService(Intent(context, ReceiveService::class.java)) }
        }

        fun stop(context: Context) {
            if (!running) return
            running = false
            runCatching { context.stopService(Intent(context, ReceiveService::class.java)) }
        }

        /** The notification follows the transfer that's running. */
        fun progress(context: Context, active: Transfer?) {
            if (!running) return
            runCatching { context.getSystemService(NotificationManager::class.java)?.notify(Notifier.SERVICE_ID, Notifier.service(context, active)) }
        }
    }
}
