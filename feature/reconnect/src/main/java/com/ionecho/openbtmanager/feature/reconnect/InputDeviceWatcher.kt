package com.ionecho.openbtmanager.feature.reconnect

import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import com.ionecho.openbtmanager.core.bluetooth.BluetoothRepository
import com.ionecho.openbtmanager.core.data.ManagedDeviceDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Confirms a reconnect by the InputDevice appearing. Matches managed devices by name (the
 * learned input device name, the Bluetooth name or the alias), stores vendor and product ids,
 * and tells [engine].
 */
class InputDeviceWatcher(
    context: Context,
    private val dao: ManagedDeviceDao,
    private val bluetooth: BluetoothRepository,
    private val engine: ReconnectEngine,
    private val scope: CoroutineScope,
    private val log: (String, String, String?) -> Unit,
) {
    private val input = context.applicationContext.getSystemService(InputManager::class.java)

    fun start() {
        input?.registerInputDeviceListener(
            object : InputManager.InputDeviceListener {
                override fun onInputDeviceAdded(deviceId: Int) = added(deviceId)
                override fun onInputDeviceRemoved(deviceId: Int) = Unit
                override fun onInputDeviceChanged(deviceId: Int) = Unit
            },
            Handler(Looper.getMainLooper()),
        )
    }

    private fun added(id: Int) {
        val device = input?.getInputDevice(id) ?: return
        if (device.isVirtual || !device.isExternal) return
        val name = device.name
        scope.launch {
            val bonded = bluetooth.bondedDevices.value
            val match = dao.observeAll().first().firstOrNull { m ->
                m.managed && (
                    m.inputDeviceName == name || m.displayName == name ||
                        bonded.any { it.address == m.address && (it.name == name || it.alias == name) }
                    )
            } ?: return@launch
            val detail = String.format(
                Locale.ROOT,
                "InputDevice '%s' id=%d vendor=0x%04x product=0x%04x sources=0x%x",
                name, id, device.vendorId, device.productId, device.sources,
            )
            log("input_device", "appeared: $detail", match.address)
            dao.setInputDevice(match.address, name, device.vendorId, device.productId)
            engine.onInputDevice(match.address, "input ready: '$name'")
        }
    }
}
