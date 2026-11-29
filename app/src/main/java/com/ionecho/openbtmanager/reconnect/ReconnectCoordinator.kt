package com.ionecho.openbtmanager.reconnect

import android.content.Context
import android.content.IntentSender
import android.os.Build
import com.ionecho.openbtmanager.AppContainer
import com.ionecho.openbtmanager.core.bluetooth.AdapterState
import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.ReconnectMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Follows managed devices: starts the keeper service while any device needs it, observes
 * presence of watched devices, and stops reconnects (closing GATT) and presence observation
 * for a device that is unmanaged or set to Off. Associations are kept.
 */
class ReconnectCoordinator(private val context: Context, private val container: AppContainer) {
    private val dao get() = container.database.managedDeviceDao()
    private val presence get() = container.presence

    fun start(): Job = container.appScope.launch {
        launch {
            // Re-arm presence when Bluetooth comes back while the process is alive.
            container.bluetooth.adapterState.drop(1).filter { it == AdapterState.ON }.collect { rearm("Bluetooth on") }
        }
        var previous = emptyMap<String, ManagedDevice>()
        var keeperNeeded = false
        combine(dao.observeAll(), container.settingsState.map { it.keepRunning }.distinctUntilChanged()) { all, keepRunning ->
            all to keepRunning
        }.collect { (all, keepRunning) ->
            val watched = all.filter(::isWatched).associateBy { it.address }
            for ((address, old) in previous - watched.keys) {
                val now = all.firstOrNull { it.address == address }
                container.reconnect.stop(address, if (now?.managed == true) "reconnect mode OFF" else "device unmanaged")
                presence.stopObserving(now ?: old)
            }
            for ((address, device) in watched - previous.keys) {
                if (presence.isAssociated(address)) presence.startObserving(device)
            }
            val kept = all.count(::needsKeeper)
            if (shouldStartKeeper(keepRunning, kept, keeperNeeded)) {
                container.reconnectLog("keeper", "$kept device(s) need the keeper (reconnect or keep-alive)", null)
                DeviceKeeperService.start(context, container, kept)
            }
            keeperNeeded = keepRunning && kept > 0
            previous = watched
        }
    }

    /** Starts presence observation again for every watched device. */
    fun rearm(reason: String): Job = container.appScope.launch {
        val watched = dao.observeAll().first().filter(::isWatched)
        container.reconnectLog("cdm_presence", "re-arming presence for ${watched.size} device(s): $reason", null)
        watched.filter { presence.isAssociated(it.address) }.forEach { presence.startObserving(it) }
    }

    /**
     * Associates [address] with the companion device service, reusing an existing association.
     * [launch] shows the system confirmation dialog from the Activity.
     */
    fun associate(address: String, launch: (IntentSender) -> Unit): Job = container.appScope.launch {
        val device = dao.get(address) ?: return@launch
        val existing = presence.associationId(address)
        if (existing != null || presence.isAssociated(address)) {
            container.reconnectLog("cdm_associate", "reusing existing association${existing?.let { " id=$it" }.orEmpty()}", address)
            associated(address, existing)
            return@launch
        }
        withContext(Dispatchers.Main) {
            presence.associate(device, launch) { id -> container.appScope.launch { associated(address, id) } }
        }
    }

    /** Result of the system association dialog. Below API 33 it is the only success signal. */
    fun onAssociationDialogResult(address: String, ok: Boolean): Job = container.appScope.launch {
        container.reconnectLog(
            "cdm_associate",
            if (ok) "user confirmed the association" else "association dialog dismissed; presence events will not arrive",
            address,
        )
        if (ok && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) associated(address, null)
    }

    private suspend fun associated(address: String, id: Int?) {
        if (id != null) dao.setAssociationId(address, id)
        val device = dao.get(address) ?: return
        if (isWatched(device)) presence.startObserving(device)
    }
}

/** A device the keeper watches: managed, with reconnect mode Auto or Notify. */
fun isWatched(device: ManagedDevice): Boolean = device.managed && device.reconnectMode != ReconnectMode.OFF

/** A device that needs the keeper service: watched, or managed with keep-alive on. */
fun needsKeeper(device: ManagedDevice): Boolean = isWatched(device) || (device.managed && device.keepAlive > 0)

/** True when the keeper service should be started: allowed, needed, and not already requested. */
internal fun shouldStartKeeper(keepRunning: Boolean, needed: Int, alreadyRequested: Boolean): Boolean =
    keepRunning && needed > 0 && !alreadyRequested
