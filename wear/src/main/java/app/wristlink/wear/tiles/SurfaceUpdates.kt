package app.wristlink.wear.tiles

import android.content.ComponentName
import android.content.Context
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import app.wristlink.wear.ams.MediaState
import app.wristlink.wear.complications.IphoneBatteryComplicationService
import app.wristlink.wear.complications.NotificationsComplicationService
import app.wristlink.wear.data.LinkState
import app.wristlink.wear.data.LinkStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Asks the system to refresh our tiles and watch-face complications when what they show changes.
 * Only the visible parts are compared, so e.g. the playback position ticking does not count.
 */
@OptIn(FlowPreview::class)
class SurfaceUpdates(private val context: Context, private val store: LinkStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun start() {
        val tiles = TileService.getUpdater(context)
        val connected = store.state.map { it is LinkState.Connected }

        refreshOn(
            combine(store.media.map { it?.visible() }, store.artwork.map { it?.key }, connected) { a, b, c -> Triple(a, b, c) },
        ) { tiles.requestUpdate(NowPlayingTileService::class.java) }

        refreshOn(
            combine(
                store.state, store.iphoneBattery, store.companionConnected, store.findingIphone,
                store.notifications.map { list -> list.size to list.take(2).map { it.uid to it.title } },
            ) { values -> values.toList() },
        ) { tiles.requestUpdate(IphoneTileService::class.java) }

        val battery = complications(IphoneBatteryComplicationService::class.java)
        refreshOn(store.iphoneBattery) { battery.requestUpdateAll() }

        val count = complications(NotificationsComplicationService::class.java)
        refreshOn(store.notifications.map { it.size }) { count.requestUpdateAll() }
    }

    private fun complications(service: Class<*>) =
        ComplicationDataSourceUpdateRequester.create(context, ComponentName(context, service))

    private fun <T> refreshOn(flow: Flow<T>, refresh: () -> Unit) {
        scope.launch {
            flow.distinctUntilChanged()
                .drop(1) // the initial value; surfaces ask for it themselves
                .debounce(DEBOUNCE_MS)
                .collect { refresh() }
        }
    }

    private fun MediaState.visible() = listOf(playerName, title, artist, isPlaying, supportedCommands)

    private companion object {
        const val DEBOUNCE_MS = 500L
    }
}
