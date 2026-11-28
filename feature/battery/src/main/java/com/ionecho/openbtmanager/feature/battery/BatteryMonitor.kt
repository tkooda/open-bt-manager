package com.ionecho.openbtmanager.feature.battery

import android.bluetooth.BluetoothProfile
import android.content.Context
import com.ionecho.openbtmanager.core.bluetooth.BluetoothRepository
import com.ionecho.openbtmanager.core.bluetooth.BtEvent
import com.ionecho.openbtmanager.core.data.BatterySample
import com.ionecho.openbtmanager.core.data.BatterySampleDao
import com.ionecho.openbtmanager.core.data.ManagedDeviceDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Records battery levels the devices send: 0x2A19 notifications on our GATT sessions and
 * the system BATTERY_LEVEL_CHANGED broadcast. When a profile connects, [systemLevel] may return
 * the level the Bluetooth stack already holds (no request to the device); it is recorded as a
 * system value. Never polls. Only managed devices are recorded. Raises one low-battery alert per
 * discharge cycle.
 */
class BatteryMonitor(
    context: Context,
    private val bluetooth: BluetoothRepository,
    private val devices: ManagedDeviceDao,
    private val samples: BatterySampleDao,
    private val notifier: BatteryNotifier,
    private val scope: CoroutineScope,
    private val log: (String, String, String?) -> Unit,
    private val onSample: () -> Unit,
    private val systemLevel: suspend (String) -> Int? = { null },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val alerts = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val mutex = Mutex()

    fun start(): Job = scope.launch {
        launch {
            bluetooth.events.filterIsInstance<BtEvent.ProfileConnectionChanged>()
                .filter { it.state == BluetoothProfile.STATE_CONNECTED }
                .collect { event ->
                    if (devices.get(event.address)?.managed != true) return@collect
                    val percent = systemLevel(event.address) ?: return@collect
                    onLevel(event.address, percent, SOURCE_SYSTEM)
                }
        }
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
        onSample()
        val wasAlerted = address in alerted()
        val step = lowBatteryStep(wasAlerted, percent, device.batteryAlertPct)
        if (step.alerted != wasAlerted) {
            alerts.edit().putStringSet(KEY_ALERTED, if (step.alerted) alerted() + address else alerted() - address).apply()
        }
        if (step.notify) {
            log("battery_low", "$percent% is at or below the ${device.batteryAlertPct}% threshold", address)
            notifier.lowBattery(device, percent)
        } else if (wasAlerted && !step.alerted) {
            log("battery_alert_rearmed", "$percent% is above ${device.batteryAlertPct + REARM_MARGIN}%", address)
        }
    }

    private fun alerted(): Set<String> = alerts.getStringSet(KEY_ALERTED, null).orEmpty()

    companion object {
        const val CATEGORY = "battery"
        const val SOURCE_GATT = "gatt"
        const val SOURCE_SYSTEM = "system"
        private const val PREFS = "battery_alert"
        private const val KEY_ALERTED = "alerted"
    }
}
