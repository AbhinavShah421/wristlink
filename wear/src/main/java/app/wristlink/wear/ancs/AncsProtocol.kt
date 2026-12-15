package app.wristlink.wear.ancs

import java.io.ByteArrayOutputStream

/** One 8-byte packet from the Notification Source characteristic. */
data class NotificationEvent(
    val eventId: Int,
    val flags: Int,
    val category: Int,
    val categoryCount: Int,
    /** Unsigned 32-bit notification UID. */
    val uid: Long,
) {
    val isSilent get() = flags and Ancs.FLAG_SILENT != 0
    val isPreExisting get() = flags and Ancs.FLAG_PRE_EXISTING != 0

    companion object {
        fun parse(bytes: ByteArray): NotificationEvent? {
            if (bytes.size < 8) return null
            val r = ByteReader(bytes)
            return NotificationEvent(
                eventId = r.u8()!!,
                flags = r.u8()!!,
                category = r.u8()!!,
                categoryCount = r.u8()!!,
                uid = r.u32le()!!,
            )
        }
    }
}

/** Builders for Control Point commands. */
object AncsCommands {
    const val TITLE_MAX = 64
    const val SUBTITLE_MAX = 64
    const val MESSAGE_MAX = 512

    /** Attributes requested for every notification, in request order. */
    val NOTIFICATION_ATTRIBUTES = intArrayOf(
        Ancs.ATTR_APP_IDENTIFIER,
        Ancs.ATTR_TITLE,
        Ancs.ATTR_SUBTITLE,
        Ancs.ATTR_MESSAGE,
        Ancs.ATTR_DATE,
        Ancs.ATTR_POSITIVE_ACTION_LABEL,
        Ancs.ATTR_NEGATIVE_ACTION_LABEL,
    )

    fun getNotificationAttributes(uid: Long): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(Ancs.CMD_GET_NOTIFICATION_ATTRIBUTES)
        out.writeU32le(uid)
        for (attr in NOTIFICATION_ATTRIBUTES) {
            out.write(attr)
            when (attr) {
                Ancs.ATTR_TITLE -> out.writeU16le(TITLE_MAX)
                Ancs.ATTR_SUBTITLE -> out.writeU16le(SUBTITLE_MAX)
                Ancs.ATTR_MESSAGE -> out.writeU16le(MESSAGE_MAX)
            }
        }
        return out.toByteArray()
    }

    fun getAppAttributes(appIdentifier: String): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(Ancs.CMD_GET_APP_ATTRIBUTES)
        out.write(appIdentifier.toByteArray(Charsets.UTF_8))
        out.write(0)
        out.write(Ancs.APP_ATTR_DISPLAY_NAME)
        return out.toByteArray()
    }

    fun performNotificationAction(uid: Long, actionId: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(Ancs.CMD_PERFORM_NOTIFICATION_ACTION)
        out.writeU32le(uid)
        out.write(actionId)
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.writeU16le(v: Int) {
        write(v and 0xFF)
        write((v shr 8) and 0xFF)
    }

    private fun ByteArrayOutputStream.writeU32le(v: Long) {
        for (i in 0 until 4) write(((v shr (8 * i)) and 0xFF).toInt())
    }
}

/** A complete, reassembled response from the Data Source characteristic. */
sealed interface AncsResponse {
    data class NotificationAttributes(val uid: Long, val attributes: Map<Int, String>) : AncsResponse
    data class AppAttributes(val appIdentifier: String, val attributes: Map<Int, String>) : AncsResponse
}

/**
 * Reassembles Data Source responses, which iOS may split across several GATT notifications.
 *
 * Only one request is outstanding at a time: call [expect] right before writing the command to the
 * Control Point, then pass every Data Source packet to [feed] until it returns a response.
 */
class DataSourceAssembler {
    private var commandId = -1
    private var attributeCount = 0
    private var buffer = ByteArray(0)

    @Synchronized
    fun expect(commandId: Int, attributeCount: Int) {
        this.commandId = commandId
        this.attributeCount = attributeCount
        buffer = ByteArray(0)
    }

    @Synchronized
    fun reset() {
        commandId = -1
        buffer = ByteArray(0)
    }

    @Synchronized
    fun feed(chunk: ByteArray): AncsResponse? {
        if (commandId < 0) return null
        buffer += chunk
        if (buffer.isNotEmpty() && (buffer[0].toInt() and 0xFF) != commandId) {
            // Not the response we are waiting for (e.g. a late reply to a timed-out request).
            reset()
            return null
        }
        val response = parse(buffer, commandId, attributeCount) ?: return null
        reset()
        return response
    }

    companion object {
        /** Returns null while [bytes] holds an incomplete response. */
        fun parse(bytes: ByteArray, commandId: Int, attributeCount: Int): AncsResponse? {
            val r = ByteReader(bytes)
            if (r.u8() != commandId) return null
            return when (commandId) {
                Ancs.CMD_GET_NOTIFICATION_ATTRIBUTES -> {
                    val uid = r.u32le() ?: return null
                    val attrs = r.attributes(attributeCount) ?: return null
                    AncsResponse.NotificationAttributes(uid, attrs)
                }
                Ancs.CMD_GET_APP_ATTRIBUTES -> {
                    val appId = r.cString() ?: return null
                    val attrs = r.attributes(attributeCount) ?: return null
                    AncsResponse.AppAttributes(appId, attrs)
                }
                else -> null
            }
        }
    }
}

/** Little-endian reader whose methods return null when the data runs out. */
internal class ByteReader(private val b: ByteArray) {
    private var pos = 0

    fun u8(): Int? = if (pos < b.size) b[pos++].toInt() and 0xFF else null

    fun u16le(): Int? {
        if (pos + 2 > b.size) return null
        val v = (b[pos].toInt() and 0xFF) or ((b[pos + 1].toInt() and 0xFF) shl 8)
        pos += 2
        return v
    }

    fun u32le(): Long? {
        if (pos + 4 > b.size) return null
        var v = 0L
        for (i in 0 until 4) v = v or ((b[pos + i].toLong() and 0xFF) shl (8 * i))
        pos += 4
        return v
    }

    fun bytes(n: Int): ByteArray? {
        if (pos + n > b.size) return null
        return b.copyOfRange(pos, pos + n).also { pos += n }
    }

    fun cString(): String? {
        var end = pos
        while (end < b.size && b[end] != 0.toByte()) end++
        if (end >= b.size) return null
        return String(b, pos, end - pos, Charsets.UTF_8).also { pos = end + 1 }
    }

    fun attributes(count: Int): Map<Int, String>? {
        val out = LinkedHashMap<Int, String>()
        repeat(count) {
            val id = u8() ?: return null
            val len = u16le() ?: return null
            val value = bytes(len) ?: return null
            out[id] = String(value, Charsets.UTF_8)
        }
        return out
    }
}
