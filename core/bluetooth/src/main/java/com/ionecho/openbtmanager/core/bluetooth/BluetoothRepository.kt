package com.ionecho.openbtmanager.core.bluetooth

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface BluetoothRepository {
    val adapterState: StateFlow<AdapterState>

    /** Bonded devices; refreshed on bond, ACL and adapter changes, and by [refresh]. */
    val bondedDevices: StateFlow<List<BtDeviceInfo>>

    /**
     * Addresses with a live link: LE GATT links and A2DP/headset links found at start and on
     * [refresh], then ACL connect and disconnect broadcasts. Other classic links (e.g. HID) that
     * existed before the process started are not known until their next broadcast.
     */
    val connectedAddresses: StateFlow<Set<String>>

    /** Bluetooth broadcasts, as they arrive. */
    val events: Flow<BtEvent>

    fun hasConnectPermission(): Boolean

    /** Re-reads adapter state and bonded devices, e.g. after a permission grant. */
    fun refresh()
}
