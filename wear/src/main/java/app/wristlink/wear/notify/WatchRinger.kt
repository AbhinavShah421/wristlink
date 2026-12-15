package app.wristlink.wear.notify

import android.content.Context
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import app.wristlink.wear.data.LinkStore

/** Rings and vibrates the watch when the iPhone app asks "find my watch". */
class WatchRinger(
    private val context: Context,
    private val notifier: WatchNotifier,
    private val store: LinkStore,
    /** Called when ringing stops by itself after [TIMEOUT_MS]. */
    private val onTimeout: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val vibrator: Vibrator? = context.getSystemService(Vibrator::class.java)
    private var ringtone: Ringtone? = null
    private val timeout = Runnable { onTimeout() }

    fun start() = handler.post {
        if (ringtone != null) return@post
        val uri = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        ringtone = RingtoneManager.getRingtone(context, uri)?.apply {
            audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            isLooping = true
            play()
        }
        vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 500), 0))
        notifier.showFindWatch()
        store.setWatchRinging(true)
        handler.postDelayed(timeout, TIMEOUT_MS)
    }

    fun stop() = handler.post {
        handler.removeCallbacks(timeout)
        ringtone?.stop()
        ringtone = null
        vibrator?.cancel()
        notifier.cancelFindWatch()
        store.setWatchRinging(false)
    }

    private companion object {
        const val TIMEOUT_MS = 60_000L
    }
}
