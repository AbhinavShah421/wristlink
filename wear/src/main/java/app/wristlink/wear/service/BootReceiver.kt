package app.wristlink.wear.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.wristlink.wear.WristlinkApp

/** Restarts the link after a reboot or app update, once an iPhone has been paired. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as WristlinkApp
        if (app.link.savedIphoneAddress != null) LinkService.start(context)
    }
}
