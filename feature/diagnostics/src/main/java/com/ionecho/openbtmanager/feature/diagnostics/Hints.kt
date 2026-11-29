package com.ionecho.openbtmanager.feature.diagnostics

import com.ionecho.openbtmanager.core.data.EventEntry
import com.ionecho.openbtmanager.core.data.InputKind
import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.RemapBinding
import com.ionecho.openbtmanager.core.data.ReconnectMode
import com.ionecho.openbtmanager.core.data.Transport

/** One hint for the device Info tab. [id] is stable and is logged as the event type. */
data class Hint(val id: String, val text: String)

/** What the hint rules look at for one device. */
data class HintInput(
    val managed: ManagedDevice?,
    /** Transport from the stored row or the bonded device type. */
    val transport: Transport,
    /** UUIDs the system reports for the device. */
    val uuids: List<String>,
    /** True when a privileged profile connect is possible for this device now. */
    val canPrivilegedConnect: Boolean,
    val canGrabInput: Boolean,
    val accessibilityRunning: Boolean,
    val bindings: List<RemapBinding>,
    /** This device's event history. */
    val events: List<EventEntry>,
    val now: Long,
)

/** Hints for one device, from data the app already has. Small fixed set; order is display order. */
fun hints(input: HintInput): List<Hint> = buildList {
    val m = input.managed?.takeIf { it.managed }
    if (m != null && input.transport == Transport.CLASSIC && m.reconnectMode == ReconnectMode.AUTO && !input.canPrivilegedConnect) {
        add(Hint(HINT_NEEDS_SHIZUKU, "Auto reconnect of a classic Bluetooth device needs Shizuku. Without it, a tap-to-connect notification is shown instead."))
    }
    if (input.transport != Transport.CLASSIC && noInputAfterGatt(input)) {
        add(Hint(HINT_NO_INPUT, "Connected over BLE but no input device appeared: the system HID service may not attach for this device."))
    }
    if (input.transport != Transport.CLASSIC && onlyClassicUuids(input.uuids)) {
        add(Hint(HINT_PROBABLY_CLASSIC, "The device lists only classic Bluetooth profiles: it is probably classic Bluetooth."))
    }
    val enabled = input.bindings.filter { it.enabled }
    if (enabled.any { it.inputKind == InputKind.MOTION } && !input.canGrabInput) {
        add(Hint(HINT_MOTION_ROOT, "Scroll and pointer remaps need Shizuku running as root."))
    }
    if (enabled.any { it.inputKind == InputKind.KEY } && !input.accessibilityRunning) {
        add(Hint(HINT_ACCESSIBILITY, "Button remaps need the accessibility service. Turn it on in the system Accessibility settings."))
    }
    if (input.events.lastOrNull { it.type == GATT_BATTERY }?.detail?.contains(BATTERY_UNAVAILABLE) == true) {
        add(Hint(HINT_NO_BATTERY, "This device does not send battery updates over BLE."))
    }
    if (m != null && m.keepAlive == 0) {
        idleDropMs(input.events)?.let { ms ->
            add(Hint(HINT_IDLE_DROP, "Disconnects after about ${(ms + 500) / 1000} s idle. Try turning on keep-alive."))
        }
    }
}

/** A GATT connect older than [INPUT_GRACE_MS] and never an input device. */
private fun noInputAfterGatt(input: HintInput): Boolean {
    if (input.managed?.inputDeviceName != null) return false
    if (input.events.any { it.type == INPUT_DEVICE }) return false
    return input.events.any {
        it.type == GATT_STATE && it.detail.startsWith("status=0 ") && it.detail.endsWith("state=connected") &&
            input.now - it.timestamp >= INPUT_GRACE_MS
    }
}

/** True when [uuids] is not empty and every one is a known classic-only profile. */
internal fun onlyClassicUuids(uuids: List<String>): Boolean {
    if (uuids.isEmpty()) return false
    return uuids.all { uuid ->
        val u = uuid.lowercase()
        u.length == 36 && u.startsWith("0000") && u.endsWith("-0000-1000-8000-00805f9b34fb") &&
            u.substring(4, 8).toIntOrNull(16) in CLASSIC_PROFILES
    }
}

// SPP, headset, A2DP source/sink, AVRCP, headset AG, HID, hands-free (and AG), PBAP, MAP, PnP.
private val CLASSIC_PROFILES = setOf(
    0x1101, 0x1108, 0x110A, 0x110B, 0x110C, 0x110E, 0x110F, 0x1112, 0x1124,
    0x111E, 0x111F, 0x112F, 0x1132, 0x1134, 0x1200,
)

const val HINT_NEEDS_SHIZUKU = "hint_needs_shizuku"
const val HINT_NO_INPUT = "hint_no_input_device"
const val HINT_PROBABLY_CLASSIC = "hint_probably_classic"
const val HINT_MOTION_ROOT = "hint_motion_needs_root"
const val HINT_ACCESSIBILITY = "hint_accessibility_off"
const val HINT_NO_BATTERY = "hint_no_battery_updates"
const val HINT_IDLE_DROP = "hint_idle_drop"

/** Event log category for hints. */
const val HINT_CATEGORY = "hint"

private const val GATT_STATE = "gatt_state"
private const val GATT_BATTERY = "gatt_battery"
private const val INPUT_DEVICE = "input_device"
private const val BATTERY_UNAVAILABLE = "battery updates are unavailable"
private const val INPUT_GRACE_MS = 30_000L
