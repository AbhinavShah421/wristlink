package app.wristlink.wear.companion

import java.nio.ByteBuffer
import java.nio.ByteOrder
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

    /** Phone → watch: send health records with id > [afterId]. */
    data class HealthSyncRequest(val afterId: Long) : WireMessage

    /**
     * Watch → phone: a packet of health records. [epoch] identifies the watch's database, so
     * record ids stay unique across app reinstalls.
     */
    data class HealthBatch(val epoch: Long, val records: List<HealthRecord>) : WireMessage

    /** Watch → phone: sync finished up to [lastId]; [more] = call again for the rest. */
    data class HealthSyncDone(val lastId: Long, val more: Boolean) : WireMessage

    /** Phone → watch: records up to [lastId] are safely in Apple Health and can be deleted. */
    data class HealthAck(val lastId: Long) : WireMessage

    /** Watch → phone: new health data was recorded; the phone may sync. */
    data object HealthDataAvailable : WireMessage

    /** Phone → watch: a contacts transfer of [totalBytes] (see ContactsCodec) is starting. */
    data class ContactsBegin(val syncId: Long, val totalBytes: Long) : WireMessage

    /** Phone → watch: part of the contacts blob, placed at [offset]. */
    class ContactsChunk(val syncId: Long, val offset: Long, val data: ByteArray) : WireMessage {
        override fun equals(other: Any?) = other is ContactsChunk && other.syncId == syncId &&
            other.offset == offset && other.data.contentEquals(data)

        override fun hashCode() = (syncId * 31 + offset).hashCode() * 31 + data.contentHashCode()
        override fun toString() = "ContactsChunk(syncId=$syncId, offset=$offset, ${data.size} bytes)"
    }

    /** Phone → watch: transfer complete; [crc32] of the whole blob. */
    data class ContactsEnd(val syncId: Long, val crc32: Long) : WireMessage

    /** Watch → phone: CRC-32 of the contacts the watch has (0 = none). The phone resends if different. */
    data class ContactsState(val crc32: Long) : WireMessage

    /** Phone → watch: the iPhone app's camera screen opened or closed. */
    data class CameraState(val open: Boolean) : WireMessage

    /** Watch → phone: take a photo after [delaySeconds]. */
    data class CameraShutter(val delaySeconds: Int) : WireMessage

    /** Phone → watch: the photo was saved ([ok]) or failed. */
    data class CameraResult(val ok: Boolean) : WireMessage

    /** Watch → phone: switch between front and back camera. */
    data object CameraSwitch : WireMessage

    /** Watch → phone: please send cover art for this track (fields are truncated to fit a packet). */
    data class ArtworkRequest(val requestId: Long, val title: String, val artist: String, val album: String) : WireMessage

    /** Phone → watch: a JPEG of [totalBytes] follows (0 = no artwork found). */
    data class ArtworkBegin(val requestId: Long, val totalBytes: Long) : WireMessage

    class ArtworkChunk(val requestId: Long, val offset: Long, val data: ByteArray) : WireMessage {
        override fun equals(other: Any?) = other is ArtworkChunk && other.requestId == requestId &&
            other.offset == offset && other.data.contentEquals(data)

        override fun hashCode() = (requestId * 31 + offset).hashCode() * 31 + data.contentHashCode()
        override fun toString() = "ArtworkChunk(requestId=$requestId, offset=$offset, ${data.size} bytes)"
    }

    data class ArtworkEnd(val requestId: Long, val crc32: Long) : WireMessage

    fun encode(): ByteArray = when (this) {
        is HealthSyncRequest -> buffer(5).put(TYPE_HEALTH_SYNC_REQUEST).putU32(afterId).array()
        is HealthBatch -> {
            require(records.size <= 255) { "too many records for one packet" }
            buffer(HEALTH_BATCH_HEADER + records.size * HEALTH_RECORD_SIZE).apply {
                put(TYPE_HEALTH_BATCH)
                putU32(epoch)
                put(records.size.toByte())
                records.forEach { r ->
                    putU32(r.id)
                    put(r.type.toByte())
                    putU32(r.startEpochSeconds)
                    putShort(r.durationSeconds.coerceIn(0, 0xFFFF).toShort())
                    putFloat(r.value)
                }
            }.array()
        }
        is HealthSyncDone -> buffer(6).put(TYPE_HEALTH_SYNC_DONE).putU32(lastId).put((if (more) 1 else 0).toByte()).array()
        is HealthAck -> buffer(5).put(TYPE_HEALTH_ACK).putU32(lastId).array()
        HealthDataAvailable -> byteArrayOf(TYPE_HEALTH_DATA_AVAILABLE)
        is ContactsBegin -> buffer(9).put(TYPE_CONTACTS_BEGIN).putU32(syncId).putU32(totalBytes).array()
        is ContactsChunk -> buffer(CONTACTS_CHUNK_HEADER + data.size)
            .put(TYPE_CONTACTS_CHUNK).putU32(syncId).putU32(offset).put(data).array()
        is ContactsEnd -> buffer(9).put(TYPE_CONTACTS_END).putU32(syncId).putU32(crc32).array()
        is ContactsState -> buffer(5).put(TYPE_CONTACTS_STATE).putU32(crc32).array()
        is CameraState -> byteArrayOf(TYPE_CAMERA_STATE, (if (open) 1 else 0).toByte())
        is CameraShutter -> byteArrayOf(TYPE_CAMERA_SHUTTER, delaySeconds.coerceIn(0, 255).toByte())
        is CameraResult -> byteArrayOf(TYPE_CAMERA_RESULT, (if (ok) 1 else 0).toByte())
        CameraSwitch -> byteArrayOf(TYPE_CAMERA_SWITCH)
        is ArtworkRequest -> {
            val fields = listOf(title, artist, album).map { it.toByteArray(Charsets.UTF_8) }
            buffer(5 + fields.sumOf { it.size + 1 }).apply {
                put(TYPE_ARTWORK_REQUEST)
                putU32(requestId)
                fields.forEach { put(it).put(0) }
            }.array()
        }
        is ArtworkBegin -> buffer(9).put(TYPE_ARTWORK_BEGIN).putU32(requestId).putU32(totalBytes).array()
        is ArtworkChunk -> buffer(CONTACTS_CHUNK_HEADER + data.size)
            .put(TYPE_ARTWORK_CHUNK).putU32(requestId).putU32(offset).put(data).array()
        is ArtworkEnd -> buffer(9).put(TYPE_ARTWORK_END).putU32(requestId).putU32(crc32).array()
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
        const val TYPE_HEALTH_SYNC_REQUEST: Byte = 0x30
        const val TYPE_HEALTH_BATCH: Byte = 0x31
        const val TYPE_HEALTH_SYNC_DONE: Byte = 0x32
        const val TYPE_HEALTH_ACK: Byte = 0x33
        const val TYPE_HEALTH_DATA_AVAILABLE: Byte = 0x34
        const val TYPE_CONTACTS_BEGIN: Byte = 0x40
        const val TYPE_CONTACTS_CHUNK: Byte = 0x41
        const val TYPE_CONTACTS_END: Byte = 0x42
        const val TYPE_CONTACTS_STATE: Byte = 0x43
        const val TYPE_CAMERA_STATE: Byte = 0x50
        const val TYPE_CAMERA_SHUTTER: Byte = 0x51
        const val TYPE_CAMERA_RESULT: Byte = 0x52
        const val TYPE_CAMERA_SWITCH: Byte = 0x53
        const val TYPE_ARTWORK_REQUEST: Byte = 0x60
        const val TYPE_ARTWORK_BEGIN: Byte = 0x61
        const val TYPE_ARTWORK_CHUNK: Byte = 0x62
        const val TYPE_ARTWORK_END: Byte = 0x63

        /**
         * Builds an [ArtworkRequest] that fits in [maxPayload] bytes, cutting each text field
         * (on a UTF-8 character boundary) to an equal share of the space.
         */
        fun artworkRequest(requestId: Long, title: String, artist: String, album: String, maxPayload: Int): ArtworkRequest {
            val share = ((maxPayload - 8) / 3).coerceAtLeast(0) // type + id + three terminators
            return ArtworkRequest(requestId, truncateUtf8(title, share), truncateUtf8(artist, share), truncateUtf8(album, share))
        }

        fun truncateUtf8(s: String, maxBytes: Int): String {
            if (s.toByteArray(Charsets.UTF_8).size <= maxBytes) return s
            val out = StringBuilder()
            var used = 0
            var i = 0
            while (i < s.length) {
                val cp = s.codePointAt(i)
                val len = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).size
                if (used + len > maxBytes) break
                out.appendCodePoint(cp)
                used += len
                i += Character.charCount(cp)
            }
            return out.toString()
        }

        /** type(1) + syncId(4) + offset(4) */
        const val CONTACTS_CHUNK_HEADER = 9

        /** type(1) + epoch(4) + count(1) */
        const val HEALTH_BATCH_HEADER = 6

        /** id(4) + type(1) + start(4) + duration(2) + value(4) */
        const val HEALTH_RECORD_SIZE = 15

        /** How many health records fit in one notification of [maxPayload] bytes (MTU − 3). */
        fun recordsPerPacket(maxPayload: Int): Int =
            ((maxPayload - HEALTH_BATCH_HEADER) / HEALTH_RECORD_SIZE).coerceIn(1, 255)

        private fun buffer(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

        private fun ByteBuffer.putU32(v: Long): ByteBuffer = putInt((v and 0xFFFFFFFFL).toInt())

        private fun ByteBuffer.getU32(): Long = int.toLong() and 0xFFFFFFFFL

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
                TYPE_HEALTH_SYNC_REQUEST -> if (b.size >= 5) HealthSyncRequest(read(b).getU32()) else null
                TYPE_HEALTH_SYNC_DONE -> if (b.size >= 6) read(b).let { HealthSyncDone(it.getU32(), it.get().toInt() != 0) } else null
                TYPE_HEALTH_ACK -> if (b.size >= 5) HealthAck(read(b).getU32()) else null
                TYPE_HEALTH_DATA_AVAILABLE -> HealthDataAvailable
                TYPE_HEALTH_BATCH -> decodeBatch(b)
                TYPE_CONTACTS_BEGIN -> if (b.size >= 9) read(b).let { ContactsBegin(it.getU32(), it.getU32()) } else null
                TYPE_CONTACTS_CHUNK -> if (b.size >= CONTACTS_CHUNK_HEADER) {
                    read(b).let { ContactsChunk(it.getU32(), it.getU32(), b.copyOfRange(CONTACTS_CHUNK_HEADER, b.size)) }
                } else {
                    null
                }
                TYPE_CONTACTS_END -> if (b.size >= 9) read(b).let { ContactsEnd(it.getU32(), it.getU32()) } else null
                TYPE_CONTACTS_STATE -> if (b.size >= 5) ContactsState(read(b).getU32()) else null
                TYPE_CAMERA_STATE -> if (b.size >= 2) CameraState(b[1].toInt() != 0) else null
                TYPE_CAMERA_SHUTTER -> if (b.size >= 2) CameraShutter(b[1].toInt() and 0xFF) else null
                TYPE_CAMERA_RESULT -> if (b.size >= 2) CameraResult(b[1].toInt() != 0) else null
                TYPE_CAMERA_SWITCH -> CameraSwitch
                TYPE_ARTWORK_REQUEST -> decodeArtworkRequest(b)
                TYPE_ARTWORK_BEGIN -> if (b.size >= 9) read(b).let { ArtworkBegin(it.getU32(), it.getU32()) } else null
                TYPE_ARTWORK_CHUNK -> if (b.size >= CONTACTS_CHUNK_HEADER) {
                    read(b).let { ArtworkChunk(it.getU32(), it.getU32(), b.copyOfRange(CONTACTS_CHUNK_HEADER, b.size)) }
                } else {
                    null
                }
                TYPE_ARTWORK_END -> if (b.size >= 9) read(b).let { ArtworkEnd(it.getU32(), it.getU32()) } else null
                else -> null // unknown types are ignored, so newer peers stay compatible
            }
        }

        /** Reader positioned after the type byte. */
        private fun read(b: ByteArray): ByteBuffer = ByteBuffer.wrap(b, 1, b.size - 1).order(ByteOrder.LITTLE_ENDIAN)

        private fun decodeArtworkRequest(b: ByteArray): ArtworkRequest? {
            if (b.size < 5) return null
            val id = read(b).getU32()
            val fields = mutableListOf<String>()
            var start = 5
            for (i in 5 until b.size) {
                if (b[i] == 0.toByte()) {
                    fields += String(b, start, i - start, Charsets.UTF_8)
                    start = i + 1
                }
            }
            if (fields.size < 3) return null
            return ArtworkRequest(id, fields[0], fields[1], fields[2])
        }

        private fun decodeBatch(b: ByteArray): HealthBatch? {
            if (b.size < HEALTH_BATCH_HEADER) return null
            val r = read(b)
            val epoch = r.getU32()
            val count = r.get().toInt() and 0xFF
            if (r.remaining() < count * HEALTH_RECORD_SIZE) return null
            val records = List(count) {
                HealthRecord(
                    id = r.getU32(),
                    type = r.get().toInt() and 0xFF,
                    startEpochSeconds = r.getU32(),
                    durationSeconds = r.short.toInt() and 0xFFFF,
                    value = r.float,
                )
            }
            return HealthBatch(epoch, records)
        }
    }
}

/** One health reading recorded on the watch. */
data class HealthRecord(
    val id: Long,
    val type: Int,
    val startEpochSeconds: Long,
    val durationSeconds: Int,
    val value: Float,
) {
    companion object {
        const val HEART_RATE = 1 // beats per minute, instantaneous
        const val STEPS = 2 // count over the interval
        const val DISTANCE = 3 // meters over the interval
    }
}
