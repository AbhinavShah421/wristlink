package app.wristlink.wear.complications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import app.wristlink.wear.R
import app.wristlink.wear.WristlinkApp
import app.wristlink.wear.ui.MainActivity

private fun Context.openAppIntent(): PendingIntent = PendingIntent.getActivity(
    this, 0,
    Intent(this, MainActivity::class.java),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

private fun text(s: String) = PlainComplicationText.Builder(s).build()

private fun Context.icon(resId: Int) = MonochromaticImage.Builder(Icon.createWithResource(this, resId)).build()

/** The iPhone's battery level for a watch-face slot (as a ring or as text). */
class IphoneBatteryComplicationService : SuspendingComplicationDataSourceService() {
    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData =
        build(request.complicationType, (application as WristlinkApp).store.iphoneBattery.value)

    override fun getPreviewData(type: ComplicationType): ComplicationData = build(type, 80)

    private fun build(type: ComplicationType, percent: Int?): ComplicationData {
        val description = text(getString(R.string.complication_iphone_battery))
        val value = text(percent?.let { "$it%" } ?: "--")
        return when (type) {
            ComplicationType.RANGED_VALUE -> if (percent == null) {
                NoDataComplicationData() // the watch face shows its own empty state
            } else {
                RangedValueComplicationData.Builder(percent.toFloat(), 0f, 100f, description)
                    .setText(value)
                    .setMonochromaticImage(icon(R.drawable.ic_stat_iphone))
                    .setTapAction(openAppIntent())
                    .build()
            }
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(value, description)
                .setMonochromaticImage(icon(R.drawable.ic_stat_iphone))
                .setTapAction(openAppIntent())
                .build()
            else -> NoDataComplicationData()
        }
    }
}

/** How many iPhone notifications are waiting, for a watch-face slot. */
class NotificationsComplicationService : SuspendingComplicationDataSourceService() {
    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData =
        build(request.complicationType, (application as WristlinkApp).store.notifications.value.size)

    override fun getPreviewData(type: ComplicationType): ComplicationData = build(type, 3)

    private fun build(type: ComplicationType, count: Int): ComplicationData {
        if (type != ComplicationType.SHORT_TEXT) return NoDataComplicationData()
        return ShortTextComplicationData.Builder(
            text(count.toString()),
            text(resources.getQuantityString(R.plurals.notification_count, count, count)),
        )
            .setMonochromaticImage(icon(R.drawable.ic_notifications))
            .setTapAction(openAppIntent())
            .build()
    }
}
