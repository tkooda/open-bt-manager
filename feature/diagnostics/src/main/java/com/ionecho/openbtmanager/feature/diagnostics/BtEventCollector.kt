package com.ionecho.openbtmanager.feature.diagnostics

import com.ionecho.openbtmanager.core.bluetooth.BluetoothRepository
import com.ionecho.openbtmanager.core.bluetooth.BtEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Logs every Bluetooth broadcast from [repository]. */
class BtEventCollector(
    private val repository: BluetoothRepository,
    private val logger: EventLogger,
) {
    fun start(scope: CoroutineScope): Job = scope.launch {
        repository.events.collect { logger.logNow(CATEGORY, it.type(), it.detail(), it.address()) }
    }

    companion object {
        const val CATEGORY = "bluetooth"
    }
}

private fun BtEvent.type(): String = when (this) {
    is BtEvent.AdapterStateChanged -> "adapter_state"
    is BtEvent.AclConnected -> "acl_connected"
    is BtEvent.AclDisconnected -> "acl_disconnected"
    is BtEvent.BondStateChanged -> "bond_state"
    is BtEvent.ProfileConnectionChanged -> "profile_state"
    is BtEvent.BatteryLevelChanged -> "battery_level"
}

private fun BtEvent.address(): String? = when (this) {
    is BtEvent.AdapterStateChanged -> null
    is BtEvent.AclConnected -> address
    is BtEvent.AclDisconnected -> address
    is BtEvent.BondStateChanged -> address
    is BtEvent.ProfileConnectionChanged -> address
    is BtEvent.BatteryLevelChanged -> address
}

private fun BtEvent.detail(): String = when (this) {
    is BtEvent.AdapterStateChanged -> "Bluetooth ${state.name.lowercase()}"
    is BtEvent.AclConnected -> "ACL connected"
    is BtEvent.AclDisconnected -> "ACL disconnected"
    is BtEvent.BondStateChanged -> "Bond ${bondName(previous)} -> ${bondName(state)}"
    is BtEvent.ProfileConnectionChanged -> "$profile ${profileStateName(previous)} -> ${profileStateName(state)}"
    is BtEvent.BatteryLevelChanged -> "Battery $percent%"
}

// Values of BluetoothDevice.BOND_* and BluetoothProfile.STATE_*.
private fun bondName(state: Int) = when (state) {
    10 -> "none"
    11 -> "bonding"
    12 -> "bonded"
    else -> "unknown($state)"
}

private fun profileStateName(state: Int) = when (state) {
    0 -> "disconnected"
    1 -> "connecting"
    2 -> "connected"
    3 -> "disconnecting"
    else -> "unknown($state)"
}
