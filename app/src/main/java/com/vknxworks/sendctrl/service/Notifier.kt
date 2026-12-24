package com.vknxworks.sendctrl.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.vknxworks.sendctrl.container
import com.vknxworks.sendctrl.MainActivity
import com.vknxworks.sendctrl.R
import com.vknxworks.sendctrl.net.FileState
import com.vknxworks.sendctrl.net.Request
import com.vknxworks.sendctrl.net.Transfer
import com.vknxworks.sendctrl.net.TransferState
import com.vknxworks.sendctrl.net.WebRequest

/**
 * SendCtrl's notifications: incoming requests with Accept and Decline, messages, received and sent files, a browser
 * asking for shared files, and the quiet one of the background service. Only while SendCtrl isn't on screen.
 * Notifications never show file names or message text on the lock screen (private visibility, a public version).
 */
object Notifier {
    const val CH_REQUESTS = "requests"
    const val CH_RECEIVED = "received"
    const val CH_SERVICE = "service"

    const val SERVICE_ID = 1
    const val EXTRA_REQUEST = "com.vknxworks.sendctrl.REQUEST"
    const val EXTRA_MESSAGE = "com.vknxworks.sendctrl.MESSAGE"
    const val EXTRA_TRANSFER = "com.vknxworks.sendctrl.TRANSFER"

    fun requestId(session: String) = ("request-$session").hashCode()
    fun webId(session: String) = ("web-$session").hashCode()

