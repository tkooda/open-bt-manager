package com.ionecho.openbtmanager.feature.remap

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import com.ionecho.openbtmanager.core.data.InputKind
import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.RemapBinding
import com.ionecho.openbtmanager.privileged.Capabilities
import com.ionecho.openbtmanager.privileged.InputListener
import com.ionecho.openbtmanager.privileged.InputNode
import com.ionecho.openbtmanager.privileged.PrivilegedBackend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Root input grab for motion remaps. A managed device is grabbed (EVIOCGRAB through the
 * privileged service) while it is connected, has an enabled MOTION binding, input grab
 * works, the accessibility service runs and no button capture is open. While grabbed, its
 * events go to [Remapper.onInput]; unmatched keys are injected again through the service,
 * unmatched scroll, movement and mouse buttons are dropped. Grabs end on disconnect,
 * unmanage, bindings removed, and when the service goes away. Log lines: type, detail, address.
 */
class InputGrabber(
    private val backend: PrivilegedBackend,
    private val capabilities: StateFlow<Capabilities>,
    devices: Flow<List<ManagedDevice>>,
    bindings: Flow<List<RemapBinding>>,
    private val connected: StateFlow<Set<String>>,
    private val remapper: Remapper,
    private val scope: CoroutineScope,
    private val log: (String, String, String?) -> Unit,
) {
    private class Node(val translator: EvdevTranslator = EvdevTranslator()) {
        var unknownLogged = 0
    }

    /** One key to inject again, with the meta state of the keys held with it. */
    private class Injection(val address: String, val keyCode: Int, val down: Boolean, val meta: Int)

    /** One grabbed device: its nodes by path, and keys injected down but not yet up. */
    private class Active {
        val nodes = HashMap<String, Node>()
        val held = LinkedHashSet<Int>()
        var dropLogged = false

        val meta: Int get() = held.fold(0) { m, key -> m or LinuxKeys.metaOf(key) }
    }

    private val devices: StateFlow<List<ManagedDevice>> = devices.stateIn(scope, SharingStarted.Eagerly, emptyList())
    private val bindings: StateFlow<List<RemapBinding>> = bindings.stateIn(scope, SharingStarted.Eagerly, emptyList())
    private val handler = Handler(Looper.getMainLooper())
    private val retry = MutableStateFlow(0)
    private val inject = Channel<Injection>(Channel.UNLIMITED)

    /** Main thread only. */
    private val active = HashMap<String, Active>()

    fun start() {
        val wanted = combine(this.devices, this.bindings, connected, capabilities, remapper.serviceRunning) { devs, list, up, caps, running ->
            if (!caps.canGrabInput || !running) {
                emptyMap()
            } else {
                val motion = list.filter { it.enabled && it.inputKind == InputKind.MOTION }.map { it.deviceAddress }.toSet()
                devs.filter { it.managed && it.hasInputIdentity && it.address in up && it.address in motion }.associateBy { it.address }
            }
        }
        scope.launch(Dispatchers.Main) {
            combine(wanted, remapper.capturingState, retry) { w, capturing, _ -> if (capturing) emptyMap() else w }
                .distinctUntilChanged()
                .conflate()
                .collect { reconcile(it) }
        }
        scope.launch {
            // One at a time, in order.
            for (i in inject) {
                val result = backend.injectKey(i.keyCode, if (i.down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, i.meta)
                if (!result.ok) log("grab_inject", "${KeyEvent.keyCodeToString(i.keyCode)}: ${result.text}", i.address)
            }
        }
    }

    /** Input node of a connected managed device with a learned identity, for the grab probe. */
    suspend fun probePath(): String? {
        val up = connected.value
        val candidates = devices.value.filter { it.managed && it.hasInputIdentity && it.address in up }
        if (candidates.isEmpty()) return null
        val nodes = backend.listInputDevices().getOrNull() ?: return null
        return candidates.firstNotNullOfOrNull { d -> nodes.firstOrNull { d.matches(it) }?.path }
    }

    private suspend fun reconcile(wanted: Map<String, ManagedDevice>) {
        for (address in active.keys - wanted.keys) release(address)
        for ((address, device) in wanted) {
            if (address !in active) grab(device)
        }
    }

    private suspend fun grab(device: ManagedDevice) {
        val address = device.address
        var paths: List<String> = emptyList()
        for (attempt in 1..FIND_ATTEMPTS) {
            val nodes = backend.listInputDevices().getOrElse {
                log("grab", "error: listInputDevices: ${it.javaClass.simpleName}: ${it.message}", address)
                return
            }
            // One device can have several nodes with the same name and ids.
            paths = nodes.filter { device.matches(it) }.map { it.path }
            if (paths.isNotEmpty()) break
            if (attempt < FIND_ATTEMPTS) delay(FIND_DELAY_MS)
        }
        if (paths.isEmpty()) {
            log("grab", "error: no input node named \"${device.inputDeviceName}\"", address)
            return
        }
        val a = Active()
        active[address] = a
        for (path in paths) {
            val node = Node()
            a.nodes[path] = node
            val result = backend.grabInput(path, listener(address, path))
            log("grab", "$path: ${result.text}", address)
            if (!result.ok) a.nodes.remove(path)
        }
        if (a.nodes.isEmpty()) {
            active.remove(address)
        } else {
            log("grab", "while grabbed, scroll, movement and mouse buttons without a remap are dropped; other keys are passed on", address)
        }
    }

    private suspend fun release(address: String) {
        val a = active.remove(address) ?: return
        liftHeld(address, a)
        for (path in a.nodes.keys) {
            log("grab_release", "$path: ${backend.releaseInput(path).text}", address)
        }
    }

    private fun listener(address: String, path: String) = object : InputListener {
        override fun onEvents(events: LongArray) {
            handler.post { onEvents(address, path, events) }
        }

        override fun onClosed(reason: String) {
            handler.post {
                log("grab_release", "closed: $reason", address)
                val a = active[address] ?: return@post
                a.nodes.remove(path)
                if (a.nodes.isEmpty()) {
                    active.remove(address)
                    liftHeld(address, a)
                    // Grab again if still wanted, e.g. the node came back.
                    scope.launch {
                        delay(RETRY_DELAY_MS)
                        retry.value++
                    }
                }
            }
        }
    }

    private fun onEvents(address: String, path: String, events: LongArray) {
        val a = active[address] ?: return
        val node = a.nodes[path] ?: return
        for (input in node.translator.translate(events)) {
            if (remapper.onInput(address, input.kind, input.code, input.down, input.timeMs, input.repeat)) continue
            when (input.kind) {
                InputKind.KEY -> {
                    if (input.down) a.held += input.code else a.held -= input.code
                    inject.trySend(Injection(address, input.code, input.down, a.meta))
                }
                InputKind.MOTION -> if (!a.dropLogged) {
                    a.dropLogged = true
                    log("grab_drop", "${MotionCode.describe(input.code)} has no remap and is dropped while grabbed", address)
                }
            }
        }
        val unknown = node.translator.unknownKeys
        if (unknown.size > node.unknownLogged) {
            node.unknownLogged = unknown.size
            log("grab_drop", "Linux key code(s) ${unknown.joinToString()} have no Android keycode and are dropped", address)
        }
    }

    /** Sends up for keys injected down, so none stay pressed after the grab ends. */
    private fun liftHeld(address: String, a: Active) {
        val keys = a.held.toList()
        for (key in keys) {
            a.held -= key
            inject.trySend(Injection(address, key, false, a.meta))
        }
    }

    private fun ManagedDevice.matches(node: InputNode) = matchesInput(node.name, node.vendor, node.product)

    private companion object {
        const val FIND_ATTEMPTS = 5
        const val FIND_DELAY_MS = 1_000L
        const val RETRY_DELAY_MS = 2_000L
    }
}
