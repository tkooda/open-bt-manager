package com.ionecho.openbtmanager.feature.reconnect

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.ReconnectMode
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Tier 0 LE reconnect: one BluetoothGatt per device, opened with autoConnect=true over
 * TRANSPORT_LE so the stack reconnects whenever the device advertises. A later attempt
 * re-arms the same GATT; an error status closes it so the next attempt opens a fresh one.
 * After each connect it discovers services and enables Battery Level (0x2A19) notifications;
 * values the device pushes go to [onBatteryValue]. It never reads the level itself.
 * Keep-alive: [hold] keeps a client open while the link is up; [release] then leaves it open.
 */
class GattStrategy(
    context: Context,
    private val log: (String, String, String?) -> Unit,
    private val onBatteryValue: (String, ByteArray) -> Unit = { _, _ -> },
) : ReconnectStrategy {
    private val context = context.applicationContext
    private val adapter = this.context.getSystemService(BluetoothManager::class.java)?.adapter
    private val sessions = ConcurrentHashMap<String, BluetoothGatt>()
    private val held = ConcurrentHashMap.newKeySet<String>()
    private val linked = ConcurrentHashMap.newKeySet<String>()
    private val _services = MutableStateFlow<Map<String, List<String>>>(emptyMap())

    /** GATT service UUIDs discovered per address in this process. */
    val services: StateFlow<Map<String, List<String>>> = _services.asStateFlow()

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
        val gatt = remote.connectGatt(context, autoConnectFor(device), Callback(address), BluetoothDevice.TRANSPORT_LE)
        if (gatt == null) {
            log("gatt_open", "failed: connectGatt returned null", address)
            return Outcome.FAILED
        }
        sessions[address] = gatt
        log("gatt_open", "connectGatt(autoConnect=${autoConnectFor(device)}, TRANSPORT_LE) issued", address)
        return Outcome.PENDING
    }

    /**
     * Keep-alive: keeps our GATT client to the device open while its link is up, so the stack
     * holds the link. Opens one when none is open (autoConnect only in Auto mode). No reads.
     */
    @SuppressLint("MissingPermission")
    fun hold(device: ManagedDevice) {
        val address = device.address
        held += address
        if (adapter == null || context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            log("keep_alive", "cannot open a GATT client: no adapter or BLUETOOTH_CONNECT not granted", address)
            return
        }
        val existing = sessions[address]
        if (existing != null) {
            if (address in linked) {
                log("keep_alive", "our GATT client is already connected; holding it open", address)
            } else {
                log("keep_alive", "re-armed our GATT client to hold the link: connect() returned ${existing.connect()}", address)
            }
            return
        }
        val auto = device.reconnectMode == ReconnectMode.AUTO
        val gatt = adapter.getRemoteDevice(address).connectGatt(context, auto, Callback(address), BluetoothDevice.TRANSPORT_LE)
        if (gatt == null) {
            log("keep_alive", "connectGatt returned null; cannot hold the link", address)
            return
        }
        sessions[address] = gatt
        log("keep_alive", "connectGatt(autoConnect=$auto, TRANSPORT_LE) issued to hold the link", address)
    }

    /** Ends the keep-alive hold on [address]; closes our GATT client when [close] is true. */
    fun unhold(address: String, close: Boolean) {
        if (!held.remove(address)) return
        if (close && close(address)) log("keep_alive", "closed our GATT client: hold ended", address)
    }

    /** A user disconnect ends the keep-alive hold so [release] closes the client. Not a forced disconnect. */
    override suspend fun disconnect(address: String): Boolean {
        held.remove(address)
        return false
    }

    override fun release(address: String) {
        if (address in held) {
            log("gatt_close", "kept our GATT open: keep-alive on", address)
            return
        }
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
        linked.remove(address)
        val gatt = sessions.remove(address) ?: return false
        try {
            gatt.close()
        } catch (_: SecurityException) {
            // Permission revoked; the stack drops the client with the app.
        }
        return true
    }

    @SuppressLint("MissingPermission")
    private inner class Callback(private val address: String) : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            log("gatt_state", "status=$status (${gattStatusName(status)}) state=${stateName(newState)}", address)
            if (sessions[address] === gatt) {
                if (newState == BluetoothProfile.STATE_CONNECTED) linked += address else linked -= address
            }
            if (status != BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_DISCONNECTED) {
                if (sessions[address] === gatt && close(address)) {
                    log("gatt_close", "closed GATT after error status $status; next attempt opens a new one", address)
                }
            }
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                val ok = try {
                    gatt.discoverServices()
                } catch (_: SecurityException) {
                    false
                }
                log("gatt_discover", "discoverServices() returned $ok", address)
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                log("gatt_discover", "service discovery failed: status=$status (${gattStatusName(status)})", address)
                return
            }
            val uuids = gatt.services.map { it.uuid.toString() }
            _services.update { it + (address to uuids) }
            log("gatt_discover", "${uuids.size} service(s): ${uuids.joinToString()}", address)
            val level = gatt.getService(BATTERY_SERVICE)?.getCharacteristic(BATTERY_LEVEL)
            if (level == null) {
                log("gatt_battery", "no Battery Service 0x180F / Battery Level 0x2A19; battery updates are unavailable over GATT", address)
                return
            }
            val cccd = level.getDescriptor(CCCD)
            if (level.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY == 0 || cccd == null) {
                log("gatt_battery", "Battery Level 0x2A19 does not support notify; battery updates are unavailable over GATT", address)
                return
            }
            try {
                val enabled = gatt.setCharacteristicNotification(level, true)
                val written = writeCccd(gatt, cccd)
                log("gatt_battery", "enable 0x2A19 notifications: setCharacteristicNotification=$enabled, CCCD write issued=$written", address)
            } catch (_: SecurityException) {
                log("gatt_battery", "enable 0x2A19 notifications failed: BLUETOOTH_CONNECT not granted", address)
            }
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (descriptor.uuid == CCCD && descriptor.characteristic.uuid == BATTERY_LEVEL) {
                log("gatt_battery", "0x2A19 CCCD write: status=$status (${gattStatusName(status)})", address)
            }
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (characteristic.uuid == BATTERY_LEVEL) onBatteryValue(address, value)
        }

        // Called on API 31 and 32 only; API 33+ uses the overload above.
        @Deprecated("Replaced by the overload with a value on API 33")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            @Suppress("DEPRECATION")
            val value = characteristic.value ?: return
            if (characteristic.uuid == BATTERY_LEVEL) onBatteryValue(address, value)
        }
    }

    @SuppressLint("MissingPermission")
    private fun writeCccd(gatt: BluetoothGatt, cccd: BluetoothGattDescriptor): Boolean {
        val value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(cccd, value) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            cccd.value = value
            @Suppress("DEPRECATION")
            gatt.writeDescriptor(cccd)
        }
    }

    private companion object {
        val BATTERY_SERVICE: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        val BATTERY_LEVEL: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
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

/** Only managed devices get a standing autoConnect request; an unmanaged device must not be reconnected by the stack. */
internal fun autoConnectFor(device: ManagedDevice): Boolean = device.managed
