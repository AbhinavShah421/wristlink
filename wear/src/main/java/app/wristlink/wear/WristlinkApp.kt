package app.wristlink.wear

import android.app.Application
import app.wristlink.wear.ble.IphoneLink
import app.wristlink.wear.data.NotificationStore
import app.wristlink.wear.notify.WatchNotifier

class WristlinkApp : Application() {
    val store by lazy { NotificationStore() }
    val notifier by lazy { WatchNotifier(this) }
    val link by lazy { IphoneLink(this, store, notifier) }
}
