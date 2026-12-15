package app.wristlink.wear.tiles

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import app.wristlink.wear.ui.MainActivity
import java.nio.ByteBuffer

/**
 * Small helpers for building tile layouts with the core ProtoLayout API.
 *
 * Images use the classic resource-id API (deprecated in favour of ProtoLayoutScope) because it
 * works with every tile renderer on Wear OS 3 and later.
 */
@Suppress("DEPRECATION")
internal object TileUi {
    const val WHITE = 0xFFFFFFFF.toInt()
    const val GREY = 0xFFBDC1C6.toInt()
    const val SURFACE = 0xFF202124.toInt()
    const val BUTTON = 0xFF303134.toInt()
    const val PRIMARY = 0xFFAECBFA.toInt()
    const val ON_PRIMARY = 0xFF000000.toInt()

    fun text(value: String, sizeSp: Float, color: Int = WHITE, bold: Boolean = false, maxLines: Int = 1) =
        LayoutElementBuilders.Text.Builder()
            .setText(value)
            .setMaxLines(maxLines)
            .setOverflow(
                LayoutElementBuilders.TextOverflowProp.Builder()
                    .setValue(LayoutElementBuilders.TEXT_OVERFLOW_ELLIPSIZE).build(),
            )
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setSize(sp(sizeSp))
                    .setColor(argb(color))
                    .apply { if (bold) setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD) }
                    .build(),
            )
            .build()

    fun spacer(heightDp: Float = 0f, widthDp: Float = 0f) =
        LayoutElementBuilders.Spacer.Builder().setHeight(dp(heightDp)).setWidth(dp(widthDp)).build()

    fun icon(resourceId: String, sizeDp: Float, tint: Int = WHITE) =
        LayoutElementBuilders.Image.Builder()
            .setResourceId(resourceId)
            .setWidth(dp(sizeDp))
            .setHeight(dp(sizeDp))
            .setColorFilter(LayoutElementBuilders.ColorFilter.Builder().setTint(argb(tint)).build())
            .build()

    /** A round button showing an icon. */
    fun iconButton(resourceId: String, sizeDp: Float, background: Int, tint: Int, clickable: ModifiersBuilders.Clickable) =
        LayoutElementBuilders.Box.Builder()
            .setWidth(dp(sizeDp))
            .setHeight(dp(sizeDp))
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setBackground(background(background, sizeDp / 2))
                    .setClickable(clickable)
                    .build(),
            )
            .addContent(icon(resourceId, sizeDp * 0.5f, tint))
            .build()

    fun background(color: Int, radiusDp: Float) = ModifiersBuilders.Background.Builder()
        .setColor(argb(color))
        .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(radiusDp)).build())
        .build()

    /** Runs [onTileRequest] again with this id as the last clicked one. */
    fun load(id: String) = ModifiersBuilders.Clickable.Builder()
        .setId(id)
        .setOnClick(ActionBuilders.LoadAction.Builder().build())
        .build()

    /** Opens the app, optionally on a given screen (see [MainActivity.EXTRA_OPEN]). */
    fun openApp(context: Context, id: String, screen: String? = null): ModifiersBuilders.Clickable {
        val component = ComponentName(context, MainActivity::class.java)
        val action = if (screen == null) {
            ActionBuilders.launchAction(component)
        } else {
            ActionBuilders.launchAction(component, mapOf(MainActivity.EXTRA_OPEN to ActionBuilders.stringExtra(screen)))
        }
        return ModifiersBuilders.Clickable.Builder().setId(id).setOnClick(action).build()
    }

    fun drawable(resId: Int) = ResourceBuilders.ImageResource.Builder()
        .setAndroidResourceByResId(ResourceBuilders.AndroidImageResourceByResId.Builder().setResourceId(resId).build())
        .build()

    /** Album art as raw RGB565 pixels, which every tile renderer can draw. */
    fun image(resourceId: String, sizeDp: Float) = LayoutElementBuilders.Image.Builder()
        .setResourceId(resourceId)
        .setWidth(dp(sizeDp))
        .setHeight(dp(sizeDp))
        .setContentScaleMode(LayoutElementBuilders.CONTENT_SCALE_MODE_CROP)

    fun inlineImage(jpeg: ByteArray, sizePx: Int): ResourceBuilders.ImageResource? {
        val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return null
        val bitmap = decoded.scale(sizePx, sizePx).copy(Bitmap.Config.RGB_565, false)
        val buffer = ByteBuffer.allocate(bitmap.byteCount)
        bitmap.copyPixelsToBuffer(buffer)
        return ResourceBuilders.ImageResource.Builder()
            .setInlineResource(
                ResourceBuilders.InlineImageResource.Builder()
                    .setData(buffer.array())
                    .setWidthPx(sizePx)
                    .setHeightPx(sizePx)
                    .setFormat(ResourceBuilders.IMAGE_FORMAT_RGB_565)
                    .build(),
            )
            .build()
    }
}

/**
 * Tile buttons use "load" clicks, which call the tile service again with the id of what was
 * tapped. Ids carry a generation number so a repeated or replayed request cannot run the same
 * tap twice: only an id from the layout currently on screen is acted on.
 */
internal class ClickTokens {
    private var generation = 0

    fun id(action: String) = "$action#$generation"

    /** The action of a fresh tap, or null. */
    fun consume(clickableId: String): String? {
        val action = clickableId.substringBefore('#')
        val gen = clickableId.substringAfter('#', "").toIntOrNull() ?: return null
        if (gen != generation) return null
        generation++
        return action
    }
}
