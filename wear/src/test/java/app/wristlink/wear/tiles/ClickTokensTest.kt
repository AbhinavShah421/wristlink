package app.wristlink.wear.tiles

import app.wristlink.wear.ble.BatteryService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClickTokensTest {
    @Test
    fun eachTapRunsOnce() {
        val clicks = ClickTokens()
        val next = clicks.id("next")
        assertEquals("next", clicks.consume(next))
        assertNull(clicks.consume(next)) // replayed request with the same id
        assertEquals("toggle", clicks.consume(clicks.id("toggle")))
        assertNull(clicks.consume("")) // a refresh, not a tap
        assertNull(clicks.consume("open"))
    }

    @Test
    fun parsesBatteryLevel() {
        assertEquals(87, BatteryService.parseLevel(byteArrayOf(87)))
        assertEquals(100, BatteryService.parseLevel(byteArrayOf(100)))
        assertNull(BatteryService.parseLevel(byteArrayOf(-56))) // 200: out of range
        assertNull(BatteryService.parseLevel(byteArrayOf()))
    }
}
