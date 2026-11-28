package com.ionecho.openbtmanager.reconnect

import android.content.Context
import com.ionecho.openbtmanager.AppContainer
import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.ReconnectMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Follows managed devices: starts the keeper service while any device is watched, and stops
 * reconnects (closing GATT) for a device that is unmanaged or set to Off.
 */
class ReconnectCoordinator(private val context: Context, private val container: AppContainer) {
    fun start(): Job = container.appScope.launch {
        var previous = emptyMap<String, ManagedDevice>()
        container.database.managedDeviceDao().observeAll().collect { all ->
            val watched = all.filter(::isWatched).associateBy { it.address }
            for (address in previous.keys - watched.keys) {
                val now = all.firstOrNull { it.address == address }
                container.reconnect.stop(address, if (now?.managed == true) "reconnect mode OFF" else "device unmanaged")
            }
            if (watched.isNotEmpty() && previous.isEmpty()) {
                DeviceKeeperService.start(context, container, watched.size)
            }
            previous = watched
        }
    }
}

/** A device the keeper watches: managed, with reconnect mode Auto or Notify. */
fun isWatched(device: ManagedDevice): Boolean = device.managed && device.reconnectMode != ReconnectMode.OFF
