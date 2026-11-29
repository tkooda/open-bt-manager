package com.ionecho.openbtmanager.feature.reconnect

import com.ionecho.openbtmanager.core.bluetooth.AdapterState
import com.ionecho.openbtmanager.core.bluetooth.BluetoothRepository
import com.ionecho.openbtmanager.core.bluetooth.BtEvent
import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.ManagedDeviceDao
import com.ionecho.openbtmanager.core.data.ReconnectMode
import com.ionecho.openbtmanager.core.data.Transport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class Trigger { PRESENCE_APPEARED, ACL_DISCONNECTED, BT_ON, BOOT, USER_CONNECT }

/** Result of one strategy attempt. */
enum class Outcome {
    /** The link may come up; wait for it and retry on backoff. */
    PENDING,

    /** The user has to finish the connect (notification or system screen); stop retrying. */
    HANDED_TO_USER,

    /** The attempt failed; retry on backoff. */
    FAILED,
}

/** One way to bring a link up. */
interface ReconnectStrategy {
    val name: String

    /** Starts attempt number [attempt] for [device]. [interactive] is true when the user is in the app. */
    suspend fun attempt(device: ManagedDevice, attempt: Int, interactive: Boolean): Outcome

    /** Forces the link to [address] down. True when this strategy issued a real disconnect. */
    suspend fun disconnect(address: String): Boolean = false

    /** Drops anything held for [address] (unmanage, mode Off, user disconnect). */
    fun release(address: String) {}

    /** Bluetooth turned off: drop all held sessions. */
    fun onBluetoothOff() {}
}

/**
 * Decides when to reconnect managed devices and runs the backoff. Retries follow [backoffMs]
 * (attempt, wait, attempt, ...) and stop when the link is up or the list is used up; the next
 * trigger starts again. Never runs while the device is connected or within [HOLD_MS] of a
 * manual disconnect. Only managed devices with mode other than Off, except [userConnect] and
 * keep-alive reconnects of classic devices after an ACL drop.
 */
