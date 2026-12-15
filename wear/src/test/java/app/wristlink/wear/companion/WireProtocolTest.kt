package app.wristlink.wear.companion

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        ).forEach { assertEquals(it, WireMessage.decode(it.encode())) }
    }

    @Test
    fun encodesWatchStatusBytes() {
        assertArrayEquals(byteArrayOf(0x21, 100, 0), WireMessage.WatchStatus(140, false).encode())
    }

    @Test
    fun ignoresUnknownEmptyAndShortMessages() {
        assertNull(WireMessage.decode(byteArrayOf()))
        assertNull(WireMessage.decode(byteArrayOf(0x7F, 1, 2)))
        assertNull(WireMessage.decode(byteArrayOf(0x21, 50)))
    }
}
