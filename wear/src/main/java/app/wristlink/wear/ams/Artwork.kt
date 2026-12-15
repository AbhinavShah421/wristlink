package app.wristlink.wear.ams

/**
 * Identifies the cover art for what is playing. Tracks on the same album share a key (and so one
 * download); without an album the title is used instead. Null when there is nothing to look up.
 */
fun MediaState.artworkKey(): String? {
    if (!hasPlayer || (title.isBlank() && artist.isBlank())) return null
    val second = album.ifBlank { "title:$title" }
    return "${artist.trim().lowercase()}|${second.trim().lowercase()}"
}

/** Cover art for one [key]. */
class TrackArtwork(val key: String, val jpeg: ByteArray)

/**
 * Recently fetched artwork, least recently used dropped first. An empty array records that the
 * iPhone found nothing, so we do not ask again for the same album.
 */
class ArtworkCache(private val capacity: Int) {
    private val map = object : LinkedHashMap<String, ByteArray>(capacity, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?) = size > capacity
    }

    operator fun get(key: String): ByteArray? = map[key]
    operator fun set(key: String, jpeg: ByteArray) {
        map[key] = jpeg
    }

    operator fun contains(key: String) = key in map
    fun clear() = map.clear()
}
