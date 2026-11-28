package com.ionecho.openbtmanager.privileged

/** One privileged ability. [key] is the probe name and the stored row key. */
enum class Capability(val key: String) {
    CONNECT_HID_HOST("hid_host"),
    CONNECT_A2DP("a2dp"),
    CONNECT_HEADSET("headset"),
    INJECT_KEYS("inject_keys"),
    READ_RAW_INPUT("raw_input"),
    GRAB_INPUT("grab_input"),
    READ_SYSTEM_BATTERY("system_battery"),
    DUMP_BLUETOOTH("dump_bluetooth"),
    ;

    companion object {
        fun ofKey(key: String): Capability? = entries.firstOrNull { it.key == key }
    }
}

/** BluetoothProfile ids used over the service interface. */
object ProfileId {
    const val HEADSET = 1
    const val A2DP = 2

    /** BluetoothProfile.HID_HOST, a system API constant. */
    const val HID_HOST = 4

    /** BluetoothProfile.CONNECTION_POLICY_ALLOWED. */
    const val POLICY_ALLOWED = 100
}

/** Result line from the service: [ok] when [text] starts with "ok". */
data class PrivResult(val ok: Boolean, val text: String) {
    /** The integer after "ok ", e.g. a battery level. */
    val intValue: Int? get() = if (ok) text.removePrefix("ok").trim().substringBefore(' ').toIntOrNull() else null

    companion object {
        fun of(text: String?): PrivResult = when {
            text == null -> PrivResult(false, "error: null result")
            else -> PrivResult(text.startsWith("ok"), text)
        }

        fun error(text: String) = PrivResult(false, "error: $text")
    }
}

/**
 * Probe results combined with the backend state. A capability is usable only while the
 * backend is ready. [results] holds the last probe per capability (cached or fresh).
 */
data class Capabilities(
    val uid: Int? = null,
    val results: Map<Capability, Boolean> = emptyMap(),
) {
    val ready: Boolean get() = uid != null

    fun can(capability: Capability): Boolean = when (capability) {
        // Only root can open and grab /dev/input nodes for now.
        Capability.READ_RAW_INPUT, Capability.GRAB_INPUT -> uid == 0 && results[capability] == true
        else -> ready && results[capability] == true
    }

    val canConnectHidHost get() = can(Capability.CONNECT_HID_HOST)
    val canConnectA2dp get() = can(Capability.CONNECT_A2DP)
    val canConnectHeadset get() = can(Capability.CONNECT_HEADSET)
    val canInjectKeys get() = can(Capability.INJECT_KEYS)
    val canReadRawInput get() = can(Capability.READ_RAW_INPUT)
    val canGrabInput get() = can(Capability.GRAB_INPUT)
    val canReadSystemBattery get() = can(Capability.READ_SYSTEM_BATTERY)
    val canDumpBluetooth get() = can(Capability.DUMP_BLUETOOTH)

    /** For display only: 0 public APIs, 1 Shizuku as shell, 2 Shizuku as root. */
    val tier: Int get() = when (uid) {
        null -> 0
        0 -> 2
        else -> 1
    }
}
