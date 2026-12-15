package app.wristlink.wear.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.wristlink.wear.WristlinkApp

/** Sends a notification action (button tap or swipe-dismiss) back to the iPhone. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val uid = intent.getLongExtra(EXTRA_UID, -1)
        val actionId = intent.getIntExtra(EXTRA_ACTION_ID, -1)
        if (uid < 0 || actionId < 0) return
        (context.applicationContext as WristlinkApp).link.performAction(uid, actionId)
    }

    companion object {
        const val ACTION = "app.wristlink.wear.NOTIFICATION_ACTION"
        const val EXTRA_UID = "uid"
        const val EXTRA_ACTION_ID = "action_id"
    }
}
