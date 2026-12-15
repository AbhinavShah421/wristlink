package app.wristlink.wear.tiles

import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import app.wristlink.wear.R
import app.wristlink.wear.WristlinkApp
import app.wristlink.wear.ams.Ams
import app.wristlink.wear.ams.MediaState
import app.wristlink.wear.ams.TrackArtwork
import app.wristlink.wear.ams.artworkKey
import app.wristlink.wear.data.LinkState
import app.wristlink.wear.ui.MainActivity
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.guava.future

/** Tile with what the iPhone is playing, its album art, and play/pause/skip buttons. */
class NowPlayingTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val app get() = application as WristlinkApp

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        scope.future {
            var media = app.store.media.value
            when (clicks.consume(requestParams.currentState.lastClickableId)) {
                PREVIOUS -> app.link.sendMediaCommand(Ams.CMD_PREVIOUS_TRACK)
                NEXT -> app.link.sendMediaCommand(Ams.CMD_NEXT_TRACK)
                TOGGLE -> {
                    app.link.sendMediaCommand(Ams.CMD_TOGGLE_PLAY_PAUSE)
                    // Show the new state now; the iPhone's confirmation refreshes the tile again.
                    media = media?.copy(playbackState = if (media.isPlaying) Ams.STATE_PAUSED else Ams.STATE_PLAYING)
                }
            }
            val art = currentArt(media)
            TileBuilders.Tile.Builder()
                .setResourcesVersion(resourcesVersion(art))
                .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout(media, art != null)))
                .build()
        }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest,
    ): ListenableFuture<ResourceBuilders.Resources> = scope.future {
        val art = currentArt(app.store.media.value)
        ResourceBuilders.Resources.Builder()
            .setVersion(requestParams.version)
            .addIdToImageMapping(ICON_PLAY, TileUi.drawable(R.drawable.ic_play))
            .addIdToImageMapping(ICON_PAUSE, TileUi.drawable(R.drawable.ic_pause))
            .addIdToImageMapping(ICON_NEXT, TileUi.drawable(R.drawable.ic_skip_next))
            .addIdToImageMapping(ICON_PREVIOUS, TileUi.drawable(R.drawable.ic_skip_previous))
            .apply { art?.let { TileUi.inlineImage(it.jpeg, ART_PX) }?.let { addIdToImageMapping(IMAGE_ART, it) } }
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    private fun currentArt(media: MediaState?): TrackArtwork? =
        app.store.artwork.value?.takeIf { media != null && it.key == media.artworkKey() }

    private fun resourcesVersion(art: TrackArtwork?) = if (art == null) "1" else "1-${art.key.hashCode()}"

    private fun layout(media: MediaState?, hasArt: Boolean): LayoutElementBuilders.LayoutElement {
        val connected = app.store.state.value is LinkState.Connected
        val content = when {
            !connected -> TileUi.text(getString(R.string.tile_not_connected), 14f, TileUi.GREY, maxLines = 2)
            media == null || !media.hasPlayer -> TileUi.text(getString(R.string.tile_nothing_playing), 14f, TileUi.GREY, maxLines = 2)
            else -> player(media, hasArt)
        }
        return LayoutElementBuilders.Box.Builder()
            .setWidth(expand())
            .setHeight(expand())
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setPadding(ModifiersBuilders.Padding.Builder().setStart(dp(20f)).setEnd(dp(20f)).build())
                    .setClickable(TileUi.openApp(this, "open", MainActivity.OPEN_MEDIA))
                    .build(),
            )
            .addContent(content)
            .build()
    }

    private fun player(media: MediaState, hasArt: Boolean): LayoutElementBuilders.LayoutElement {
        val column = LayoutElementBuilders.Column.Builder()
            .setWidth(expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
        if (hasArt) {
            column.addContent(
                TileUi.image(IMAGE_ART, ART_DP)
                    .setModifiers(
                        ModifiersBuilders.Modifiers.Builder().setBackground(TileUi.background(TileUi.SURFACE, 10f)).build(),
                    )
                    .build(),
            )
            column.addContent(TileUi.spacer(heightDp = 6f))
        }
        column.addContent(TileUi.text(media.title.ifBlank { media.playerName }, 15f, bold = true))
        val artist = media.artist.ifBlank { if (media.title.isNotBlank()) media.playerName else "" }
        if (artist.isNotBlank()) column.addContent(TileUi.text(artist, 12f, TileUi.GREY))
        column.addContent(TileUi.spacer(heightDp = if (hasArt) 6f else 12f))

        val supported = { command: Int -> media.supportedCommands.isEmpty() || media.supports(command) }
        val row = LayoutElementBuilders.Row.Builder().setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
        if (supported(Ams.CMD_PREVIOUS_TRACK)) {
            row.addContent(TileUi.iconButton(ICON_PREVIOUS, 40f, TileUi.BUTTON, TileUi.WHITE, TileUi.load(clicks.id(PREVIOUS))))
            row.addContent(TileUi.spacer(widthDp = 8f))
        }
        row.addContent(
            TileUi.iconButton(
                if (media.isPlaying) ICON_PAUSE else ICON_PLAY, 52f, TileUi.PRIMARY, TileUi.ON_PRIMARY,
                TileUi.load(clicks.id(TOGGLE)),
            ),
        )
        if (supported(Ams.CMD_NEXT_TRACK)) {
            row.addContent(TileUi.spacer(widthDp = 8f))
            row.addContent(TileUi.iconButton(ICON_NEXT, 40f, TileUi.BUTTON, TileUi.WHITE, TileUi.load(clicks.id(NEXT))))
        }
        column.addContent(row.build())
        return column.build()
    }

    private companion object {
        val clicks = ClickTokens()
        const val PREVIOUS = "previous"
        const val TOGGLE = "toggle"
        const val NEXT = "next"
        const val ICON_PLAY = "play"
        const val ICON_PAUSE = "pause"
        const val ICON_NEXT = "next"
        const val ICON_PREVIOUS = "previous"
        const val IMAGE_ART = "art"
        const val ART_DP = 52f
        const val ART_PX = 104
    }
}
