package app.wristlink.wear.ancs

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class AncsProtocolTest {

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    private fun attr(out: ByteArrayOutputStream, id: Int, value: String) {
        val b = value.toByteArray(Charsets.UTF_8)
        out.write(id)
        out.write(b.size and 0xFF)
        out.write(b.size shr 8)
        out.write(b)
    }

    @Test
    fun parsesNotificationSourceEvent() {
        val ev = NotificationEvent.parse(bytes(0x00, 0x1C, 0x04, 0x02, 0x78, 0x56, 0x34, 0xF2))!!
        assertEquals(Ancs.EVENT_ADDED, ev.eventId)
        assertEquals(Ancs.CATEGORY_SOCIAL, ev.category)
        assertEquals(2, ev.categoryCount)
        assertEquals(0xF2345678L, ev.uid) // unsigned
        assertTrue(ev.isPreExisting)
        assertTrue(ev.flags and Ancs.FLAG_POSITIVE_ACTION != 0)
        assertTrue(ev.flags and Ancs.FLAG_NEGATIVE_ACTION != 0)
    }

    @Test
    fun rejectsShortNotificationSourcePacket() {
        assertNull(NotificationEvent.parse(bytes(0, 0, 0)))
    }

    @Test
    fun buildsGetNotificationAttributesCommand() {
        val cmd = AncsCommands.getNotificationAttributes(0x01020304L)
        val expected = bytes(
            0x00, 0x04, 0x03, 0x02, 0x01, // command, uid LE
            0x00, // app identifier
            0x01, 64, 0, // title, max 64
            0x02, 64, 0, // subtitle, max 64
            0x03, 0x00, 0x02, // message, max 512
            0x05, 0x06, 0x07, // date, positive label, negative label
        )
        assertArrayEquals(expected, cmd)
        assertTrue("command must fit in a default-MTU write", cmd.size <= 20)
    }

    @Test
    fun buildsAppAttributesAndActionCommands() {
        assertArrayEquals(
            bytes(0x01, 'a'.code, 'b'.code, 0x00, 0x00),
            AncsCommands.getAppAttributes("ab"),
        )
        assertArrayEquals(
            bytes(0x02, 0xFF, 0xFF, 0xFF, 0xFF, 0x01),
            AncsCommands.performNotificationAction(0xFFFFFFFFL, Ancs.ACTION_NEGATIVE),
        )
    }

    @Test
    fun reassemblesNotificationAttributesSplitAcrossPackets() {
        val out = ByteArrayOutputStream()
        out.write(Ancs.CMD_GET_NOTIFICATION_ATTRIBUTES)
        out.write(bytes(0x2A, 0, 0, 0))
        attr(out, Ancs.ATTR_APP_IDENTIFIER, "com.apple.MobileSMS")
        attr(out, Ancs.ATTR_TITLE, "Alice")
        attr(out, Ancs.ATTR_SUBTITLE, "")
        attr(out, Ancs.ATTR_MESSAGE, "Lunch at 1? 🍜")
        attr(out, Ancs.ATTR_DATE, "20261215T123000")
        attr(out, Ancs.ATTR_POSITIVE_ACTION_LABEL, "")
        attr(out, Ancs.ATTR_NEGATIVE_ACTION_LABEL, "Clear")
        val full = out.toByteArray()

        val asm = DataSourceAssembler()
        asm.expect(Ancs.CMD_GET_NOTIFICATION_ATTRIBUTES, AncsCommands.NOTIFICATION_ATTRIBUTES.size)
        var result: AncsResponse? = null
        full.toList().chunked(7).forEach { chunk ->
            assertNull("must not complete early", result)
            result = asm.feed(chunk.toByteArray())
        }
        val r = result as AncsResponse.NotificationAttributes
        assertEquals(42L, r.uid)
        assertEquals("com.apple.MobileSMS", r.attributes[Ancs.ATTR_APP_IDENTIFIER])
        assertEquals("Alice", r.attributes[Ancs.ATTR_TITLE])
        assertEquals("Lunch at 1? 🍜", r.attributes[Ancs.ATTR_MESSAGE])
        assertEquals("Clear", r.attributes[Ancs.ATTR_NEGATIVE_ACTION_LABEL])

        // After completing, stray packets are ignored until the next expect().
        assertNull(asm.feed(full))
    }

    @Test
    fun parsesAppAttributes() {
        val out = ByteArrayOutputStream()
        out.write(Ancs.CMD_GET_APP_ATTRIBUTES)
        out.write("com.whatsapp".toByteArray())
        out.write(0)
        attr(out, Ancs.APP_ATTR_DISPLAY_NAME, "WhatsApp")
        val r = DataSourceAssembler.parse(out.toByteArray(), Ancs.CMD_GET_APP_ATTRIBUTES, 1)
            as AncsResponse.AppAttributes
        assertEquals("com.whatsapp", r.appIdentifier)
        assertEquals("WhatsApp", r.attributes[Ancs.APP_ATTR_DISPLAY_NAME])
    }

    @Test
    fun dropsResponseForADifferentCommand() {
        val asm = DataSourceAssembler()
        asm.expect(Ancs.CMD_GET_APP_ATTRIBUTES, 1)
        assertNull(asm.feed(bytes(Ancs.CMD_GET_NOTIFICATION_ATTRIBUTES, 1, 0, 0, 0)))
    }
}
