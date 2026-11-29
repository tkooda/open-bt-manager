package com.ionecho.openbtmanager.feature.reconnect

import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.ReconnectMode
import com.ionecho.openbtmanager.core.data.Transport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch

/**
 * BLE keep-alive: while a managed LE or dual device with keep-alive on is connected, [hold]
 * keeps our GATT client open, whatever the reconnect mode, and runs again every keep-alive
 * interval of the device. Not during a manual-disconnect hold.
 * When a hold ends, [unhold] closes the client unless Auto reconnect still wants it.
 */
class KeepAliveController(
    private val devices: Flow<List<ManagedDevice>>,
    private val connected: Flow<Set<String>>,
    private val scope: CoroutineScope,
    /** Writes one log line: type, detail, address. */
    private val log: (String, String, String?) -> Unit,
    private val hold: (ManagedDevice) -> Unit,
    private val unhold: (String, Boolean) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Emits once a minute; each emission re-checks which holds are due. */
    private val tick: Flow<Unit> = flow { while (true) { emit(Unit); delay(TICK_MS) } },
) {
    fun start(): Job = scope.launch {
        var held = emptySet<String>()
        val armedAt = mutableMapOf<String, Long>()
        combine(devices, connected, tick) { all, up, _ -> all to up }.collect { (all, up) ->
            val now = clock()
            val byAddress = all.associateBy { it.address }
            val wanted = all.filter { it.address in up && holdsLink(it, now) }.map { it.address }.toSet()
            for (address in held - wanted) {
                val device = byAddress[address]
                log("keep_alive", "hold ended: ${endReason(device, address in up, now)}", address)
                unhold(address, device == null || !device.managed || device.reconnectMode != ReconnectMode.AUTO)
            }
            for (address in wanted - held) {
                log("keep_alive", "link up with keep-alive on: holding our GATT client open", address)
                armedAt[address] = now
                hold(byAddress.getValue(address))
            }
            for (address in wanted.intersect(held)) {
                val device = byAddress.getValue(address)
                if (now - armedAt.getValue(address) >= device.keepAlive * 60_000L) {
                    armedAt[address] = now
                    log("keep_alive", "every ${device.keepAlive} min: holding our GATT client open again", address)
                    hold(device)
                }
            }
            armedAt.keys.retainAll(wanted)
            held = wanted
        }
    }

    private fun endReason(device: ManagedDevice?, up: Boolean, now: Long): String = when {
        device == null || !device.managed -> "device unmanaged"
        device.keepAlive <= 0 -> "keep-alive off"
        inManualHold(device, now) -> "manual disconnect"
        !up -> "link down"
        else -> "not an LE device"
    }
}

/** True when keep-alive should hold the BLE link of [device] at [now]. */
fun holdsLink(device: ManagedDevice, now: Long): Boolean =
    device.managed && device.keepAlive > 0 && device.transport != Transport.CLASSIC && !inManualHold(device, now)

/** True when keep-alive should reconnect [device] at once after a drop the user did not cause. */
fun keepAliveReconnects(device: ManagedDevice, trigger: Trigger): Boolean =
    device.managed && device.keepAlive > 0 && device.transport == Transport.CLASSIC && trigger == Trigger.ACL_DISCONNECTED

private fun inManualHold(device: ManagedDevice, now: Long): Boolean {
    val at = device.manualDisconnectAt ?: return false
    return now - at in 0 until ReconnectEngine.HOLD_MS
}

private const val TICK_MS = 60_000L

/** Keep-alive intervals the user can pick, in minutes; 0 is Off. */
val KEEP_ALIVE_CHOICES = listOf(0, 1, 5, 15, 30)
