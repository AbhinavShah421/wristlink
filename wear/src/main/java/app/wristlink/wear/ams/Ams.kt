package app.wristlink.wear.ams

import java.util.UUID

/**
 * Constants from Apple's public "Apple Media Service (AMS)" specification.
 *
 * Like ANCS, AMS is a GATT service every iPhone exposes to bonded accessories. It reports what the
 * iPhone's current media app is playing and accepts remote commands (play, pause, skip, volume).
 */
object Ams {
    val SERVICE: UUID = UUID.fromString("89D3502B-0F36-433A-8EF4-C502AD55F8DC")
    val REMOTE_COMMAND: UUID = UUID.fromString("9B3C81D8-57B1-4A8A-B8DF-0E56F7CA51C2")
    val ENTITY_UPDATE: UUID = UUID.fromString("2F7CABCE-808D-411F-9A0C-BB92BA96C102")
    val ENTITY_ATTRIBUTE: UUID = UUID.fromString("C6B2F38C-23AB-46D8-A6AB-A3A870BBD5D7")

    // RemoteCommandID
    const val CMD_PLAY = 0
    const val CMD_PAUSE = 1
    const val CMD_TOGGLE_PLAY_PAUSE = 2
    const val CMD_NEXT_TRACK = 3
    const val CMD_PREVIOUS_TRACK = 4
    const val CMD_VOLUME_UP = 5
    const val CMD_VOLUME_DOWN = 6
    const val CMD_ADVANCE_REPEAT_MODE = 7
    const val CMD_ADVANCE_SHUFFLE_MODE = 8
    const val CMD_SKIP_FORWARD = 9
    const val CMD_SKIP_BACKWARD = 10
    const val CMD_LIKE_TRACK = 11
    const val CMD_DISLIKE_TRACK = 12
    const val CMD_BOOKMARK_TRACK = 13

    // EntityID
    const val ENTITY_PLAYER = 0
    const val ENTITY_QUEUE = 1
    const val ENTITY_TRACK = 2

    // EntityUpdateFlags
    const val FLAG_TRUNCATED = 1 shl 0

    // Player attributes
    const val PLAYER_NAME = 0
    const val PLAYER_PLAYBACK_INFO = 1 // "PlaybackState,PlaybackRate,ElapsedTime"
    const val PLAYER_VOLUME = 2 // "0.0" … "1.0"

    // Queue attributes
    const val QUEUE_INDEX = 0
    const val QUEUE_COUNT = 1
    const val QUEUE_SHUFFLE_MODE = 2
    const val QUEUE_REPEAT_MODE = 3

    // Track attributes
    const val TRACK_ARTIST = 0
    const val TRACK_ALBUM = 1
    const val TRACK_TITLE = 2
    const val TRACK_DURATION = 3 // seconds, as a decimal string

    // PlaybackState
    const val STATE_PAUSED = 0
    const val STATE_PLAYING = 1
    const val STATE_REWINDING = 2
    const val STATE_FAST_FORWARDING = 3

    // ShuffleMode
    const val SHUFFLE_OFF = 0
    const val SHUFFLE_ONE = 1
    const val SHUFFLE_ALL = 2

    // RepeatMode
    const val REPEAT_OFF = 0
    const val REPEAT_ONE = 1
    const val REPEAT_ALL = 2

    // Error codes (ATT error status)
    const val ERROR_INVALID_STATE = 0xA0
    const val ERROR_INVALID_COMMAND = 0xA1
    const val ERROR_ABSENT_ATTRIBUTE = 0xA2
}
