package com.ionecho.openbtmanager.core.bluetooth

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface BluetoothRepository {
    val adapterState: StateFlow<AdapterState>

    /** Bonded devices; refreshed on bond, ACL and adapter changes, and by [refresh]. */
    val bondedDevices: StateFlow<List<BtDeviceInfo>>

    /** Bluetooth broadcasts, as they arrive. */
    val events: Flow<BtEvent>

    fun hasConnectPermission(): Boolean

    /** Re-reads adapter state and bonded devices, e.g. after a permission grant. */
    fun refresh()
}
