package app.wristlink.wear.health

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.PassiveListenerConfig
import kotlinx.coroutines.guava.await

/**
 * Registers for passive health data from Wear OS Health Services. The system batches readings
 * (heart rate when the watch measures it, steps, distance) and delivers them to
 * [PassiveDataService] in the background, even when the app is closed.
 */
object HealthRecorder {
    private const val TAG = "HealthRecorder"

    private val WANTED = setOf(DataType.HEART_RATE_BPM, DataType.STEPS, DataType.DISTANCE)

    val permissions = arrayOf(Manifest.permission.BODY_SENSORS, Manifest.permission.ACTIVITY_RECOGNITION)

    /** Needed (API 33+) to receive heart rate while the app is in the background. */
    val backgroundPermission: String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.BODY_SENSORS_BACKGROUND else null

    fun granted(context: Context) = permissions.all { has(context, it) }

    fun backgroundGranted(context: Context) = backgroundPermission?.let { has(context, it) } ?: true

    private fun has(context: Context, permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** Safe to call repeatedly; returns false if permissions are missing or nothing is supported. */
    suspend fun register(context: Context): Boolean {
        if (!granted(context)) return false
        return try {
            val client = HealthServices.getClient(context).passiveMonitoringClient
            val supported = client.getCapabilitiesAsync().await().supportedDataTypesPassiveMonitoring
            val types = WANTED.filter { it in supported }.toSet()
            if (types.isEmpty()) return false
            val config = PassiveListenerConfig.builder().setDataTypes(types).build()
            client.setPassiveListenerServiceAsync(PassiveDataService::class.java, config).await()
            Log.i(TAG, "passive monitoring registered for $types")
            true
        } catch (e: Exception) {
            Log.w(TAG, "could not register passive monitoring", e)
            false
        }
    }
}
