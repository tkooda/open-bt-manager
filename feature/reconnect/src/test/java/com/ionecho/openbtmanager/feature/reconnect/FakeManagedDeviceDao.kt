package com.ionecho.openbtmanager.feature.reconnect

import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.ManagedDeviceDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class FakeManagedDeviceDao : ManagedDeviceDao {
    val rows = MutableStateFlow<Map<String, ManagedDevice>>(emptyMap())

    override fun observeAll(): Flow<List<ManagedDevice>> = rows.map { it.values.sortedBy(ManagedDevice::displayName) }

    override fun observe(address: String): Flow<ManagedDevice?> = rows.map { it[address] }

    override suspend fun get(address: String): ManagedDevice? = rows.value[address]

    override suspend fun upsert(device: ManagedDevice) = rows.update { it + (device.address to device) }

    override suspend fun setManaged(address: String, managed: Boolean) = change(address) { it.copy(managed = managed) }

    override suspend fun setManualDisconnectAt(address: String, at: Long?) =
        change(address) { it.copy(manualDisconnectAt = at) }

    override suspend fun getByAssociationId(id: Int): ManagedDevice? =
        rows.value.values.firstOrNull { it.cdmAssociationId == id }

    override suspend fun setAssociationId(address: String, id: Int?) = change(address) { it.copy(cdmAssociationId = id) }

    override suspend fun setInputDevice(address: String, name: String, vendorId: Int, productId: Int) =
        change(address) { it.copy(inputDeviceName = name, vendorId = vendorId, productId = productId) }

    private fun change(address: String, f: (ManagedDevice) -> ManagedDevice) =
        rows.update { m -> m[address]?.let { m + (address to f(it)) } ?: m }
}
