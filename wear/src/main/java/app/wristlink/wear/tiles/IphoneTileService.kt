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
import app.wristlink.wear.data.IphoneNotification
import app.wristlink.wear.data.LinkState
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.guava.future

/** Tile with the iPhone's connection and battery, its latest notifications, and Find my iPhone. */
class IphoneTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val app get() = application as WristlinkApp

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        scope.future {
            var finding = app.store.findingIphone.value
            if (clicks.consume(requestParams.currentState.lastClickableId) == FIND) {
                finding = !finding
                app.link.findIphone(finding)
            }
            TileBuilders.Tile.Builder()
                .setResourcesVersion(RESOURCES_VERSION)
                .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout(finding)))
                .build()
        }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest,
    ): ListenableFuture<ResourceBuilders.Resources> = scope.future {
        ResourceBuilders.Resources.Builder()
            .setVersion(RESOURCES_VERSION)
            .addIdToImageMapping(ICON_IPHONE, TileUi.drawable(R.drawable.ic_stat_iphone))
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    private fun layout(finding: Boolean): LayoutElementBuilders.LayoutElement {
        val store = app.store
        val state = store.state.value
        val connected = state is LinkState.Connected
        val battery = store.iphoneBattery.value
        val heading = when {
            connected && battery != null -> getString(R.string.tile_iphone) + " · $battery%"
            connected -> getString(R.string.tile_iphone)
            else -> state.describe()
        }

        val column = LayoutElementBuilders.Column.Builder()
            .setWidth(expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(
                LayoutElementBuilders.Row.Builder()
                    .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                    .addContent(TileUi.icon(ICON_IPHONE, 18f, if (connected) TileUi.PRIMARY else TileUi.GREY))
                    .addContent(TileUi.spacer(widthDp = 4f))
                    .addContent(TileUi.text(heading, 14f, bold = true))
                    .build(),
            )
            .addContent(TileUi.spacer(heightDp = 8f))

        val notifications = store.notifications.value
        if (connected && notifications.isEmpty()) {
            column.addContent(TileUi.text(getString(R.string.tile_no_notifications), 13f, TileUi.GREY))
        }
        if (connected) {
            notifications.take(MAX_SHOWN).forEach {
                column.addContent(card(it))
                column.addContent(TileUi.spacer(heightDp = 4f))
            }
            if (notifications.size > MAX_SHOWN) {
                column.addContent(TileUi.text("+${notifications.size - MAX_SHOWN}", 12f, TileUi.GREY))
            }
        }
        if (store.companionConnected.value) {
            column.addContent(TileUi.spacer(heightDp = 6f))
            column.addContent(findButton(finding))
        }

        return LayoutElementBuilders.Box.Builder()
            .setWidth(expand())
            .setHeight(expand())
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setPadding(ModifiersBuilders.Padding.Builder().setStart(dp(18f)).setEnd(dp(18f)).build())
                    .setClickable(TileUi.openApp(this, "open"))
                    .build(),
            )
            .addContent(column.build())
            .build()
    }

    private fun card(n: IphoneNotification) = LayoutElementBuilders.Box.Builder()
        .setWidth(expand())
        .setModifiers(
            ModifiersBuilders.Modifiers.Builder()
                .setBackground(TileUi.background(TileUi.SURFACE, 14f))
                .setPadding(
                    ModifiersBuilders.Padding.Builder()
                        .setStart(dp(12f)).setEnd(dp(12f)).setTop(dp(5f)).setBottom(dp(5f)).build(),
                )
                .build(),
        )
        .addContent(
            LayoutElementBuilders.Column.Builder()
                .setWidth(expand())
                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_START)
                .addContent(TileUi.text(n.appName, 11f, TileUi.GREY))
                .addContent(TileUi.text(listOf(n.displayTitle, n.body).first { it.isNotBlank() }, 13f))
                .build(),
        )
        .build()

    private fun findButton(finding: Boolean) = LayoutElementBuilders.Box.Builder()
        .setHeight(dp(32f))
        .setModifiers(
            ModifiersBuilders.Modifiers.Builder()
                .setBackground(TileUi.background(if (finding) TileUi.PRIMARY else TileUi.BUTTON, 16f))
                .setPadding(ModifiersBuilders.Padding.Builder().setStart(dp(16f)).setEnd(dp(16f)).build())
                .setClickable(TileUi.load(clicks.id(FIND)))
                .build(),
        )
        .addContent(
            TileUi.text(
                getString(if (finding) R.string.tile_find_stop else R.string.tile_find), 13f,
                if (finding) TileUi.ON_PRIMARY else TileUi.WHITE, bold = true,
            ),
        )
        .build()

    private companion object {
        val clicks = ClickTokens()
        const val FIND = "find"
        const val ICON_IPHONE = "iphone"
        const val RESOURCES_VERSION = "1"
        const val MAX_SHOWN = 2
    }
}
