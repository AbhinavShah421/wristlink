package app.wristlink.wear.health

import android.os.SystemClock
import androidx.health.services.client.PassiveListenerService
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import app.wristlink.wear.WristlinkApp
import app.wristlink.wear.companion.HealthRecord
import java.time.Duration
import java.time.Instant

/** Receives batches of passive health data from the system and stores them for the iPhone. */
class PassiveDataService : PassiveListenerService() {

    override fun onNewDataPointsReceived(dataPoints: DataPointContainer) {
        val boot = Instant.ofEpochMilli(System.currentTimeMillis() - SystemClock.elapsedRealtime())
        val samples = buildList {
            dataPoints.getData(DataType.HEART_RATE_BPM).forEach { p ->
                if (p.value > 0) {
                    add(NewSample(HealthRecord.HEART_RATE, p.getTimeInstant(boot).epochSecond, 0, p.value.toFloat()))
                }
            }
            dataPoints.getData(DataType.STEPS).forEach { p ->
                if (p.value > 0) {
                    val start = p.getStartInstant(boot)
                    add(NewSample(HealthRecord.STEPS, start.epochSecond, seconds(start, p.getEndInstant(boot)), p.value.toFloat()))
                }
            }
            dataPoints.getData(DataType.DISTANCE).forEach { p ->
                if (p.value > 0) {
                    val start = p.getStartInstant(boot)
                    add(NewSample(HealthRecord.DISTANCE, start.epochSecond, seconds(start, p.getEndInstant(boot)), p.value.toFloat()))
                }
            }
        }
        if (samples.isEmpty()) return
        val app = applicationContext as WristlinkApp
        app.healthDb.insert(samples)
        app.link.onHealthDataStored()
    }

    private fun seconds(start: Instant, end: Instant) =
        Duration.between(start, end).seconds.coerceIn(0, 0xFFFF).toInt()
}