class ReconnectEngine(
    private val bluetooth: BluetoothRepository,
    private val devices: ManagedDeviceDao,
    private val chooser: StrategyChooser,
    private val scope: CoroutineScope,
    /** Writes one log line: type, detail, address. */
    private val log: (String, String, String?) -> Unit,
    /** Called when the backoff ran out without a link. */
    private val onGiveUp: (ManagedDevice) -> Unit = {},
    /** Called with the address when a device becomes connected. */
    private val onConnected: (String) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
    private val backoffMs: List<Long> = BACKOFF_MS,
) {
    private val jobs = HashMap<String, Job>()
    private val lastTrigger = HashMap<String, Pair<Trigger, Long>>()

    /** Follows ACL disconnects and adapter state. */
    fun start(): Job = scope.launch {
        launch {
            var known = emptySet<String>()
            bluetooth.connectedAddresses.collect { now ->
                (now - known).forEach(onConnected)
                known = now
            }
        }
        bluetooth.events.collect { event ->
            when (event) {
                is BtEvent.AclDisconnected -> handle(Trigger.ACL_DISCONNECTED, event.address, null, false, quietIfUnmanaged = true)
                is BtEvent.AdapterStateChanged -> when (event.state) {
                    AdapterState.ON -> triggerAllNow(Trigger.BT_ON)
                    AdapterState.TURNING_OFF, AdapterState.OFF -> bluetoothOff()
                    else -> Unit
                }
                else -> Unit
            }
        }
    }

    fun trigger(trigger: Trigger, address: String) {
        scope.launch { handle(trigger, address, null, false) }
    }

    /** Fires [trigger] for every managed device with mode other than Off. */
    fun triggerAll(trigger: Trigger) {
        scope.launch { triggerAllNow(trigger) }
    }

    /**
     * The user asked to connect [address]. Works for any device: [fallback] is used when the
     * device has no stored row. Clears the manual-disconnect hold.
     */
    fun userConnect(address: String, fallback: ManagedDevice?, interactive: Boolean = true) {
        scope.launch { handle(Trigger.USER_CONNECT, address, fallback, interactive) }
    }

    /** Connect request for every managed device with mode other than Off (e.g. the tile). */
    fun userConnectAll(source: String) {
        scope.launch {
            val targets = devices.observeAll().first().filter { it.managed && it.reconnectMode != ReconnectMode.OFF }
            log("reconnect_all", "$source: ${targets.size} device(s)", null)
            targets.forEach { handle(Trigger.USER_CONNECT, it.address, it, false) }
        }
    }

    /** The user disconnected [address]: hold reconnects for [HOLD_MS] and drop our sessions. */
    fun userDisconnect(address: String, transport: Transport) {
        scope.launch {
            devices.setManualDisconnectAt(address, clock())
            cancel(address)
            log("manual_disconnect", "holding reconnects for ${HOLD_MS / 60_000} min", address)
            var forced = false
            for (strategy in chooser.all) {
                if (strategy.disconnect(address)) forced = true
            }
            chooser.all.forEach { it.release(address) }
            if (transport != Transport.LE && !forced) {
                log(
                    "manual_disconnect",
                    "Tier 0 cannot force-disconnect classic profiles; the link stays up until the device or system drops it",
                    address,
                )
            }
        }
    }

    /** Stops any run for [address] and drops sessions, e.g. on unmanage or mode Off. */
    fun stop(address: String, reason: String) {
        cancel(address)
        log("stop", reason, address)
        chooser.all.forEach { it.release(address) }
    }

    /** An InputDevice for [address] appeared. Logs the time since the last trigger. */
    fun onInputDevice(address: String, detail: String) {
        val last = synchronized(jobs) { lastTrigger[address] }
        val since = last?.let { " ${clock() - it.second} ms after ${it.first}" }.orEmpty()
        log("input_ready", "$detail$since", address)
    }

    private suspend fun triggerAllNow(trigger: Trigger) {
        val targets = devices.observeAll().first().filter { it.managed && it.reconnectMode != ReconnectMode.OFF }
        log("trigger_all", "$trigger: ${targets.size} device(s)", null)
        targets.forEach { handle(trigger, it.address, it, false) }
    }

    private fun bluetoothOff() {
        val running = synchronized(jobs) { jobs.values.toList().also { jobs.clear() } }
        running.forEach { it.cancel() }
        log("bluetooth_off", "cancelled ${running.size} run(s), dropping sessions", null)
        chooser.all.forEach { it.onBluetoothOff() }
    }

    private fun cancel(address: String) {
        synchronized(jobs) { jobs.remove(address) }?.cancel()
    }

    private suspend fun handle(
        trigger: Trigger,
        address: String,
        given: ManagedDevice?,
        interactive: Boolean,
        quietIfUnmanaged: Boolean = false,
    ) {
        val stored = devices.get(address)
        val device = stored ?: given
        if (trigger == Trigger.USER_CONNECT) {
            if (device == null) {
                log("skip", "$trigger: unknown device", address)
                return
            }
            if (stored?.manualDisconnectAt != null) {
                devices.setManualDisconnectAt(address, null)
                log("hold_cleared", "manual-disconnect hold cleared by user connect", address)
            }
        } else {
            if (device == null || !device.managed) {
                if (!quietIfUnmanaged) log("skip", "$trigger: device not managed", address)
                return
            }
            val keepAlive = keepAliveReconnects(device, trigger)
            if (device.reconnectMode == ReconnectMode.OFF && !keepAlive) {
                log("skip", "$trigger: reconnect mode OFF", address)
                return
            }
            val last = device.manualDisconnectAt
            val now = clock()
            if (last != null && now - last in 0 until HOLD_MS) {
                log("skip", "$trigger: manual disconnect ${(now - last) / 1000}s ago, holding for ${HOLD_MS / 60_000} min", address)
                return
            }
            if (keepAlive) log("keep_alive", "$trigger not caused by the user: reconnecting now (keep-alive on)", address)
        }
        if (address in bluetooth.connectedAddresses.value) {
            log("skip", "$trigger: already connected", address)
            return
        }
        val choice = chooser.choose(device, trigger, interactive)
        val strategy = choice.strategy
        if (strategy == null) {
            log("skip", "$trigger: ${choice.reason}", address)
            return
        }
        synchronized(jobs) {
            val running = jobs[address]
            if (running != null && running.isActive) {
                if (trigger != Trigger.USER_CONNECT) {
                    log("skip", "$trigger: reconnect already running", address)
                    return
                }
                running.cancel()
            }
            lastTrigger[address] = trigger to clock()
            log("trigger", "$trigger -> ${strategy.name} (${choice.reason})", address)
            jobs[address] = scope.launch { run(device, trigger, strategy, interactive) }
        }
    }

    private suspend fun run(device: ManagedDevice, trigger: Trigger, strategy: ReconnectStrategy, interactive: Boolean) {
        val address = device.address
        val startedAt = clock()
        for ((i, waitMs) in backoffMs.withIndex()) {
            val n = i + 1
            log("attempt", "attempt $n/${backoffMs.size} via ${strategy.name} at +${clock() - startedAt} ms", address)
            val outcome = try {
                strategy.attempt(device, n, interactive)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("attempt_error", "${e.javaClass.simpleName}: ${e.message}", address)
                Outcome.FAILED
            }
            when (outcome) {
                Outcome.HANDED_TO_USER -> {
                    log("handed_to_user", "${strategy.name}: waiting for the user to connect", address)
                    return
                }
                Outcome.FAILED -> log("attempt_failed", "attempt $n failed", address)
                Outcome.PENDING -> Unit
            }
            log("wait", "waiting ${waitMs / 1000}s for the link", address)
            val up = withTimeoutOrNull(waitMs) { bluetooth.connectedAddresses.first { address in it } }
            if (up != null) {
                log("success", "connected ${clock() - startedAt} ms after $trigger (attempt $n)", address)
                return
            }
        }
        log("give_up", "no link after ${backoffMs.size} attempts over ${(clock() - startedAt) / 1000}s; waiting for the next trigger", address)
        onGiveUp(device)
    }

    companion object {
        val BACKOFF_MS = listOf(2_000L, 5_000L, 15_000L, 60_000L)
        const val HOLD_MS = 5 * 60 * 1000L
    }
}
