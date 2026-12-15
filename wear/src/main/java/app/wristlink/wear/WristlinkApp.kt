package app.wristlink.wear

import android.app.Application
import app.wristlink.wear.ble.IphoneLink
import app.wristlink.wear.contacts.ContactsRepository
import app.wristlink.wear.data.LinkStore
import app.wristlink.wear.health.HealthDb
import app.wristlink.wear.notify.WatchNotifier
import app.wristlink.wear.tiles.SurfaceUpdates

class WristlinkApp : Application() {
    val store by lazy { LinkStore() }
    val notifier by lazy { WatchNotifier(this) }
    val healthDb by lazy { HealthDb(this) }
    val contacts by lazy { ContactsRepository(this, store).also { it.load() } }
    val link by lazy { IphoneLink(this, store, notifier, healthDb, contacts) }

    override fun onCreate() {
        super.onCreate()
        SurfaceUpdates(this, store).start() // keeps tiles and complications current
    }
}