    fun channels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CH_REQUESTS, context.getString(R.string.channel_requests), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = context.getString(R.string.channel_requests_sub)
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                },
                NotificationChannel(CH_RECEIVED, context.getString(R.string.channel_received), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = context.getString(R.string.channel_received_sub)
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                },
                NotificationChannel(CH_SERVICE, context.getString(R.string.channel_service), NotificationManager.IMPORTANCE_LOW).apply {
                    description = context.getString(R.string.channel_service_sub)
                    setShowBadge(false)
                },
            ),
        )
    }

    private fun open(context: Context, code: Int, extra: Pair<String, String>? = null): PendingIntent {
        val i = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (extra != null) i.putExtra(extra.first, extra.second)
        return PendingIntent.getActivity(context, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun openApp(context: Context) = open(context, 0)

    private fun action(context: Context, act: String, session: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, code,
            Intent(context, ActionReceiver::class.java).setAction(act).putExtra(ActionReceiver.EXTRA_SESSION, session),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun builder(context: Context, channel: String) = Notification.Builder(context, channel)
        .setSmallIcon(R.drawable.ic_notification)
        .setColor(0xFF65A30D.toInt())
        .setVisibility(Notification.VISIBILITY_PRIVATE)

    private fun publicVersion(context: Context, channel: String, title: String) =
        builder(context, channel).setContentTitle(title).build()

    private fun post(context: Context, id: Int, n: Notification) {
        runCatching { context.getSystemService(NotificationManager::class.java)?.notify(id, n) }
    }

    fun cancel(context: Context, id: Int) {
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(id) }
    }

    /** "Beta wants to send you 3 files", with Accept (everything, into the usual folder) and Decline. */
    fun request(context: Context, r: Request) {
        val title = if (r.files.size == 1) context.getString(R.string.notif_wants_file, r.sender.alias)
        else context.getString(R.string.notif_wants_files, r.sender.alias, r.files.size)
        val id = requestId(r.session)
        val n = builder(context, CH_REQUESTS)
            .setContentTitle(title)
            .setContentText(r.files.take(3).joinToString(", ") { it.fileName.substringAfterLast('/') })
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(open(context, id, EXTRA_REQUEST to r.session))
            .setAutoCancel(true)
            .setPublicVersion(publicVersion(context, CH_REQUESTS, context.getString(R.string.notif_request_public)))
            .addAction(Notification.Action.Builder(null, context.getString(R.string.decline), action(context, ActionReceiver.DECLINE, r.session, id + 1)).build())
            .addAction(Notification.Action.Builder(null, context.getString(R.string.accept), action(context, ActionReceiver.ACCEPT, r.session, id + 2)).build())
            .build()
        post(context, id, n)
    }

    fun message(context: Context, id: String, sender: String, text: String) {
        val nid = ("message-$id").hashCode()
        val n = builder(context, CH_RECEIVED)
            .setContentTitle(context.getString(R.string.notif_message_from, sender))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open(context, nid, EXTRA_MESSAGE to id))
            .setAutoCancel(true)
            .setPublicVersion(publicVersion(context, CH_RECEIVED, context.getString(R.string.notif_message_public)))
            .build()
        post(context, nid, n)
    }

    /** A transfer ended while SendCtrl wasn't on screen. */
    fun ended(context: Context, t: Transfer) {
        val nid = ("transfer-${t.id}").hashCode()
        val title = when {
            t.incoming && t.state == TransferState.FINISHED -> {
                val n = t.files.count { it.state == FileState.DONE }
                if (n == 1) context.getString(R.string.notif_received_file, t.peer.alias) else context.getString(R.string.notif_received_files, n, t.peer.alias)
            }
            t.incoming -> context.getString(R.string.notif_receive_failed, t.peer.alias)
            t.state == TransferState.FINISHED -> context.getString(R.string.notif_sent, t.peer.alias)
            t.state == TransferState.DECLINED -> context.getString(R.string.state_declined, t.peer.alias)
            else -> context.getString(R.string.notif_send_failed, t.peer.alias)
        }
        val n = builder(context, CH_RECEIVED)
            .setContentTitle(title)
            .setContentText(t.files.filter { it.state == FileState.DONE }.take(3).joinToString(", ") { it.name.substringAfterLast('/') })
            .setContentIntent(open(context, nid, EXTRA_TRANSFER to t.id))
            .setAutoCancel(true)
            .setPublicVersion(publicVersion(context, CH_RECEIVED, title))
            .build()
        post(context, nid, n)
    }

    fun web(context: Context, r: WebRequest) {
        val id = webId(r.session)
        val n = builder(context, CH_REQUESTS)
            .setContentTitle(context.getString(R.string.web_request_title))
            .setContentText(r.ip)
            .setContentIntent(open(context, id))
            .setAutoCancel(true)
            .addAction(Notification.Action.Builder(null, context.getString(R.string.decline), action(context, ActionReceiver.WEB_DECLINE, r.session, id + 1)).build())
            .addAction(Notification.Action.Builder(null, context.getString(R.string.accept), action(context, ActionReceiver.WEB_ACCEPT, r.session, id + 2)).build())
            .build()
        post(context, id, n)
    }

    /** The background service's own notification. */
    fun service(context: Context, active: Transfer?): Notification {
        val b = builder(context, CH_SERVICE)
            .setContentIntent(open(context, 0))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
        if (active == null) {
            // Never "Ready to receive" while this phone's identity can't be opened.
            val shut = context.container.secrets.unreadable.value
            val text = context.getString(if (shut) R.string.identity_unreadable_notify else R.string.service_ready_sub)
            b.setContentTitle(context.getString(if (shut) R.string.not_receiving else R.string.service_ready)).setContentText(text)
            if (shut) b.setStyle(Notification.BigTextStyle().bigText(text))
        } else {
            val total = active.total.coerceAtLeast(1)
            val pct = (active.done * 100 / total).toInt().coerceIn(0, 100)
            b.setContentTitle(if (active.incoming) context.getString(R.string.from_name, active.peer.alias) else context.getString(R.string.to_name, active.peer.alias))
                .setContentText("$pct %")
                .setProgress(100, pct, active.state == TransferState.WAITING)
            b.addAction(Notification.Action.Builder(null, context.getString(R.string.cancel), action(context, ActionReceiver.CANCEL, active.id, 7)).build())
        }
        return b.build()
    }
}
