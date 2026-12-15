package app.wristlink.wear.notify

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.wristlink.wear.R
import app.wristlink.wear.ancs.Ancs
import app.wristlink.wear.data.IphoneNotification
import app.wristlink.wear.ui.MainActivity
import java.util.concurrent.ConcurrentHashMap

/** Shows mirrored iPhone notifications as native Wear OS notifications. */
class WatchNotifier(private val context: Context) {
    private val nm = NotificationManagerCompat.from(context)
    private val posted: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    fun createChannels() {
        nm.createNotificationChannelsCompat(
            listOf(
                NotificationChannelCompat.Builder(CHANNEL_NOTIFICATIONS, NotificationManagerCompat.IMPORTANCE_HIGH)
                    .setName(context.getString(R.string.channel_notifications)).build(),
                NotificationChannelCompat.Builder(CHANNEL_CALLS, NotificationManagerCompat.IMPORTANCE_HIGH)
                    .setName(context.getString(R.string.channel_calls)).build(),
                NotificationChannelCompat.Builder(CHANNEL_STATUS, NotificationManagerCompat.IMPORTANCE_MIN)
                    .setName(context.getString(R.string.channel_status)).build(),
            ),
        )
    }

    fun statusNotification(text: String): Notification =
        NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_stat_iphone)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openApp())
            .build()

    @SuppressLint("MissingPermission")
    fun updateStatus(text: String) {
        if (nm.areNotificationsEnabled()) runCatching { nm.notify(STATUS_ID, statusNotification(text)) }
    }

    @SuppressLint("MissingPermission")
    fun post(n: IphoneNotification, alert: Boolean) {
        if (!nm.areNotificationsEnabled()) return
        val b = NotificationCompat.Builder(context, if (n.isIncomingCall) CHANNEL_CALLS else CHANNEL_NOTIFICATIONS)
            .setSmallIcon(R.drawable.ic_stat_iphone)
            .setContentTitle(n.displayTitle)
            .setContentText(n.body)
            .setSubText(n.appName)
            .setStyle(NotificationCompat.BigTextStyle().bigText(n.body))
            .setSilent(!alert)
            .setContentIntent(openApp())
            .setCategory(categoryFor(n.category))
            .setPriority(if (n.isIncomingCall) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
        n.timestampMillis?.let { b.setWhen(it).setShowWhen(true) }
        if (n.hasPositiveAction) {
            b.addAction(0, n.positiveLabel ?: context.getString(R.string.action_positive), actionIntent(n.uid, Ancs.ACTION_POSITIVE))
        }
        if (n.hasNegativeAction) {
            b.addAction(0, n.negativeLabel ?: context.getString(R.string.action_negative), actionIntent(n.uid, Ancs.ACTION_NEGATIVE))
        }
        if (n.isIncomingCall) {
            b.setOngoing(true) // cleared when iOS reports the call ended
        } else if (n.hasNegativeAction) {
            // Swiping it away on the watch clears it on the iPhone too.
            b.setDeleteIntent(actionIntent(n.uid, Ancs.ACTION_NEGATIVE))
        }
        try {
            nm.notify(TAG, n.uid.toInt(), b.build())
            posted += n.uid
        } catch (_: SecurityException) {
            // Notification permission revoked; the in-app list still shows it.
        }
    }

    /** Shown while the iPhone app is ringing the watch; its action stops the ringing. */
    @SuppressLint("MissingPermission")
    fun showFindWatch() {
        if (!nm.areNotificationsEnabled()) return
        val stop = PendingIntent.getBroadcast(
            context, FIND_WATCH_ID,
            Intent(context, ActionReceiver::class.java).setAction(ActionReceiver.ACTION_STOP_RINGING),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_CALLS)
            .setSmallIcon(R.drawable.ic_stat_iphone)
            .setContentTitle(context.getString(R.string.find_watch_title))
            .setContentText(context.getString(R.string.find_watch_text))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setSilent(true) // WatchRinger plays the sound
            .setOngoing(true)
            .setContentIntent(openApp())
            .addAction(0, context.getString(R.string.find_watch_stop), stop)
            .build()
        runCatching { nm.notify(FIND_WATCH_ID, n) }
    }

    fun cancelFindWatch() = nm.cancel(FIND_WATCH_ID)

    fun cancel(uid: Long) {
        nm.cancel(TAG, uid.toInt())
        posted -= uid
    }

    fun cancelAll() = posted.toList().forEach(::cancel)

    private fun actionIntent(uid: Long, actionId: Int): PendingIntent {
        val intent = Intent(context, ActionReceiver::class.java)
            .setAction(ActionReceiver.ACTION)
            .putExtra(ActionReceiver.EXTRA_UID, uid)
            .putExtra(ActionReceiver.EXTRA_ACTION_ID, actionId)
        return PendingIntent.getBroadcast(
            context, (uid * 2 + actionId).toInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE,
    )

    private fun categoryFor(category: Int): String? = when (category) {
        Ancs.CATEGORY_INCOMING_CALL -> NotificationCompat.CATEGORY_CALL
        Ancs.CATEGORY_MISSED_CALL, Ancs.CATEGORY_VOICEMAIL -> NotificationCompat.CATEGORY_MISSED_CALL
        Ancs.CATEGORY_SOCIAL -> NotificationCompat.CATEGORY_MESSAGE
        Ancs.CATEGORY_EMAIL -> NotificationCompat.CATEGORY_EMAIL
        Ancs.CATEGORY_SCHEDULE -> NotificationCompat.CATEGORY_EVENT
        Ancs.CATEGORY_HEALTH_AND_FITNESS -> NotificationCompat.CATEGORY_WORKOUT
        Ancs.CATEGORY_LOCATION -> NotificationCompat.CATEGORY_NAVIGATION
        else -> null
    }

    companion object {
        const val STATUS_ID = 1
        private const val FIND_WATCH_ID = 2
        private const val TAG = "iphone"
        const val CHANNEL_NOTIFICATIONS = "iphone_notifications"
        const val CHANNEL_CALLS = "iphone_calls"
        const val CHANNEL_STATUS = "link_status"
    }
}
