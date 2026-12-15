package app.wristlink.wear.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

@SuppressLint("MissingPermission")
internal object Bonding {

    /**
     * Makes sure the watch and iPhone are bonded (paired with keys stored). Both screens show a
     * confirmation prompt the first time. Returns false if pairing failed, was declined or timed out.
     */
    suspend fun ensureBonded(context: Context, device: BluetoothDevice, timeoutMs: Long = 60_000): Boolean {
        if (device.bondState == BluetoothDevice.BOND_BONDED) return true
        var receiver: BroadcastReceiver? = null
        try {
            return withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine { cont ->
                    val r = object : BroadcastReceiver() {
                        override fun onReceive(ctx: Context, intent: Intent) {
                            val d = IntentCompat.getParcelableExtra(
                                intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java,
                            ) ?: return
                            if (d.address != device.address) return
                            val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                            val previous = intent.getIntExtra(
                                BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.ERROR,
                            )
                            when {
                                state == BluetoothDevice.BOND_BONDED -> if (cont.isActive) cont.resume(true)
                                state == BluetoothDevice.BOND_NONE && previous == BluetoothDevice.BOND_BONDING ->
                                    if (cont.isActive) cont.resume(false)
                            }
                        }
                    }
                    receiver = r
                    ContextCompat.registerReceiver(
                        context, r, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED),
                        ContextCompat.RECEIVER_EXPORTED, // system broadcast
                    )
                    when (device.bondState) {
                        BluetoothDevice.BOND_BONDED -> cont.resume(true)
                        BluetoothDevice.BOND_NONE -> if (!device.createBond()) cont.resume(false)
                        else -> Unit // already bonding: wait for the broadcast
                    }
                }
            } ?: false
        } finally {
            receiver?.let { runCatching { context.unregisterReceiver(it) } }
        }
    }
}
