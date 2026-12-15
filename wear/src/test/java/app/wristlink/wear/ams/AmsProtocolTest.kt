package app.wristlink.wear.ams

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmsProtocolTest {

    private fun update(entity: Int, attr: Int, value: String, flags: Int = 0) =
        byteArrayOf(entity.toByte(), attr.toByte(), flags.toByte()) + value.toByteArray(Charsets.UTF_8)

    @Test
    fun parsesEntityUpdate() {
        val u = EntityUpdate.parse(update(Ams.ENTITY_TRACK, Ams.TRACK_TITLE, "Clair de Lune", Ams.FLAG_TRUNCATED))!!
        assertEquals(Ams.ENTITY_TRACK, u.entityId)
        assertEquals(Ams.TRACK_TITLE, u.attributeId)
        assertEquals("Clair de Lune", u.value)
        assertTrue(u.isTruncated)
    }

    @Test
    fun parsesEmptyValueAndRejectsShortPacket() {
        assertEquals("", EntityUpdate.parse(update(Ams.ENTITY_PLAYER, Ams.PLAYER_NAME, ""))!!.value)
        assertNull(EntityUpdate.parse(byteArrayOf(0, 0)))
    }

    @Test
    fun buildsRegistrationsAndCommands() {
        assertArrayEquals(byteArrayOf(0, 0, 1, 2), AmsCommands.REGISTRATIONS[0])
        assertArrayEquals(byteArrayOf(1, 2, 3), AmsCommands.REGISTRATIONS[1])
        assertArrayEquals(byteArrayOf(2, 0, 1, 2, 3), AmsCommands.REGISTRATIONS[2])
        assertArrayEquals(byteArrayOf(3), AmsCommands.remoteCommand(Ams.CMD_NEXT_TRACK))
        assertArrayEquals(byteArrayOf(2, 2), AmsCommands.selectAttribute(Ams.ENTITY_TRACK, Ams.TRACK_TITLE))
        assertEquals(setOf(0, 1, 2, 5), AmsCommands.parseSupportedCommands(byteArrayOf(0, 1, 2, 5)))
    }

    @Test
    fun appliesUpdatesToMediaState() {
        var s = MediaState()
        assertFalse(s.hasPlayer)
        val now = 1_000_000L
        fun apply(entity: Int, attr: Int, value: String) {
            s = s.apply(EntityUpdate.parse(update(entity, attr, value))!!, now)
        }
        apply(Ams.ENTITY_PLAYER, Ams.PLAYER_NAME, "Music")
        apply(Ams.ENTITY_PLAYER, Ams.PLAYER_PLAYBACK_INFO, "1,1.0,30.5")
        apply(Ams.ENTITY_PLAYER, Ams.PLAYER_VOLUME, "0.375")
        apply(Ams.ENTITY_TRACK, Ams.TRACK_TITLE, "Song")
        apply(Ams.ENTITY_TRACK, Ams.TRACK_ARTIST, "Artist")
        apply(Ams.ENTITY_TRACK, Ams.TRACK_DURATION, "200.25")
        apply(Ams.ENTITY_QUEUE, Ams.QUEUE_SHUFFLE_MODE, "2")

        assertTrue(s.hasPlayer)
        assertTrue(s.isPlaying)
        assertEquals(0.375f, s.volume!!, 0.0001f)
        assertEquals("Song", s.title)
        assertEquals("Artist", s.artist)
        assertEquals(200.25f, s.durationSeconds!!, 0.0001f)
        assertEquals(Ams.SHUFFLE_ALL, s.shuffleMode)
        assertEquals(30.5f, s.positionAt(now), 0.0001f)
        assertEquals(40.5f, s.positionAt(now + 10_000), 0.0001f) // extrapolated while playing
        assertEquals(200.25f, s.positionAt(now + 1_000_000), 0.0001f) // clamped to duration
    }

    @Test
    fun pausedPositionDoesNotAdvance() {
        val s = MediaState().apply(
            EntityUpdate.parse(update(Ams.ENTITY_PLAYER, Ams.PLAYER_PLAYBACK_INFO, "0,0.0,12.0"))!!, 0L,
        )
        assertFalse(s.isPlaying)
        assertEquals(12f, s.positionAt(60_000), 0.0001f)
    }

    @Test
    fun ignoresMalformedNumbers() {
        val s = MediaState(volume = 0.5f).apply(
            EntityUpdate.parse(update(Ams.ENTITY_PLAYER, Ams.PLAYER_VOLUME, "loud"))!!, 0L,
        )
        assertNull(s.volume)
    }
}
