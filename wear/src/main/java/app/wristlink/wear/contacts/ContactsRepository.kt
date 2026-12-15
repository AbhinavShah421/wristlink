package app.wristlink.wear.contacts

import android.content.Context
import android.util.Log
import androidx.core.util.AtomicFile
import app.wristlink.wear.data.LinkStore
import java.io.File
import java.util.zip.CRC32

/**
 * Contacts copied from the iPhone. Receives a transfer (begin / chunks / end), verifies its
 * CRC-32, then replaces the stored copy atomically. Call from one thread (the link's).
 */
class ContactsRepository(context: Context, private val store: LinkStore) {
    private val file = AtomicFile(File(context.filesDir, "contacts.bin"))

    /** CRC-32 of the stored contacts; 0 when there are none. */
    var crc: Long = 0
        private set

    private var incoming: ByteArray? = null
    private var incomingId = -1L

    fun load() {
        val bytes = runCatching { file.readFully() }.getOrNull() ?: return
        crc = crc32(bytes)
        store.setContacts(ContactsCodec.parse(bytes))
    }

    fun begin(syncId: Long, totalBytes: Long) {
        incoming = if (totalBytes in 0..MAX_BYTES) ByteArray(totalBytes.toInt()) else null
        incomingId = syncId
    }

    fun chunk(syncId: Long, offset: Long, data: ByteArray) {
        val buf = incoming ?: return
        if (syncId != incomingId || offset < 0 || offset + data.size > buf.size) {
            incoming = null // out of order or corrupt; the phone will resend
            return
        }
        data.copyInto(buf, offset.toInt())
    }

    /** Returns true if the transfer was complete and intact and has been saved. */
    fun end(syncId: Long, expectedCrc: Long): Boolean {
        val buf = incoming ?: return false
        incoming = null
        if (syncId != incomingId || crc32(buf) != expectedCrc) {
            Log.w(TAG, "contacts transfer $syncId failed its checksum")
            return false
        }
        val out = file.startWrite()
        try {
            out.write(buf)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            Log.w(TAG, "could not save contacts", e)
            return false
        }
        crc = expectedCrc
        store.setContacts(ContactsCodec.parse(buf))
        return true
    }

    fun clear() {
        file.delete()
        crc = 0
        store.setContacts(emptyList())
    }

    private fun crc32(bytes: ByteArray) = CRC32().apply { update(bytes) }.value

    private companion object {
        const val TAG = "Contacts"
        const val MAX_BYTES = 2L * 1024 * 1024
    }
}
