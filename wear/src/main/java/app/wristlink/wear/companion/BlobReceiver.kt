package app.wristlink.wear.companion

import java.util.zip.CRC32

/**
 * Reassembles a file the iPhone sends as begin / chunks / end (contacts, artwork). The result is
 * accepted only if every byte arrived and the CRC-32 matches. Not thread-safe; use from one thread.
 */
class BlobReceiver(private val maxBytes: Int) {
    private var buffer: ByteArray? = null
    private var id = -1L

    fun begin(transferId: Long, totalBytes: Long) {
        id = transferId
        buffer = if (totalBytes in 0..maxBytes.toLong()) ByteArray(totalBytes.toInt()) else null
    }

    fun chunk(transferId: Long, offset: Long, data: ByteArray) {
        val buf = buffer ?: return
        if (transferId != id || offset < 0 || offset + data.size > buf.size) {
            buffer = null // out of order or corrupt; the sender will retry
            return
        }
        data.copyInto(buf, offset.toInt())
    }

    /** The complete, verified bytes, or null if the transfer failed. */
    fun end(transferId: Long, crc32: Long): ByteArray? {
        val buf = buffer ?: return null
        buffer = null
        if (transferId != id || crc32(buf) != crc32) return null
        return buf
    }

    companion object {
        fun crc32(bytes: ByteArray): Long = CRC32().apply { update(bytes) }.value
    }
}
