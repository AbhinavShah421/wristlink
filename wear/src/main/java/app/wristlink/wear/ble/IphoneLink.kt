package app.wristlink.wear.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import android.os.BatteryManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import app.wristlink.wear.ams.Ams
import app.wristlink.wear.ams.AmsCommands
import app.wristlink.wear.ams.ArtworkCache
import app.wristlink.wear.ams.EntityUpdate
import app.wristlink.wear.ams.MediaState
import app.wristlink.wear.ams.TrackArtwork
import app.wristlink.wear.ams.artworkKey
import app.wristlink.wear.companion.BlobReceiver
import app.wristlink.wear.ancs.Ancs
import app.wristlink.wear.ancs.AncsCommands
import app.wristlink.wear.ancs.AncsResponse
import app.wristlink.wear.ancs.DataSourceAssembler
import app.wristlink.wear.ancs.NotificationEvent
import app.wristlink.wear.companion.CompanionServer
import app.wristlink.wear.companion.WireMessage
import app.wristlink.wear.companion.Wristlink
import app.wristlink.wear.data.IphoneNotification
import app.wristlink.wear.data.LinkState
import app.wristlink.wear.data.LinkStore
import app.wristlink.wear.contacts.ContactsRepository
import app.wristlink.wear.health.HealthDb
import app.wristlink.wear.notify.WatchNotifier
import app.wristlink.wear.notify.WatchRinger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/**
 * Owns the Bluetooth link between the watch and the iPhone.
 *
 * How the link is made:
 *  1. The watch advertises as a BLE peripheral and *solicits* the ANCS service. iOS then lists the
 *     watch in Settings › Bluetooth, and the user taps it to connect.
 *  2. When the iPhone connects to our GATT server ([CompanionServer]), we open a GATT *client* back over the
 *     same link, pair, and subscribe to ANCS on the iPhone.
 *  3. On the same link we also subscribe to AMS (media): what is playing, and remote commands.
 *  4. The optional Wristlink iPhone app talks to the [Wristlink] service on our GATT server.
 *  5. iOS reconnects to the bonded watch by itself whenever it sees the advertisement again, so we
 *     keep advertising whenever we are not connected.
 *
 * All state is confined to a single-threaded dispatcher, so no locking is needed beyond the
 * Control Point mutex that keeps one ANCS request outstanding at a time.
 */
