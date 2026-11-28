package com.ionecho.openbtmanager.feature.reconnect

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import com.ionecho.openbtmanager.core.data.ManagedDevice
import java.util.concurrent.ConcurrentHashMap

/**
 * Tier 0 LE reconnect: one BluetoothGatt per device, opened with autoConnect=true over
 * TRANSPORT_LE so the stack reconnects whenever the device advertises. A later attempt
 * re-arms the same GATT; an error status closes it so the next attempt opens a fresh one.
 */
class GattStrategy(
    context: Context,
    private val log: (String, String, String?) -> Unit,
) : ReconnectStrategy {
    private val context = context.applicationContext
    private val adapter = this.context.getSystemService(BluetoothManager::class.java)?.adapter
    private val sessions = ConcurrentHashMap<String, BluetoothGatt>()

    override val name = "ble_gatt"

    @SuppressLint("MissingPermission")
    override suspend fun attempt(device: ManagedDevice, attempt: Int, interactive: Boolean): Outcome {
        val address = device.address
        if (adapter == null) {
            log("gatt_open", "failed: no Bluetooth adapter", address)
            return Outcome.FAILED
        }
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            log("gatt_open", "failed: BLUETOOTH_CONNECT not granted", address)
            return Outcome.FAILED
        }
        sessions[address]?.let { gatt ->
            val ok = gatt.connect()
            log("gatt_connect", "re-armed existing GATT (autoConnect): connect() returned $ok", address)
            return if (ok) Outcome.PENDING else Outcome.FAILED
        }
        val remote = adapter.getRemoteDevice(address)
        val gatt = remote.connectGatt(context, true, Callback(address), BluetoothDevice.TRANSPORT_LE)
        if (gatt == null) {
            log("gatt_open", "failed: connectGatt returned null", address)
            return Outcome.FAILED
        }
        sessions[address] = gatt
        log("gatt_open", "connectGatt(autoConnect=true, TRANSPORT_LE) issued", address)
        return Outcome.PENDING
    }

    override fun release(address: String) {
        if (close(address)) {
            log("gatt_close", "closed our GATT; the system HID link may stay connected (Tier 0 cannot force it down)", address)
        }
    }

    override fun onBluetoothOff() {
        sessions.keys.toList().forEach { address ->
            if (close(address)) log("gatt_close", "closed our GATT: Bluetooth off", address)
        }
    }

    @SuppressLint("MissingPermission")
    private fun close(address: String): Boolean {
        val gatt = sessions.remove(address) ?: return false
        try {
            gatt.close()
        } catch (_: SecurityException) {
            // Permission revoked; the stack drops the client with the app.
        }
        return true
    }

    private inner class Callback(private val address: String) : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            log("gatt_state", "status=$status (${gattStatusName(status)}) state=${stateName(newState)}", address)
            if (status != BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_DISCONNECTED) {
                if (sessions[address] === gatt && close(address)) {
                    log("gatt_close", "closed GATT after error status $status; next attempt opens a new one", address)
                }
            }
        }
    }
}

private fun stateName(state: Int) = when (state) {
    BluetoothProfile.STATE_DISCONNECTED -> "disconnected"
    BluetoothProfile.STATE_CONNECTING -> "connecting"
    BluetoothProfile.STATE_CONNECTED -> "connected"
    BluetoothProfile.STATE_DISCONNECTING -> "disconnecting"
    else -> "unknown($state)"
}

/** Names for common GATT status codes, including stack codes not in BluetoothGatt. */
internal fun gattStatusName(status: Int) = when (status) {
    0 -> "success"
    5 -> "insufficient authentication"
    8 -> "connection timeout"
    15 -> "insufficient encryption"
    19 -> "remote terminated"
    22 -> "local host terminated"
    34 -> "LMP response timeout"
    62 -> "failed to establish"
    133 -> "GATT_ERROR"
    257 -> "GATT_FAILURE"
    else -> "code $status"
}
