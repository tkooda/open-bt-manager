package com.ionecho.openbtmanager.core.bluetooth

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/** In-memory [BluetoothRepository] for tests. Push events with [emit]. */
class FakeBluetoothRepository(
    var connectPermission: Boolean = true,
) : BluetoothRepository {
    override val adapterState = MutableStateFlow(AdapterState.ON)
    override val bondedDevices = MutableStateFlow<List<BtDeviceInfo>>(emptyList())
    override val connectedAddresses = MutableStateFlow<Set<String>>(emptySet())
    override val events = MutableSharedFlow<BtEvent>(extraBufferCapacity = 64)

    var refreshCount = 0
        private set

    suspend fun emit(event: BtEvent) = events.emit(event)

    override fun hasConnectPermission() = connectPermission

    override fun refresh() {
        refreshCount++
    }
}
