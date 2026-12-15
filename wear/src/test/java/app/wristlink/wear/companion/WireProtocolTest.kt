package app.wristlink.wear.companion

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WireProtocolTest {
    @Test
    fun roundTripsEveryMessage() {
        listOf(
            WireMessage.FindDeviceStart,
            WireMessage.FindDeviceStop,
            WireMessage.StatusRequest,
            WireMessage.WatchStatus(87, charging = true),
            WireMessage.WatchStatus(0, charging = false),
            WireMessage.HealthSyncRequest(0xFFFFFFFEL),
            WireMessage.HealthSyncDone(1234, more = true),
            WireMessage.HealthAck(99),
            WireMessage.HealthDataAvailable,
            WireMessage.HealthBatch(0xCAFEBABEL, emptyList()),
            WireMessage.ContactsBegin(42, 100_000),
            WireMessage.ContactsChunk(42, 180, byteArrayOf(1, 2, 3)),
            WireMessage.ContactsChunk(42, 0, byteArrayOf()),
            WireMessage.ContactsEnd(42, 0xFFFFFFFFL),
            WireMessage.ContactsState(0),
            WireMessage.CameraState(open = true),
            WireMessage.CameraShutter(3),
            WireMessage.CameraResult(ok = false),
            WireMessage.CameraSwitch,
            WireMessage.ArtworkRequest(7, "Clair de Lune", "Debussy", ""),
            WireMessage.ArtworkRequest(8, "", "", ""),
            WireMessage.ArtworkBegin(7, 9_000),
            WireMessage.ArtworkChunk(7, 360, byteArrayOf(-1, -40)),
            WireMessage.ArtworkEnd(7, 123),
            WireMessage.HealthBatch(
                7,
                listOf(
                    HealthRecord(1, HealthRecord.HEART_RATE, 1_781_000_000, 0, 72f),
                    HealthRecord(2, HealthRecord.STEPS, 1_781_000_060, 60, 103f),
                    HealthRecord(3, HealthRecord.DISTANCE, 1_781_000_060, 65_535, 81.5f),
                ),
            ),
        ).forEach { assertEquals(it, WireMessage.decode(it.encode())) }
    }

    @Test
    fun encodesWatchStatusBytes() {
        assertArrayEquals(byteArrayOf(0x21, 100, 0), WireMessage.WatchStatus(140, false).encode())
    }

    @Test
    fun encodesHealthBatchLittleEndian() {
        val bytes = WireMessage.HealthBatch(
            0x04030201L, listOf(HealthRecord(0x0A, HealthRecord.STEPS, 0x11223344L, 300, 1f)),
        ).encode()
        assertArrayEquals(
            byteArrayOf(
                0x31, 0x01, 0x02, 0x03, 0x04, 0x01, // type, epoch, count
                0x0A, 0x00, 0x00, 0x00, 0x02, // id, record type
                0x44, 0x33, 0x22, 0x11, // start
                0x2C, 0x01, // duration 300
                0x00, 0x00, 0x80.toByte(), 0x3F, // 1.0f
            ),
            bytes,
        )
    }

    @Test
    fun encodesContactsChunk() {
        assertArrayEquals(
            byteArrayOf(0x41, 0x2A, 0, 0, 0, 0x10, 0, 0, 0, 0x61, 0x62),
            WireMessage.ContactsChunk(42, 16, "ab".toByteArray()).encode(),
        )
    }

    @Test
    fun encodesArtworkRequest() {
        assertArrayEquals(
            byteArrayOf(0x60, 7, 0, 0, 0) + "Song".toByteArray() + 0 + "Artist".toByteArray() + 0 + 0,
            WireMessage.ArtworkRequest(7, "Song", "Artist", "").encode(),
        )
    }

    @Test
    fun artworkRequestFitsThePacket() {
        val long = "Ω".repeat(200) // 2 bytes each in UTF-8
        val r = WireMessage.artworkRequest(1, long, long, long, maxPayload = 182)
        assertTrue(r.encode().size <= 182)
        assertEquals(58, r.title.toByteArray().size) // (182 - 8) / 3 = 58, whole characters only
        assertEquals("ab", WireMessage.truncateUtf8("abc", 2))
        assertEquals("a", WireMessage.truncateUtf8("a😀", 4)) // never splits a 4-byte emoji
    }

    @Test
    fun fitsRecordsToPacketSize() {
        assertEquals(1, WireMessage.recordsPerPacket(20)) // default MTU 23
        assertEquals(11, WireMessage.recordsPerPacket(182)) // MTU 185
        assertEquals(255, WireMessage.recordsPerPacket(10_000))
    }

    @Test
    fun rejectsTruncatedHealthBatch() {
        val full = WireMessage.HealthBatch(1, listOf(HealthRecord(1, 1, 1, 0, 60f))).encode()
        assertNull(WireMessage.decode(full.copyOf(full.size - 1)))
    }

    @Test
    fun ignoresUnknownEmptyAndShortMessages() {
        assertNull(WireMessage.decode(byteArrayOf()))
        assertNull(WireMessage.decode(byteArrayOf(0x7F, 1, 2)))
        assertNull(WireMessage.decode(byteArrayOf(0x21, 50)))
    }
}
