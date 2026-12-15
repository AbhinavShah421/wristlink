package app.wristlink.wear.contacts

import android.content.Context
import android.util.Log
import androidx.core.util.AtomicFile
import app.wristlink.wear.companion.BlobReceiver
import app.wristlink.wear.data.LinkStore
import java.io.File

/**
 * Contacts copied from the iPhone. A transfer (begin / chunks / end) is verified with its
 * CRC-32 before it replaces the stored copy atomically. Call from one thread (the link's).
 */
class ContactsRepository(context: Context, private val store: LinkStore) {
    private val file = AtomicFile(File(context.filesDir, "contacts.bin"))
    private val receiver = BlobReceiver(MAX_BYTES)

    /** CRC-32 of the stored contacts; 0 when there are none. */
    var crc: Long = 0
        private set

    fun load() {
        val bytes = runCatching { file.readFully() }.getOrNull() ?: return
        crc = BlobReceiver.crc32(bytes)
        store.setContacts(ContactsCodec.parse(bytes))
    }

    fun begin(syncId: Long, totalBytes: Long) = receiver.begin(syncId, totalBytes)

    fun chunk(syncId: Long, offset: Long, data: ByteArray) = receiver.chunk(syncId, offset, data)

    /** Returns true if the transfer was complete and intact and has been saved. */
    fun end(syncId: Long, expectedCrc: Long): Boolean {
        val buf = receiver.end(syncId, expectedCrc)
        if (buf == null) {
            Log.w(TAG, "contacts transfer $syncId was incomplete or corrupt")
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

    private companion object {
        const val TAG = "Contacts"
        const val MAX_BYTES = 2 * 1024 * 1024
    }
}
