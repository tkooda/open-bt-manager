package com.ionecho.openbtmanager.feature.battery

import com.ionecho.openbtmanager.core.bluetooth.BluetoothRepository
import com.ionecho.openbtmanager.core.bluetooth.BtEvent
import com.ionecho.openbtmanager.core.data.BatterySample
import com.ionecho.openbtmanager.core.data.BatterySampleDao
import com.ionecho.openbtmanager.core.data.ManagedDeviceDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Records battery levels the devices send: 0x2A19 notifications on our GATT sessions and
 * the system BATTERY_LEVEL_CHANGED broadcast. Never reads the level on its own. Only managed
 * devices are recorded.
 */
class BatteryMonitor(
    private val bluetooth: BluetoothRepository,
    private val devices: ManagedDeviceDao,
    private val samples: BatterySampleDao,
    private val scope: CoroutineScope,
    private val log: (String, String, String?) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    fun start(): Job = scope.launch {
        bluetooth.events.filterIsInstance<BtEvent.BatteryLevelChanged>().collect {
            onLevel(it.address, it.percent, SOURCE_SYSTEM)
        }
    }

    /** A Battery Level value the device pushed over GATT. */
    fun onGattValue(address: String, value: ByteArray) {
        val percent = parseBatteryLevel(value)
        if (percent == null) {
            log("battery_invalid", "ignored 0x2A19 value [${value.joinToString(" ") { "%02X".format(it) }}]", address)
            return
        }
        scope.launch { onLevel(address, percent, SOURCE_GATT) }
    }

    private suspend fun onLevel(address: String, percent: Int, source: String) = mutex.withLock {
        val device = devices.get(address)
        if (device?.managed != true) return@withLock
        samples.record(BatterySample(address, clock(), percent, source))
        log("battery_sample", "$percent% from $source", address)
    }

    companion object {
        const val CATEGORY = "battery"
        const val SOURCE_GATT = "gatt"
        const val SOURCE_SYSTEM = "system"
    }
}
