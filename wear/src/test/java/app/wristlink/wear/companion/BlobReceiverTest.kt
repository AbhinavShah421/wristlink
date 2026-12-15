package app.wristlink.wear.companion

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BlobReceiverTest {
    private val blob = ByteArray(1000) { (it * 7).toByte() }

    private fun sendAll(r: BlobReceiver, id: Long = 5, chunk: Int = 182, skip: Int = -1): ByteArray? {
        r.begin(id, blob.size.toLong())
        blob.toList().chunked(chunk).forEachIndexed { i, part ->
            if (i != skip) r.chunk(id, (i * chunk).toLong(), part.toByteArray())
        }
        return r.end(id, BlobReceiver.crc32(blob))
    }

    @Test
    fun reassemblesAVerifiedBlob() {
        assertArrayEquals(blob, sendAll(BlobReceiver(4096)))
    }

    @Test
    fun rejectsMissingChunkWrongIdAndOversize() {
        assertNull(sendAll(BlobReceiver(4096), skip = 2)) // CRC catches the gap
        val r = BlobReceiver(4096)
        r.begin(1, 10)
        r.chunk(2, 0, ByteArray(10))
        assertNull(r.end(1, 0))
        assertNull(sendAll(BlobReceiver(100))) // larger than allowed
    }

    @Test
    fun emptyBlobIsValid() {
        val r = BlobReceiver(10)
        r.begin(9, 0)
        assertEquals(0, r.end(9, 0)!!.size)
        assertEquals(0xCBF43926L, BlobReceiver.crc32("123456789".toByteArray()))
    }
}
