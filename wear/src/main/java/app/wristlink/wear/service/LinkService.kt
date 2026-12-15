package app.wristlink.wear.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.wristlink.wear.WristlinkApp
import app.wristlink.wear.data.LinkState
import app.wristlink.wear.health.HealthRecorder
import app.wristlink.wear.notify.WatchNotifier
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Keeps the iPhone link alive in the background as a "connected device" foreground service. */
class LinkService : Service() {
    private val scope = MainScope()
    private val app get() = application as WristlinkApp

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        app.notifier.createChannels()
        ServiceCompat.startForeground(
            this,
            WatchNotifier.STATUS_ID,
            app.notifier.statusNotification(LinkState.Stopped.describe()),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
        app.link.start()
        scope.launch { app.store.state.collect { app.notifier.updateStatus(it.describe()) } }
        scope.launch {
            HealthRecorder.register(this@LinkService) // re-register after reboots/updates
            app.store.setHealthPending(app.healthDb.pendingCount())
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        scope.cancel()
        app.link.stop()
        super.onDestroy()
    }

    companion object {
        /** Starts the service if the Bluetooth permissions it needs have been granted. */
        fun start(context: Context): Boolean {
            if (!Permissions.bluetoothGranted(context)) return false
            ContextCompat.startForegroundService(context, Intent(context, LinkService::class.java))
            return true
        }
    }
}
