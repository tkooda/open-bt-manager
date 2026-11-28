package com.ionecho.openbtmanager.feature.diagnostics

import com.ionecho.openbtmanager.core.data.EventEntry
import com.ionecho.openbtmanager.core.data.InputKind
import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.PressType
import com.ionecho.openbtmanager.core.data.ReconnectMode
import com.ionecho.openbtmanager.core.data.RemapBinding
import com.ionecho.openbtmanager.core.data.Transport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HintsTest {
    private fun device(transport: Transport, mode: ReconnectMode = ReconnectMode.NOTIFY, keepAlive: Boolean = false, input: String? = null) =
        ManagedDevice(ADDR, displayName = "Pad", transport = transport, reconnectMode = mode, keepAlive = keepAlive, inputDeviceName = input)

    private fun input(
        transport: Transport = Transport.LE,
        managed: ManagedDevice? = device(transport),
        uuids: List<String> = emptyList(),
        canPrivileged: Boolean = false,
        canGrab: Boolean = false,
        accessibility: Boolean = true,
        bindings: List<RemapBinding> = emptyList(),
        events: List<EventEntry> = emptyList(),
    ) = HintInput(managed, transport, uuids, canPrivileged, canGrab, accessibility, bindings, events, NOW)

    private fun ids(i: HintInput) = hints(i).map { it.id }

    private fun ev(t: Long, type: String, detail: String = "", category: String = "reconnect") =
        EventEntry(timestamp = t, deviceAddress = ADDR, category = category, type = type, detail = detail)

    private fun binding(kind: InputKind, enabled: Boolean = true) =
        RemapBinding(deviceAddress = ADDR, inputKind = kind, code = 1, pressType = PressType.SHORT, actionType = "none", enabled = enabled)

    @Test
    fun noHintsForPlainDevice() {
        assertEquals(emptyList<String>(), ids(input()))
    }

    @Test
    fun classicAutoWithoutPrivilegedNeedsShizuku() {
        val auto = device(Transport.CLASSIC, ReconnectMode.AUTO)
        assertEquals(listOf(HINT_NEEDS_SHIZUKU), ids(input(Transport.CLASSIC, auto)))
        assertTrue(ids(input(Transport.CLASSIC, auto, canPrivileged = true)).isEmpty())
        assertTrue(ids(input(Transport.CLASSIC, device(Transport.CLASSIC))).isEmpty())
        assertTrue(ids(input(Transport.CLASSIC, auto.copy(managed = false))).isEmpty())
    }

    @Test
    fun gattConnectWithoutInputDevice() {
        val connected = ev(NOW - 60_000, "gatt_state", "status=0 (success) state=connected")
        assertEquals(listOf(HINT_NO_INPUT), ids(input(events = listOf(connected))))
        assertTrue(ids(input(events = listOf(connected.copy(timestamp = NOW - 1_000)))).isEmpty())
        assertTrue(ids(input(events = listOf(connected, ev(NOW - 59_000, "input_device", "appeared")))).isEmpty())
        assertTrue(ids(input(managed = device(Transport.LE, input = "Pad"), events = listOf(connected))).isEmpty())
        val failed = ev(NOW - 60_000, "gatt_state", "status=133 (GATT_ERROR) state=disconnected")
        assertTrue(ids(input(events = listOf(failed))).isEmpty())
    }

    @Test
    fun onlyClassicUuidsMeansProbablyClassic() {
        val classic = listOf("00001124-0000-1000-8000-00805f9b34fb", "00001200-0000-1000-8000-00805F9B34FB")
        assertEquals(listOf(HINT_PROBABLY_CLASSIC), ids(input(Transport.DUAL, uuids = classic)))
        assertTrue(ids(input(Transport.CLASSIC, uuids = classic)).isEmpty())
        assertTrue(ids(input(uuids = classic + "00001812-0000-1000-8000-00805f9b34fb")).isEmpty())
        assertFalse(onlyClassicUuids(emptyList()))
    }

    @Test
    fun motionBindingsNeedRoot() {
        val motion = listOf(binding(InputKind.MOTION))
        assertEquals(listOf(HINT_MOTION_ROOT), ids(input(bindings = motion)))
        assertTrue(ids(input(bindings = motion, canGrab = true)).isEmpty())
        assertTrue(ids(input(bindings = listOf(binding(InputKind.MOTION, enabled = false)))).isEmpty())
    }

    @Test
    fun keyBindingsNeedAccessibilityService() {
        val keys = listOf(binding(InputKind.KEY))
        assertEquals(listOf(HINT_ACCESSIBILITY), ids(input(bindings = keys, accessibility = false)))
        assertTrue(ids(input(bindings = keys)).isEmpty())
        assertTrue(ids(input(accessibility = false)).isEmpty())
    }

    @Test
    fun batteryUnsupportedFromLatestLogLine() {
        val none = ev(1, "gatt_battery", "no Battery Service 0x180F / Battery Level 0x2A19; battery updates are unavailable over GATT")
        val ok = ev(2, "gatt_battery", "0x2A19 CCCD write: status=0 (success)")
        assertEquals(listOf(HINT_NO_BATTERY), ids(input(events = listOf(none))))
        assertTrue(ids(input(events = listOf(none, ok))).isEmpty())
    }

    @Test
    fun idleDropsSuggestKeepAlive() {
        val events = (0 until 3).flatMap { i ->
            val start = i * 1_000_000L
            listOf(ev(start, "acl_connected", category = "bluetooth"), ev(start + 120_000, "acl_disconnected", category = "bluetooth"))
        }
        val hint = hints(input(events = events)).single()
        assertEquals(HINT_IDLE_DROP, hint.id)
        assertEquals("Disconnects after about 120 s idle. Try turning on keep-alive.", hint.text)
        assertTrue(ids(input(managed = device(Transport.LE, keepAlive = true), events = events)).isEmpty())
        assertTrue(ids(input(managed = null, events = events)).isEmpty())
    }

    private companion object {
        const val ADDR = "AA:BB:CC:DD:EE:04"
        const val NOW = 10_000_000L
    }
}
