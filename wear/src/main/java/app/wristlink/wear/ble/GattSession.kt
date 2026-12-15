package app.wristlink.wear.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import app.wristlink.wear.ancs.Ancs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.UUID

/** A GATT operation the remote rejected with a non-success status. */
class GattStatusException(op: String, val status: Int) : IOException("$op failed (GATT status $status)") {
    /** The iPhone requires an encrypted, bonded link before ANCS can be used. */
    val isAuthError: Boolean
        get() = status == BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION ||
            status == GATT_INSUFFICIENT_AUTHORIZATION ||
            status == BluetoothGatt.GATT_INSUFFICIENT_ENCRYPTION ||
            status == GATT_AUTH_FAIL

    private companion object {
        const val GATT_INSUFFICIENT_AUTHORIZATION = 8
        const val GATT_AUTH_FAIL = 137
    }
}

/**
 * One GATT-client connection to the iPhone.
 *
 * Android allows only one outstanding GATT operation per connection, so every operation goes
 * through [op], which serializes them and turns the callback into a suspend result.
 */
@SuppressLint("MissingPermission")
internal class GattSession(
    private val context: Context,
    val device: BluetoothDevice,
    val autoConnect: Boolean,
) {
    enum class State { CONNECTING, CONNECTED, DISCONNECTED }

    class Notification(val characteristic: UUID, val value: ByteArray)

    private val _state = MutableStateFlow(State.CONNECTING)
    val state: StateFlow<State> = _state

    private val _notifications = Channel<Notification>(Channel.UNLIMITED)

    /** Characteristic notifications; closed when the link drops. */
    val notifications: ReceiveChannel<Notification> get() = _notifications

    private val opMutex = Mutex()

    @Volatile
    private var pending: CompletableDeferred<Unit>? = null

    @Volatile
    private var gatt: BluetoothGatt? = null

    @Volatile
    private var lastReadValue: ByteArray? = null

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                _state.value = State.CONNECTED
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                markDisconnected("disconnected (status $status)")
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = complete("discoverServices", status)

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) = complete("requestMtu", status)

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) =
            complete("writeDescriptor", status)

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) =
            complete("writeCharacteristic", status)

        // API 33+
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            lastReadValue = value.copyOf()
            complete("readCharacteristic", status)
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            lastReadValue = c.value?.copyOf()
            complete("readCharacteristic", status)
        }

        // API 33+: the framework calls this one *and* the deprecated one below.
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            _notifications.trySend(Notification(c.uuid, value.copyOf()))
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            val value = c.value ?: return
            _notifications.trySend(Notification(c.uuid, value.copyOf()))
        }
    }

    private fun complete(op: String, status: Int) {
        val p = pending ?: return
        if (status == BluetoothGatt.GATT_SUCCESS) p.complete(Unit) else p.completeExceptionally(GattStatusException(op, status))
    }

    private fun markDisconnected(reason: String) {
        _state.value = State.DISCONNECTED
        pending?.completeExceptionally(IOException(reason))
        _notifications.close()
    }

    fun connect() {
        gatt = device.connectGatt(context, autoConnect, callback, BluetoothDevice.TRANSPORT_LE)
    }

    /** Suspends until the link is up; returns false if it failed instead. */
    suspend fun awaitConnected(): Boolean = state.first { it != State.CONNECTING } == State.CONNECTED

    private suspend fun op(name: String, timeoutMs: Long = 10_000, start: (BluetoothGatt) -> Boolean) {
        opMutex.withLock {
            val g = gatt ?: throw IOException("$name: session closed")
            if (_state.value == State.DISCONNECTED) throw IOException("$name: disconnected")
            val d = CompletableDeferred<Unit>()
            pending = d
            try {
                if (!start(g)) throw IOException("$name could not be started")
                withTimeout(timeoutMs) { d.await() }
            } finally {
                pending = null
            }
        }
    }

    suspend fun requestMtu(mtu: Int) = op("requestMtu") { it.requestMtu(mtu) }

    suspend fun discoverServices(): List<BluetoothGattService> {
        op("discoverServices", timeoutMs = 30_000) { it.discoverServices() }
        return gatt?.services.orEmpty()
    }

    suspend fun enableNotifications(c: BluetoothGattCharacteristic) {
        val g = gatt ?: throw IOException("session closed")
        if (!g.setCharacteristicNotification(c, true)) throw IOException("setCharacteristicNotification failed")
        val cccd = c.getDescriptor(Ancs.CCCD) ?: throw IOException("missing CCCD on ${c.uuid}")
        op("writeDescriptor") { writeDescriptorCompat(it, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) }
    }

    suspend fun write(c: BluetoothGattCharacteristic, value: ByteArray) =
        op("writeCharacteristic") { writeCharacteristicCompat(it, c, value) }

    suspend fun read(c: BluetoothGattCharacteristic): ByteArray {
        lastReadValue = null
        op("readCharacteristic") { it.readCharacteristic(c) }
        return lastReadValue ?: ByteArray(0)
    }

    /**
     * Clears Android's cached service table. Needed after bonding because iOS reveals ANCS to the
     * accessory only on an encrypted link. Uses a hidden API; harmless if it is unavailable.
     */
    fun refreshServiceCache() {
        val g = gatt ?: return
        runCatching { g.javaClass.getMethod("refresh").invoke(g) }
    }

    fun close() {
        val g = gatt
        gatt = null
        runCatching { g?.disconnect() }
        runCatching { g?.close() }
        if (_state.value != State.DISCONNECTED) markDisconnected("closed")
    }

    @Suppress("DEPRECATION")
    private fun writeDescriptorCompat(g: BluetoothGatt, d: BluetoothGattDescriptor, value: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(d, value) == BluetoothStatusCodes.SUCCESS
        } else {
            d.value = value
            g.writeDescriptor(d)
        }

    @Suppress("DEPRECATION")
    private fun writeCharacteristicCompat(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray): Boolean {
        val type = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT // ANCS Control Point requires write-with-response
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(c, value, type) == BluetoothStatusCodes.SUCCESS
        } else {
            c.writeType = type
            c.value = value
            g.writeCharacteristic(c)
        }
    }
}
