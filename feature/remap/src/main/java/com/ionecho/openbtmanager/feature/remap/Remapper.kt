package com.ionecho.openbtmanager.feature.remap

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import com.ionecho.openbtmanager.core.data.InputKind
import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.RemapBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn

/**
 * Matches inputs from managed devices against their bindings and runs the actions through
 * the attached [ActionRunner]. Works only while the accessibility service is attached.
 * All calls are on the main thread. Log lines: type, detail, address.
 */
class Remapper(
    bindings: Flow<List<RemapBinding>>,
    devices: Flow<List<ManagedDevice>>,
    scope: CoroutineScope,
    private val log: (String, String, String?) -> Unit,
) {
    private val bindings: StateFlow<List<RemapBinding>> = bindings.stateIn(scope, SharingStarted.Eagerly, emptyList())
    private val devices: StateFlow<List<ManagedDevice>> = devices.stateIn(scope, SharingStarted.Eagerly, emptyList())
    private val matcher = BindingMatcher()
    private val handler = Handler(Looper.getMainLooper())
    private val tick = Runnable { handle(matcher.onTick(SystemClock.uptimeMillis())) }
    private var runner: ActionRunner? = null

    private val _serviceRunning = MutableStateFlow(false)

    /** True while the accessibility service is connected. */
    val serviceRunning: StateFlow<Boolean> = _serviceRunning.asStateFlow()

    /** True when a managed device has an enabled binding; the service filters keys only then. */
    val active: Flow<Boolean> = combine(this.bindings, this.devices) { list, devs ->
        val managed = devs.filter { it.managed }.map { it.address }.toSet()
        list.any { it.enabled && it.deviceAddress in managed }
    }.distinctUntilChanged()

    /** Package of the app in front, from window state events. */
    var foregroundPackage: String? = null

    private val _capturing = MutableStateFlow(false)

    /** True while the in-app capture screen records a button; inputs then pass through. */
    var capturing: Boolean
        get() = _capturing.value
        set(value) {
            _capturing.value = value
        }

    /** [capturing] as a flow; the input grab lets go while capturing. */
    val capturingState: StateFlow<Boolean> = _capturing.asStateFlow()

    fun attach(runner: ActionRunner) {
        this.runner = runner
        _serviceRunning.value = true
    }

    fun detach() {
        runner = null
        handler.removeCallbacks(tick)
        _serviceRunning.value = false
    }

    /** Key from the accessibility key filter. Returns true when the event is consumed. */
    fun onKeyEvent(event: KeyEvent): Boolean {
        if (capturing) return false
        val device = event.device ?: return false
        if (device.isVirtual) return false
        val managed = devices.value.firstOrNull {
            it.managed && it.matchesInput(device.name, device.vendorId, device.productId)
        } ?: return false
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> onInput(managed.address, InputKind.KEY, event.keyCode, true, event.eventTime, event.repeatCount > 0)
            KeyEvent.ACTION_UP -> onInput(managed.address, InputKind.KEY, event.keyCode, false, event.eventTime)
            else -> false
        }
    }

    /**
     * Entry for every remappable input of the managed device at [address]: keys from the
     * accessibility filter, and motion inputs ([InputKind.MOTION] with a [MotionCode] code)
     * from the root input grab. A momentary motion input (scroll, move) is one down followed
     * by one up. [timeMs] is on the SystemClock.uptimeMillis clock. Returns true when the
     * event is consumed.
     */
    fun onInput(address: String, kind: InputKind, code: Int, down: Boolean, timeMs: Long, repeat: Boolean = false): Boolean {
        if (capturing || runner == null) return false
        val result = if (down) {
            matcher.onDown(address, kind, code, timeMs, bindings.value, foregroundPackage, repeat)
        } else {
            matcher.onUp(address, kind, code, timeMs)
        }
        handle(result)
        return result.consume
    }

    private fun handle(result: MatchResult) {
        for (fired in result.fired) {
            val b = fired.binding
            val scope = b.appPackage ?: "global"
            log(
                "match",
                "${inputLabel(b.inputKind, b.code)} ${fired.pressType.name.lowercase()} ($scope) -> ${b.actionType}",
                b.deviceAddress,
            )
            val runner = runner
            if (runner == null) log("action", "${b.actionType}: error: service not running", b.deviceAddress) else runner.run(b)
        }
        handler.removeCallbacks(tick)
        result.nextDeadline?.let { handler.postAtTime(tick, it) }
    }
}

/** Name of an input: the keycode name for keys, a [MotionCode] description for motion. */
fun inputLabel(kind: InputKind, code: Int): String = when (kind) {
    InputKind.KEY -> KeyEvent.keyCodeToString(code)
    InputKind.MOTION -> MotionCode.describe(code)
}
