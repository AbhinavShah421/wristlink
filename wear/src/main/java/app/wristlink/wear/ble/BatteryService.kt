package app.wristlink.wear.ble

import java.util.UUID

/** The standard Bluetooth Battery Service, which iPhones offer to paired accessories. */
object BatteryService {
    val SERVICE: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
    val LEVEL: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")

    /** Battery percentage from a Battery Level value, or null if malformed. */
    fun parseLevel(value: ByteArray): Int? = value.firstOrNull()?.toInt()?.and(0xFF)?.takeIf { it in 0..100 }
}
