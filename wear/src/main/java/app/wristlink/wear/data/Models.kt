package app.wristlink.wear.data

import app.wristlink.wear.ams.MediaState
import app.wristlink.wear.ams.TrackArtwork
import app.wristlink.wear.ancs.Ancs
import app.wristlink.wear.contacts.Contact
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** An iPhone notification mirrored to the watch. */
data class IphoneNotification(
    val uid: Long,
    val appId: String,
    val appName: String,
    val category: Int,
    val title: String,
    val subtitle: String,
    val message: String,
    val timestampMillis: Long?,
    val positiveLabel: String?,
    val negativeLabel: String?,
    val flags: Int,
) {
    val isIncomingCall get() = category == Ancs.CATEGORY_INCOMING_CALL
    val hasPositiveAction get() = flags and Ancs.FLAG_POSITIVE_ACTION != 0
    val hasNegativeAction get() = flags and Ancs.FLAG_NEGATIVE_ACTION != 0
    val displayTitle get() = title.ifBlank { appName }
    val body get() = listOf(subtitle, message).filter { it.isNotBlank() }.joinToString("\n")

    companion object {
        private val ANCS_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

        /** ANCS dates look like "20261215T123000" in the iPhone's local time. */
        fun parseAncsDate(s: String?): Long? {
            if (s.isNullOrBlank()) return null
            return runCatching {
                LocalDateTime.parse(s, ANCS_DATE).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrNull()
        }
    }
}

/** Outcome of the last remote shutter press. */
data class PhotoResult(val ok: Boolean, val atMillis: Long)

sealed interface LinkState {
    data object Stopped : LinkState
    data object BluetoothOff : LinkState

    /** Advertising and waiting for an iPhone to pair from its Bluetooth settings. */
    data object WaitingForIphone : LinkState
    data class Reconnecting(val name: String) : LinkState
    data class Connecting(val name: String) : LinkState
    data class Pairing(val name: String) : LinkState
    data class Connected(val name: String) : LinkState

    fun describe(): String = when (this) {
        Stopped -> "Stopped"
        BluetoothOff -> "Bluetooth is off"
        WaitingForIphone -> "Waiting for iPhone"
        is Reconnecting -> "Waiting for $name"
        is Connecting -> "Connecting to $name…"
        is Pairing -> "Confirm pairing on both devices"
        is Connected -> "Connected to $name"
    }
}

/** In-memory state shared by the service, the BLE link and the UI: connection, notifications, media. */
class LinkStore {
    private val _state = MutableStateFlow<LinkState>(LinkState.Stopped)
    val state: StateFlow<LinkState> = _state.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _notifications = MutableStateFlow<List<IphoneNotification>>(emptyList())
    val notifications: StateFlow<List<IphoneNotification>> = _notifications.asStateFlow()

    private val _media = MutableStateFlow<MediaState?>(null)

    /** Null when the iPhone is disconnected or does not offer AMS. */
    val media: StateFlow<MediaState?> = _media.asStateFlow()

    fun setMedia(media: MediaState?) {
        _media.value = media
    }

    fun updateMedia(transform: (MediaState) -> MediaState) = _media.update { it?.let(transform) }

    private val _artwork = MutableStateFlow<TrackArtwork?>(null)

    /** Cover art for what is playing, sent by the Wristlink iPhone app; null if none. */
    val artwork: StateFlow<TrackArtwork?> = _artwork.asStateFlow()

    fun setArtwork(artwork: TrackArtwork?) {
        _artwork.value = artwork
    }

    private val _iphoneBattery = MutableStateFlow<Int?>(null)

    /** The iPhone's battery percentage while connected; null if unknown. */
    val iphoneBattery: StateFlow<Int?> = _iphoneBattery.asStateFlow()

    fun setIphoneBattery(percent: Int?) {
        _iphoneBattery.value = percent
    }

    private val _companionConnected = MutableStateFlow(false)

    /** True while the Wristlink iPhone app is connected. */
    val companionConnected: StateFlow<Boolean> = _companionConnected.asStateFlow()

    private val _findingIphone = MutableStateFlow(false)
    val findingIphone: StateFlow<Boolean> = _findingIphone.asStateFlow()

    private val _watchRinging = MutableStateFlow(false)
    val watchRinging: StateFlow<Boolean> = _watchRinging.asStateFlow()

    private val _contacts = MutableStateFlow<List<Contact>>(emptyList())
    val contacts: StateFlow<List<Contact>> = _contacts.asStateFlow()

    fun setContacts(contacts: List<Contact>) {
        _contacts.value = contacts
    }

    private val _cameraOpen = MutableStateFlow(false)

    /** True while the iPhone app's Camera remote screen is open. */
    val cameraOpen: StateFlow<Boolean> = _cameraOpen.asStateFlow()

    private val _photoResult = MutableStateFlow<PhotoResult?>(null)
    val photoResult: StateFlow<PhotoResult?> = _photoResult.asStateFlow()

    fun setCameraOpen(open: Boolean) {
        _cameraOpen.value = open
    }

    fun setPhotoResult(ok: Boolean) {
        _photoResult.value = PhotoResult(ok, System.currentTimeMillis())
    }

    private val _healthPending = MutableStateFlow(0L)

    /** Health readings on the watch not yet confirmed saved in Apple Health. */
    val healthPending: StateFlow<Long> = _healthPending.asStateFlow()

    fun setHealthPending(count: Long) {
        _healthPending.value = count
    }

    fun setCompanionConnected(connected: Boolean) {
        _companionConnected.value = connected
    }

    fun setFindingIphone(finding: Boolean) {
        _findingIphone.value = finding
    }

    fun setWatchRinging(ringing: Boolean) {
        _watchRinging.value = ringing
    }

    fun setState(state: LinkState) {
        _state.value = state
        if (state is LinkState.Connected) _lastError.value = null
    }

    fun setLastError(message: String?) {
        _lastError.value = message
    }

    fun upsert(n: IphoneNotification) = _notifications.update { list ->
        val index = list.indexOfFirst { it.uid == n.uid }
        if (index >= 0) list.toMutableList().also { it[index] = n } else (listOf(n) + list).take(MAX_ITEMS)
    }

    fun remove(uid: Long) = _notifications.update { list -> list.filterNot { it.uid == uid } }

    fun clear() {
        _notifications.value = emptyList()
    }

    private companion object {
        const val MAX_ITEMS = 100
    }
}
