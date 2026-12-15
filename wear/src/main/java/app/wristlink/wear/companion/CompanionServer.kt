package app.wristlink.wear.companion

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The watch's GATT server. It does two jobs:
 *  - Its connection callback tells us when the iPhone connects to the watch (to start ANCS/AMS).
 *  - It hosts the [Wristlink] service that the Wristlink iPhone app talks to.
 *
 * Every callback is handed to [scope] (single-threaded), so [Listener] runs on that thread.
 * The Wristlink characteristics require an encrypted (bonded) link, so only the paired iPhone can use them.
 */
@SuppressLint("MissingPermission")
internal class CompanionServer(
    private val context: Context,
    private val scope: CoroutineScope,
    private val listener: Listener,
) {
    interface Listener {
        fun onLinkConnected(device: BluetoothDevice)
        fun onCompanionChanged(connected: Boolean)
        fun onMessage(message: WireMessage)
    }

    private var server: BluetoothGattServer? = null
    private var toPhone: BluetoothGattCharacteristic? = null

    /** The iPhone app, while it is subscribed to [Wristlink.WATCH_TO_PHONE]. */
    private var subscriber: BluetoothDevice? = null
    val isCompanionConnected get() = subscriber != null

    private val notifyMutex = Mutex()

    @Volatile
    private var mtu = DEFAULT_MTU

    /** Largest message that fits in one notification. */
    val maxPayload get() = mtu - 3

    @Volatile
    private var notificationSent: CompletableDeferred<Int>? = null

    private val callback = object : BluetoothGattServerCallback() {
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            scope.launch {
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> listener.onLinkConnected(device)
                    BluetoothProfile.STATE_DISCONNECTED -> if (subscriber?.address == device.address) {
                        subscriber = null
                        listener.onCompanionChanged(false)
                    }
                }
            }
        }

        override fun onCharacteristicReadRequest(
            device: BluetoothDevice, requestId: Int, offset: Int, characteristic: BluetoothGattCharacteristic,
        ) {
            if (characteristic.uuid == Wristlink.PROTOCOL_VERSION && offset == 0) {
                respond(device, requestId, BluetoothGatt.GATT_SUCCESS, byteArrayOf(Wristlink.VERSION))
            } else {
                respond(device, requestId, BluetoothGatt.GATT_FAILURE, null)
            }
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?,
        ) {
            val ok = characteristic.uuid == Wristlink.PHONE_TO_WATCH && !preparedWrite && offset == 0 && value != null
            if (responseNeeded) {
                respond(device, requestId, if (ok) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE, null)
            }
            if (ok) WireMessage.decode(value!!)?.let { msg -> scope.launch { listener.onMessage(msg) } }
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?,
        ) {
            val isOurCccd = descriptor.uuid == Wristlink.CCCD &&
                descriptor.characteristic.uuid == Wristlink.WATCH_TO_PHONE
            if (responseNeeded) {
                respond(device, requestId, if (isOurCccd) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE, null)
            }
            if (!isOurCccd) return
            val enabled = value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            scope.launch {
                if (enabled) {
                    subscriber = device
                    listener.onCompanionChanged(true)
                } else if (subscriber?.address == device.address) {
                    subscriber = null
                    listener.onCompanionChanged(false)
                }
            }
        }

        override fun onDescriptorReadRequest(
            device: BluetoothDevice, requestId: Int, offset: Int, descriptor: BluetoothGattDescriptor,
        ) {
            val value = if (subscriber?.address == device.address) {
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            } else {
                BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            }
            respond(device, requestId, BluetoothGatt.GATT_SUCCESS, value)
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            this@CompanionServer.mtu = mtu
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            notificationSent?.complete(status)
        }
    }

    fun open(manager: BluetoothManager) {
        if (server != null) return
        val srv = manager.openGattServer(context, callback) ?: return
        val service = BluetoothGattService(Wristlink.SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        service.addCharacteristic(
            BluetoothGattCharacteristic(
                Wristlink.PROTOCOL_VERSION,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ,
            ),
        )
        val notify = BluetoothGattCharacteristic(Wristlink.WATCH_TO_PHONE, BluetoothGattCharacteristic.PROPERTY_NOTIFY, 0)
        notify.addDescriptor(
            BluetoothGattDescriptor(
                Wristlink.CCCD,
                BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED or BluetoothGattDescriptor.PERMISSION_WRITE_ENCRYPTED,
            ),
        )
        service.addCharacteristic(notify)
        service.addCharacteristic(
            BluetoothGattCharacteristic(
                Wristlink.PHONE_TO_WATCH,
                BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED,
            ),
        )
        srv.addService(service)
        server = srv
        toPhone = notify
    }

    fun close() {
        runCatching { server?.close() }
        server = null
        toPhone = null
        if (subscriber != null) {
            subscriber = null
            listener.onCompanionChanged(false)
        }
    }

    /** Sends a message to the iPhone app. Returns false if it is not connected or delivery failed. */
    suspend fun send(message: WireMessage): Boolean = notifyMutex.withLock {
        val srv = server ?: return false
        val characteristic = toPhone ?: return false
        val device = subscriber ?: return false
        val sent = CompletableDeferred<Int>()
        notificationSent = sent
        try {
            if (!notifyCompat(srv, device, characteristic, message.encode())) return false
            withTimeoutOrNull(NOTIFY_TIMEOUT_MS) { sent.await() } == BluetoothGatt.GATT_SUCCESS
        } finally {
            notificationSent = null
        }
    }

    private fun respond(device: BluetoothDevice, requestId: Int, status: Int, value: ByteArray?) {
        runCatching { server?.sendResponse(device, requestId, status, 0, value) }
    }

    @Suppress("DEPRECATION")
    private fun notifyCompat(
        srv: BluetoothGattServer, device: BluetoothDevice, c: BluetoothGattCharacteristic, value: ByteArray,
    ): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        srv.notifyCharacteristicChanged(device, c, false, value) == BluetoothStatusCodes.SUCCESS
    } else {
        c.value = value
        srv.notifyCharacteristicChanged(device, c, false)
    }

    private companion object {
        const val NOTIFY_TIMEOUT_MS = 2_000L
        const val DEFAULT_MTU = 23
    }
}
