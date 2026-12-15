package app.wristlink.wear.ams

/** One notification from the Entity Update characteristic. */
data class EntityUpdate(
    val entityId: Int,
    val attributeId: Int,
    val flags: Int,
    val value: String,
) {
    /** iOS cut the value to fit the packet; read the full value via Entity Attribute. */
    val isTruncated get() = flags and Ams.FLAG_TRUNCATED != 0

    companion object {
        fun parse(bytes: ByteArray): EntityUpdate? {
            if (bytes.size < 3) return null
            return EntityUpdate(
                entityId = bytes[0].toInt() and 0xFF,
                attributeId = bytes[1].toInt() and 0xFF,
                flags = bytes[2].toInt() and 0xFF,
                value = String(bytes, 3, bytes.size - 3, Charsets.UTF_8),
            )
        }
    }
}

object AmsCommands {
    /** Entity Update registrations written once after subscribing, one write per entity. */
    val REGISTRATIONS: List<ByteArray> = listOf(
        register(Ams.ENTITY_PLAYER, Ams.PLAYER_NAME, Ams.PLAYER_PLAYBACK_INFO, Ams.PLAYER_VOLUME),
        register(Ams.ENTITY_QUEUE, Ams.QUEUE_SHUFFLE_MODE, Ams.QUEUE_REPEAT_MODE),
        register(Ams.ENTITY_TRACK, Ams.TRACK_ARTIST, Ams.TRACK_ALBUM, Ams.TRACK_TITLE, Ams.TRACK_DURATION),
    )

    fun register(entityId: Int, vararg attributeIds: Int): ByteArray =
        ByteArray(1 + attributeIds.size) { i -> (if (i == 0) entityId else attributeIds[i - 1]).toByte() }

    fun remoteCommand(commandId: Int): ByteArray = byteArrayOf(commandId.toByte())

    /** Selects the attribute that the next read of Entity Attribute returns in full. */
    fun selectAttribute(entityId: Int, attributeId: Int): ByteArray =
        byteArrayOf(entityId.toByte(), attributeId.toByte())

    /** The Remote Command characteristic notifies the list of commands the current app supports. */
    fun parseSupportedCommands(bytes: ByteArray): Set<Int> = bytes.map { it.toInt() and 0xFF }.toSet()
}

/** What the iPhone is playing, as reported by AMS. */
data class MediaState(
    val playerName: String = "",
    val playbackState: Int = Ams.STATE_PAUSED,
    val playbackRate: Float = 0f,
    /** Elapsed seconds at [elapsedAtMillis]; iOS only reports it when playback changes. */
    val elapsedSeconds: Float = 0f,
    val elapsedAtMillis: Long = 0L,
    val volume: Float? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationSeconds: Float? = null,
    val shuffleMode: Int = Ams.SHUFFLE_OFF,
    val repeatMode: Int = Ams.REPEAT_OFF,
    val supportedCommands: Set<Int> = emptySet(),
) {
    /** True when some app on the iPhone currently owns media playback. */
    val hasPlayer get() = playerName.isNotBlank()
    val isPlaying get() = playbackState == Ams.STATE_PLAYING

    fun supports(command: Int) = command in supportedCommands

    /** Current position, extrapolated from the last report. */
    fun positionAt(nowMillis: Long): Float {
        val p = elapsedSeconds + playbackRate * (nowMillis - elapsedAtMillis) / 1000f
        val d = durationSeconds
        return if (d != null && d > 0) p.coerceIn(0f, d) else p.coerceAtLeast(0f)
    }

    /** The current value of a text attribute, or null for non-text attributes. */
    fun text(entityId: Int, attributeId: Int): String? = when (entityId) {
        Ams.ENTITY_PLAYER -> if (attributeId == Ams.PLAYER_NAME) playerName else null
        Ams.ENTITY_TRACK -> when (attributeId) {
            Ams.TRACK_ARTIST -> artist
            Ams.TRACK_ALBUM -> album
            Ams.TRACK_TITLE -> title
            else -> null
        }
        else -> null
    }

    fun apply(u: EntityUpdate, nowMillis: Long): MediaState = when (u.entityId) {
        Ams.ENTITY_PLAYER -> when (u.attributeId) {
            Ams.PLAYER_NAME -> copy(playerName = u.value)
            Ams.PLAYER_PLAYBACK_INFO -> {
                val parts = u.value.split(',')
                copy(
                    playbackState = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: playbackState,
                    playbackRate = parts.getOrNull(1)?.trim()?.toFloatOrNull() ?: 0f,
                    elapsedSeconds = parts.getOrNull(2)?.trim()?.toFloatOrNull() ?: 0f,
                    elapsedAtMillis = nowMillis,
                )
            }
            Ams.PLAYER_VOLUME -> copy(volume = u.value.trim().toFloatOrNull()?.coerceIn(0f, 1f))
            else -> this
        }
        Ams.ENTITY_QUEUE -> when (u.attributeId) {
            Ams.QUEUE_SHUFFLE_MODE -> copy(shuffleMode = u.value.trim().toIntOrNull() ?: shuffleMode)
            Ams.QUEUE_REPEAT_MODE -> copy(repeatMode = u.value.trim().toIntOrNull() ?: repeatMode)
            else -> this
        }
        Ams.ENTITY_TRACK -> when (u.attributeId) {
            Ams.TRACK_ARTIST -> copy(artist = u.value)
            Ams.TRACK_ALBUM -> copy(album = u.value)
            Ams.TRACK_TITLE -> copy(title = u.value)
            Ams.TRACK_DURATION -> copy(durationSeconds = u.value.trim().toFloatOrNull())
            else -> this
        }
        else -> this
    }
}
