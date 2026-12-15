package app.wristlink.wear.ams

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkTest {
    private val playing = MediaState(playerName = "Music", title = "Song", artist = "Band", album = "Record")

    @Test
    fun tracksOnOneAlbumShareAKey() {
        assertEquals("band|record", playing.artworkKey())
        assertEquals(playing.artworkKey(), playing.copy(title = "Other song").artworkKey())
        assertEquals("band|title:song", playing.copy(album = "").artworkKey())
        assertNull(playing.copy(playerName = "").artworkKey())
        assertNull(playing.copy(title = "", artist = "").artworkKey())
    }

    @Test
    fun cacheDropsLeastRecentlyUsed() {
        val cache = ArtworkCache(2)
        cache["a"] = byteArrayOf(1)
        cache["b"] = byteArrayOf()
        cache["a"] // touch a
        cache["c"] = byteArrayOf(3)
        assertTrue("a" in cache)
        assertFalse("b" in cache)
        assertEquals(0, ArtworkCache(1).apply { this["x"] = byteArrayOf() }["x"]!!.size)
    }
}