@SuppressLint("MissingPermission")
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class IphoneLink(
    private val context: Context,
    private val store: LinkStore,
    private val notifier: WatchNotifier,
    private val healthDb: HealthDb,
    private val contacts: ContactsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val btManager = context.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? get() = btManager?.adapter
    private val prefs = context.getSharedPreferences("iphone_link", Context.MODE_PRIVATE)

    private var running = false
    private val companion = CompanionServer(context, scope, object : CompanionServer.Listener {
        override fun onLinkConnected(device: BluetoothDevice) {
            scope.launch { onIncomingConnection(device) }
        }

        override fun onCompanionChanged(connected: Boolean) = onCompanionConnectionChanged(connected)

        override fun onMessage(message: WireMessage) = onCompanionMessage(message)
    })
    private val ringer = WatchRinger(context, notifier, store) { stopWatchRinging() }
    private var advertising = false
    private var advertiseWithName = true

    private var session: GattSession? = null
    private var sessionJob: Job? = null
    private var controlPoint: BluetoothGattCharacteristic? = null

    private val assembler = DataSourceAssembler()
    private var pendingResponse: CompletableDeferred<AncsResponse>? = null
    private val controlMutex = Mutex()
    private val appNames = HashMap<String, String>()

    private var remoteCommand: BluetoothGattCharacteristic? = null
    private var entityAttribute: BluetoothGattCharacteristic? = null
    private val entityAttributeMutex = Mutex()

    private val artworkCache = ArtworkCache(ARTWORK_CACHE_SIZE)
    private val artworkReceiver = BlobReceiver(ARTWORK_MAX_BYTES)
    private var artworkKey: String? = null
    private var artworkRequestId = 0L
    private var pendingArtwork: Pair<Long, String>? = null

    init {
        // Title, artist and album arrive as separate updates; wait for them to settle.
        scope.launch {
            store.media.map { it?.artworkKey() }
                .distinctUntilChanged()
                .debounce(ARTWORK_SETTLE_MS)
                .collect { onTrackChanged(it) }
        }
    }

    /** Address of the iPhone we last connected to, if any. */
    val savedIphoneAddress: String? get() = prefs.getString(KEY_ADDRESS, null)

    fun start() {
        scope.launch {
            if (running) return@launch
            val a = adapter
            if (a == null || !a.isEnabled) {
                store.setState(LinkState.BluetoothOff)
                return@launch
            }
            running = true
            btManager?.let { companion.open(it) }
            startAdvertising()
            store.setState(LinkState.WaitingForIphone)
            reconnectToSavedIphone()
        }
    }

    fun stop() {
        scope.launch {
            running = false
            stopAdvertising()
            sessionJob?.cancelAndJoin()
            companion.close()
            ringer.stop()
            store.setState(LinkState.Stopped)
        }
    }

    /** Forget the iPhone. The user should also unpair it in the watch's Bluetooth settings. */
    fun forget() {
        scope.launch {
            prefs.edit { remove(KEY_ADDRESS) }
            artworkCache.clear()
            sessionJob?.cancelAndJoin()
            store.clear()
            contacts.clear()
            notifier.cancelAll()
            if (running) {
                startAdvertising()
                store.setState(LinkState.WaitingForIphone)
            }
        }
    }

    /** Runs a notification's positive (e.g. Accept) or negative (e.g. Clear/Decline) action on the iPhone. */
    fun performAction(uid: Long, actionId: Int) {
        scope.launch {
            val s = session ?: return@launch
            val cp = controlPoint ?: return@launch
            controlMutex.withLock {
                try {
                    s.write(cp, AncsCommands.performNotificationAction(uid, actionId))
                } catch (e: IOException) {
                    Log.w(TAG, "performAction($uid, $actionId) failed", e)
                }
            }
        }
    }

    /** Sends an AMS remote command (see [Ams].CMD_*) to the iPhone's current media app. */
    fun sendMediaCommand(command: Int) {
        scope.launch {
            val s = session ?: return@launch
            val rc = remoteCommand ?: return@launch
            try {
                s.write(rc, AmsCommands.remoteCommand(command))
            } catch (e: IOException) {
                // 0xA0 "invalid state" just means no media app is active right now.
                Log.w(TAG, "media command $command failed", e)
            }
        }
    }

    /** Asks the Wristlink iPhone app to ring the iPhone ([start] = true) or stop ringing. */
    fun findIphone(start: Boolean) {
        scope.launch {
            val sent = companion.send(if (start) WireMessage.FindDeviceStart else WireMessage.FindDeviceStop)
            store.setFindingIphone(start && sent)
        }
    }

    /** Stops "find my watch" ringing here and tells the iPhone app it was found. */
    fun stopWatchRinging() {
        ringer.stop()
        scope.launch { companion.send(WireMessage.FindDeviceStop) }
    }

    /** Presses the shutter of the iPhone app's Camera remote, after [delaySeconds]. */
    fun takePhoto(delaySeconds: Int) {
        scope.launch { companion.send(WireMessage.CameraShutter(delaySeconds)) }
    }

    fun switchCamera() {
        scope.launch { companion.send(WireMessage.CameraSwitch) }
    }

    // ---------------------------------------------------------------- Wristlink iPhone app

    private val companionSeen get() = prefs.getBoolean(KEY_COMPANION_SEEN, false)

    private fun onCompanionConnectionChanged(connected: Boolean) {
        store.setCompanionConnected(connected)
        if (connected) {
            if (!companionSeen) prefs.edit { putBoolean(KEY_COMPANION_SEEN, true) }
            // The app has found us; no need to keep advertising while connected.
            if (store.state.value is LinkState.Connected) stopAdvertising()
            scope.launch {
                companion.send(watchStatus())
                companion.send(WireMessage.ContactsState(contacts.crc)) // phone resends if out of date
                artworkKey?.let { if (it !in artworkCache) requestArtwork(it) }
            }
        } else {
            store.setFindingIphone(false)
            store.setCameraOpen(false)
            pendingArtwork = null // ask again when the app is back
        }
    }

    private fun onCompanionMessage(message: WireMessage) {
        when (message) {
            WireMessage.FindDeviceStart -> ringer.start()
            WireMessage.FindDeviceStop -> {
                ringer.stop()
                store.setFindingIphone(false) // the iPhone was found
            }
            WireMessage.StatusRequest -> scope.launch { companion.send(watchStatus()) }
            is WireMessage.HealthSyncRequest -> scope.launch { sendHealthRecords(message.afterId) }
            is WireMessage.HealthAck -> {
                healthDb.deleteUpTo(message.lastId)
                healthDb.pruneOld(System.currentTimeMillis() / 1000)
                store.setHealthPending(healthDb.pendingCount())
            }
            is WireMessage.ContactsBegin -> contacts.begin(message.syncId, message.totalBytes)
            is WireMessage.ContactsChunk -> contacts.chunk(message.syncId, message.offset, message.data)
            is WireMessage.ContactsEnd -> {
                contacts.end(message.syncId, message.crc32)
                scope.launch { companion.send(WireMessage.ContactsState(contacts.crc)) }
            }
            is WireMessage.CameraState -> store.setCameraOpen(message.open)
            is WireMessage.CameraResult -> store.setPhotoResult(message.ok)
            is WireMessage.ArtworkBegin -> artworkReceiver.begin(message.requestId, message.totalBytes)
            is WireMessage.ArtworkChunk -> artworkReceiver.chunk(message.requestId, message.offset, message.data)
            is WireMessage.ArtworkEnd -> onArtworkReceived(message)
            // watch → phone only
            is WireMessage.WatchStatus, is WireMessage.HealthBatch, is WireMessage.HealthSyncDone,
            WireMessage.HealthDataAvailable, is WireMessage.ContactsState, is WireMessage.CameraShutter,
            WireMessage.CameraSwitch, is WireMessage.ArtworkRequest -> Unit
        }
    }

    // ---------------------------------------------------------------- album art

    private fun onTrackChanged(key: String?) {
        artworkKey = key
        val cached = key?.let { artworkCache[it] }
        store.setArtwork(cached?.takeIf { it.isNotEmpty() }?.let { TrackArtwork(key, it) })
        if (key != null && cached == null) scope.launch { requestArtwork(key) }
    }

    /** Asks the iPhone app to look up cover art; it answers with a (possibly empty) JPEG transfer. */
    private suspend fun requestArtwork(key: String) {
        if (!companion.isCompanionConnected || pendingArtwork?.second == key) return
        val media = store.media.value ?: return
        val id = ++artworkRequestId
        pendingArtwork = id to key
        val request = WireMessage.artworkRequest(id, media.title, media.artist, media.album, companion.maxPayload)
        if (!companion.send(request)) pendingArtwork = null
    }

    private fun onArtworkReceived(end: WireMessage.ArtworkEnd) {
        val bytes = artworkReceiver.end(end.requestId, end.crc32)
        val (id, key) = pendingArtwork ?: return
        if (id != end.requestId) return // a reply to an older request; a newer one is on its way
        pendingArtwork = null
        if (bytes == null) return // damaged in transit: ask again next time this album plays
        artworkCache[key] = bytes
        if (key == artworkKey && bytes.isNotEmpty()) store.setArtwork(TrackArtwork(key, bytes))
    }

    // ---------------------------------------------------------------- health sync

    private val healthMutex = Mutex()
    private var lastHealthNudgeAt = 0L

    /** Called by [app.wristlink.wear.health.PassiveDataService] after storing new readings. */
    fun onHealthDataStored() {
        scope.launch {
            store.setHealthPending(healthDb.pendingCount())
            if (!companion.isCompanionConnected) return@launch
            val now = SystemClock.elapsedRealtime()
            if (now - lastHealthNudgeAt < HEALTH_NUDGE_INTERVAL_MS) return@launch
            lastHealthNudgeAt = now
            companion.send(WireMessage.HealthDataAvailable) // wakes the iPhone app, which then syncs
        }
    }

    private suspend fun sendHealthRecords(afterId: Long) = healthMutex.withLock {
        // If the phone has seen ids we never issued, our database was reset: start over.
        val from = if (afterId > healthDb.maxId()) 0L else afterId
        val records = healthDb.after(from, HEALTH_SYNC_LIMIT)
        val perPacket = WireMessage.recordsPerPacket(companion.maxPayload)
        for (chunk in records.chunked(perPacket)) {
            if (!companion.send(WireMessage.HealthBatch(healthDb.epoch, chunk))) return@withLock
        }
        companion.send(
            WireMessage.HealthSyncDone(records.lastOrNull()?.id ?: from, more = records.size == HEALTH_SYNC_LIMIT),
        )
    }

    private fun watchStatus(): WireMessage.WatchStatus {
        val battery = context.getSystemService(BatteryManager::class.java)
        return WireMessage.WatchStatus(
            batteryPercent = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 0,
            charging = battery?.isCharging ?: false,
        )
    }

    // ---------------------------------------------------------------- advertising

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
            Log.i(TAG, "advertising (name=$advertiseWithName)")
        }

        override fun onStartFailure(errorCode: Int) {
            scope.launch {
                if (errorCode == ADVERTISE_FAILED_ALREADY_STARTED) return@launch
                advertising = false
                if (errorCode == ADVERTISE_FAILED_DATA_TOO_LARGE && advertiseWithName) {
                    // Long watch names do not fit in the 31-byte scan response.
                    advertiseWithName = false
                    startAdvertising()
                } else {
                    store.setLastError("Bluetooth advertising failed (code $errorCode)")
                }
            }
        }
    }

    private fun startAdvertising() {
        if (advertising || !running) return
        val advertiser = adapter?.bluetoothLeAdvertiser
        if (advertiser == null) {
            store.setLastError("This watch cannot advertise over Bluetooth LE")
            return
        }
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_POWER)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true)
            .setTimeout(0)
            .build()
        val data = AdvertiseData.Builder().apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Soliciting ANCS is what makes iOS show the watch in Settings › Bluetooth.
                addServiceSolicitationUuid(ParcelUuid(Ancs.SERVICE))
            } else {
                addServiceUuid(ParcelUuid(Wristlink.SERVICE))
            }
        }.build()
        // Our own service UUID lets the Wristlink iPhone app find the watch the first time.
        val scanResponse = AdvertiseData.Builder()
            .addServiceUuid(ParcelUuid(Wristlink.SERVICE))
            .setIncludeDeviceName(advertiseWithName)
            .build()
        advertiser.startAdvertising(settings, data, scanResponse, advertiseCallback)
        advertising = true
    }

    private fun stopAdvertising() {
        if (!advertising) return
        runCatching { adapter?.bluetoothLeAdvertiser?.stopAdvertising(advertiseCallback) }
        advertising = false
    }

    // ---------------------------------------------------------------- client session

    private suspend fun onIncomingConnection(device: BluetoothDevice) {
        if (!running) return
        val current = session
        if (current != null) {
            // A pending background (autoConnect) attempt is replaced by the live incoming link.
            // Anything else (including our own outgoing connection showing up here) is left alone.
            if (!(current.autoConnect && current.state.value == GattSession.State.CONNECTING)) return
            sessionJob?.cancelAndJoin()
        }
        connect(device, autoConnect = false)
    }

    private fun reconnectToSavedIphone() {
        val address = savedIphoneAddress ?: return
        if (session != null || !running) return
        val device = runCatching { adapter?.getRemoteDevice(address) }.getOrNull() ?: return
        connect(device, autoConnect = true)
    }

    private fun connect(device: BluetoothDevice, autoConnect: Boolean) {
        if (session != null) return
        val s = GattSession(context, device, autoConnect)
        session = s
        sessionJob = scope.launch {
            try {
                runSession(s)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "session ended", e)
                store.setLastError(e.message ?: e.javaClass.simpleName)
            } finally {
                s.close()
                if (session === s) {
                    session = null
                    controlPoint = null
                    remoteCommand = null
                    entityAttribute = null
                    store.setMedia(null)
                    store.setIphoneBattery(null)
                    pendingResponse?.cancel()
                    pendingResponse = null
                    assembler.reset()
                }
                if (running) onSessionEnded()
            }
        }
    }

    private fun onSessionEnded() {
        startAdvertising()
        store.setState(if (savedIphoneAddress != null) LinkState.Reconnecting("iPhone") else LinkState.WaitingForIphone)
        scope.launch {
            delay(RECONNECT_DELAY_MS)
            reconnectToSavedIphone()
        }
    }

    private suspend fun runSession(s: GattSession) = coroutineScope {
        val name = s.device.name ?: "iPhone"
        if (!s.autoConnect) store.setState(LinkState.Connecting(name))
        s.connect()
        if (!s.awaitConnected()) throw IOException("Could not connect to $name")
        store.setState(LinkState.Connecting(name))
        // Until the Wristlink iPhone app has found us once, keep advertising so it can.
        if (companionSeen) stopAdvertising()

        runCatching { s.requestMtu(DESIRED_MTU) } // larger packets = fewer Data Source fragments

        var services = s.discoverServices()
        var ancs = services.firstOrNull { it.uuid == Ancs.SERVICE }
        if (ancs == null) {
            store.setState(LinkState.Pairing(name))
            if (!Bonding.ensureBonded(context, s.device)) throw IOException("Pairing with $name failed")
            s.refreshServiceCache()
            services = s.discoverServices()
            ancs = services.firstOrNull { it.uuid == Ancs.SERVICE }
                ?: throw IOException("$name does not offer notifications (ANCS). Is it an iPhone?")
        }
        val notificationSource = ancs.getCharacteristic(Ancs.NOTIFICATION_SOURCE)
            ?: throw IOException("ANCS Notification Source missing")
        val dataSource = ancs.getCharacteristic(Ancs.DATA_SOURCE) ?: throw IOException("ANCS Data Source missing")
        val cp = ancs.getCharacteristic(Ancs.CONTROL_POINT) ?: throw IOException("ANCS Control Point missing")

        // Subscribe to Data Source first so no attribute response can be missed.
        try {
            s.enableNotifications(dataSource)
            s.enableNotifications(notificationSource)
        } catch (e: GattStatusException) {
            if (!e.isAuthError) throw e
            store.setState(LinkState.Pairing(name))
            if (!Bonding.ensureBonded(context, s.device)) throw IOException("Pairing with $name failed")
            s.enableNotifications(dataSource)
            s.enableNotifications(notificationSource)
        }

        prefs.edit { putString(KEY_ADDRESS, s.device.address) }
        controlPoint = cp
        // iOS re-sends every current notification (flagged PreExisting) after subscribing.
        store.clear()
        notifier.cancelAll()
        store.setState(LinkState.Connected(name))

        // Media is optional: the link still works for notifications if AMS is missing or fails.
        services.firstOrNull { it.uuid == Ams.SERVICE }?.let { setupAms(s, it) }
        services.firstOrNull { it.uuid == BatteryService.SERVICE }?.let { setupBattery(s, it) }

        val events = Channel<NotificationEvent>(Channel.UNLIMITED)
        val worker = launch {
            for (ev in events) {
                try {
                    handleEvent(s, cp, ev)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "could not handle $ev", e)
                }
            }
        }

        for (n in s.notifications) { // ends when the link drops
            when (n.characteristic) {
                Ancs.DATA_SOURCE -> assembler.feed(n.value)?.let { pendingResponse?.complete(it) }
                Ancs.NOTIFICATION_SOURCE -> NotificationEvent.parse(n.value)?.let { events.trySend(it) }
                Ams.ENTITY_UPDATE -> EntityUpdate.parse(n.value)?.let { u ->
                    store.updateMedia { it.apply(u, SystemClock.elapsedRealtime()) }
                    if (u.isTruncated) launch { fetchFullAttribute(s, u) }
                }
                BatteryService.LEVEL -> BatteryService.parseLevel(n.value)?.let(store::setIphoneBattery)
                Ams.REMOTE_COMMAND -> {
                    val supported = AmsCommands.parseSupportedCommands(n.value)
                    store.updateMedia { it.copy(supportedCommands = supported) }
                }
            }
        }
        events.close()
        worker.cancel()
    }

    private suspend fun setupAms(s: GattSession, ams: BluetoothGattService) {
        val rc = ams.getCharacteristic(Ams.REMOTE_COMMAND)
        val eu = ams.getCharacteristic(Ams.ENTITY_UPDATE)
        if (rc == null || eu == null) return
        try {
            store.setMedia(MediaState())
            s.enableNotifications(rc)
            s.enableNotifications(eu)
            // iOS answers each registration with the current values, then sends changes.
            AmsCommands.REGISTRATIONS.forEach { s.write(eu, it) }
            remoteCommand = rc
            entityAttribute = ams.getCharacteristic(Ams.ENTITY_ATTRIBUTE)
        } catch (e: IOException) {
            Log.w(TAG, "media (AMS) unavailable", e)
            store.setMedia(null)
        }
    }

    /** iPhone battery level, for the tile and watch-face complication. Optional, like AMS. */
    private suspend fun setupBattery(s: GattSession, service: BluetoothGattService) {
        val level = service.getCharacteristic(BatteryService.LEVEL) ?: return
        try {
            BatteryService.parseLevel(s.read(level))?.let(store::setIphoneBattery)
            s.enableNotifications(level)
        } catch (e: IOException) {
            Log.w(TAG, "iPhone battery level unavailable", e)
        }
    }

    /** Long titles arrive cut to one packet; the full text is read from Entity Attribute. */
    private suspend fun fetchFullAttribute(s: GattSession, truncated: EntityUpdate) {
        val ea = entityAttribute ?: return
        val full = entityAttributeMutex.withLock {
            try {
                s.write(ea, AmsCommands.selectAttribute(truncated.entityId, truncated.attributeId))
                String(s.read(ea), Charsets.UTF_8)
            } catch (e: IOException) {
                Log.d(TAG, "could not read full attribute", e)
                null
            }
        } ?: return
        store.updateMedia { current ->
            // Skip if a newer update (e.g. the next track) arrived while we were reading.
            if (current.text(truncated.entityId, truncated.attributeId) != truncated.value) {
                current
            } else {
                current.apply(truncated.copy(value = full, flags = 0), SystemClock.elapsedRealtime())
            }
        }
    }

    private suspend fun handleEvent(s: GattSession, cp: BluetoothGattCharacteristic, ev: NotificationEvent) {
        if (ev.eventId == Ancs.EVENT_REMOVED) {
            store.remove(ev.uid)
            notifier.cancel(ev.uid)
            return
        }
        val attrs = request(
            s, cp, AncsCommands.getNotificationAttributes(ev.uid),
            Ancs.CMD_GET_NOTIFICATION_ATTRIBUTES, AncsCommands.NOTIFICATION_ATTRIBUTES.size,
        ) as? AncsResponse.NotificationAttributes ?: return
        if (attrs.uid != ev.uid) return

        val a = attrs.attributes
        val appId = a[Ancs.ATTR_APP_IDENTIFIER].orEmpty()
        val notification = IphoneNotification(
            uid = ev.uid,
            appId = appId,
            appName = appName(s, cp, appId),
            category = ev.category,
            title = a[Ancs.ATTR_TITLE].orEmpty(),
            subtitle = a[Ancs.ATTR_SUBTITLE].orEmpty(),
            message = a[Ancs.ATTR_MESSAGE].orEmpty(),
            timestampMillis = IphoneNotification.parseAncsDate(a[Ancs.ATTR_DATE]),
            positiveLabel = a[Ancs.ATTR_POSITIVE_ACTION_LABEL]?.takeIf { it.isNotBlank() },
            negativeLabel = a[Ancs.ATTR_NEGATIVE_ACTION_LABEL]?.takeIf { it.isNotBlank() },
            flags = ev.flags,
        )
        store.upsert(notification)
        notifier.post(notification, alert = ev.eventId == Ancs.EVENT_ADDED && !ev.isPreExisting && !ev.isSilent)
    }

    private suspend fun appName(s: GattSession, cp: BluetoothGattCharacteristic, appId: String): String {
        if (appId.isEmpty()) return "iPhone"
        appNames[appId]?.let { return it }
        val response = request(
            s, cp, AncsCommands.getAppAttributes(appId), Ancs.CMD_GET_APP_ATTRIBUTES, 1,
        ) as? AncsResponse.AppAttributes
        val name = response?.attributes?.get(Ancs.APP_ATTR_DISPLAY_NAME)?.takeIf { it.isNotBlank() }
            ?: appId.substringAfterLast('.')
        appNames[appId] = name
        return name
    }

    /** Writes one Control Point command and waits for its reassembled Data Source response. */
    private suspend fun request(
        s: GattSession, cp: BluetoothGattCharacteristic, command: ByteArray, commandId: Int, attributeCount: Int,
    ): AncsResponse? = controlMutex.withLock {
        val response = CompletableDeferred<AncsResponse>()
        pendingResponse = response
        assembler.expect(commandId, attributeCount)
        try {
            s.write(cp, command)
            withTimeoutOrNull(RESPONSE_TIMEOUT_MS) { response.await() }
        } catch (e: GattStatusException) {
            // e.g. 0xA2 "invalid parameter" when the notification was removed in the meantime
            Log.d(TAG, "ANCS command $commandId rejected: ${e.status}")
            null
        } finally {
            pendingResponse = null
            assembler.reset()
        }
    }

    companion object {
        private const val TAG = "IphoneLink"
        private const val KEY_ADDRESS = "iphone_address"
        private const val DESIRED_MTU = 185
        private const val RESPONSE_TIMEOUT_MS = 5_000L
        private const val RECONNECT_DELAY_MS = 2_000L

        private const val KEY_COMPANION_SEEN = "companion_seen"
        private const val HEALTH_SYNC_LIMIT = 500
        private const val HEALTH_NUDGE_INTERVAL_MS = 5 * 60_000L
        private const val ARTWORK_SETTLE_MS = 800L
        private const val ARTWORK_CACHE_SIZE = 8
        private const val ARTWORK_MAX_BYTES = 64 * 1024
    }
}
