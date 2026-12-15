package app.wristlink.wear.companion

import java.util.UUID

/**
 * Wristlink's own GATT service, hosted by the watch, used by the Wristlink iPhone app.
 *
 * Each GATT write / notification carries exactly one message: `[type: u8][payload…]`.
 * Messages must fit in one packet (MTU − 3 bytes); larger transfers will get their own framing.
 *
 * Keep in sync with `ios/Wristlink/WireProtocol.swift`.
 */
object Wristlink {
    val SERVICE: UUID = UUID.fromString("5a1e0001-7c6b-4d2a-9f3e-8b1d2c3a4f50")
    val PROTOCOL_VERSION: UUID = UUID.fromString("5a1e0002-7c6b-4d2a-9f3e-8b1d2c3a4f50") // read
    val WATCH_TO_PHONE: UUID = UUID.fromString("5a1e0003-7c6b-4d2a-9f3e-8b1d2c3a4f50") // notify
    val PHONE_TO_WATCH: UUID = UUID.fromString("5a1e0004-7c6b-4d2a-9f3e-8b1d2c3a4f50") // write
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val VERSION: Byte = 1
}

sealed interface WireMessage {
    /** Either side: start ringing the other device. */
    data object FindDeviceStart : WireMessage

    /** Either side: stop ringing (sent by whichever side stops first). */
    data object FindDeviceStop : WireMessage

    /** Phone → watch: please send [WatchStatus]. */
    data object StatusRequest : WireMessage

    /** Watch → phone. */
    data class WatchStatus(val batteryPercent: Int, val charging: Boolean) : WireMessage

    fun encode(): ByteArray = when (this) {
        FindDeviceStart -> byteArrayOf(TYPE_FIND_START)
        FindDeviceStop -> byteArrayOf(TYPE_FIND_STOP)
        StatusRequest -> byteArrayOf(TYPE_STATUS_REQUEST)
        is WatchStatus -> byteArrayOf(
            TYPE_WATCH_STATUS,
            batteryPercent.coerceIn(0, 100).toByte(),
            (if (charging) 1 else 0).toByte(),
        )
    }

    companion object {
        const val TYPE_FIND_START: Byte = 0x10
        const val TYPE_FIND_STOP: Byte = 0x11
        const val TYPE_STATUS_REQUEST: Byte = 0x20
        const val TYPE_WATCH_STATUS: Byte = 0x21

        fun decode(b: ByteArray): WireMessage? {
            if (b.isEmpty()) return null
            return when (b[0]) {
                TYPE_FIND_START -> FindDeviceStart
                TYPE_FIND_STOP -> FindDeviceStop
                TYPE_STATUS_REQUEST -> StatusRequest
                TYPE_WATCH_STATUS -> if (b.size >= 3) {
                    WatchStatus(b[1].toInt() and 0xFF, b[2].toInt() != 0)
                } else {
                    null
                }
                else -> null // unknown types are ignored, so newer peers stay compatible
            }
        }
    }
}
