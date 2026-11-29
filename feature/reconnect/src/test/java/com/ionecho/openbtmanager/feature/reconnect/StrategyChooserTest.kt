package com.ionecho.openbtmanager.feature.reconnect

import com.ionecho.openbtmanager.core.bluetooth.BtDeviceInfo
import com.ionecho.openbtmanager.core.bluetooth.DeviceType
import com.ionecho.openbtmanager.core.bluetooth.FakeBluetoothRepository
import com.ionecho.openbtmanager.core.bluetooth.Profile
import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.ReconnectMode
import com.ionecho.openbtmanager.core.data.Transport
import com.ionecho.openbtmanager.privileged.Capabilities
import com.ionecho.openbtmanager.privileged.Capability
import com.ionecho.openbtmanager.privileged.NoopBackend
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class StrategyChooserTest {
    private class Named(override val name: String) : ReconnectStrategy {
        override suspend fun attempt(device: ManagedDevice, attempt: Int, interactive: Boolean) = Outcome.PENDING
    }

    private val gatt = Named("gatt")
    private val notify = Named("notify")
    private val caps = MutableStateFlow(Capabilities())
    private val bt = FakeBluetoothRepository()
    private val privileged = PrivilegedProfileStrategy(NoopBackend(), caps, bt, { _, _, _ -> })
    private val chooser = StrategyChooser(gatt, notify, privileged, privileged::canConnect)

    private fun bond(vararg uuids: String, major: Int? = null) {
        bt.bondedDevices.value = listOf(BtDeviceInfo(ADDR, "Pad", null, DeviceType.CLASSIC, 12, null, major, uuids.toList()))
    }

    private fun device(mode: ReconnectMode, transport: Transport = Transport.CLASSIC) =
        ManagedDevice(ADDR, displayName = "Pad", transport = transport, reconnectMode = mode)

    private fun ready(vararg working: Capability) {
        caps.value = Capabilities(uid = 2000, results = working.associateWith { true })
    }

    @Test
    fun classicHidWithCapabilityUsesPrivileged() {
        bond(HID)
        ready(Capability.CONNECT_HID_HOST)
        assertSame(privileged, chooser.choose(device(ReconnectMode.AUTO), Trigger.ACL_DISCONNECTED, false).strategy)
        assertSame(privileged, chooser.choose(device(ReconnectMode.NOTIFY), Trigger.USER_CONNECT, true).strategy)
    }

    @Test
    fun notifyModeKeepsNotificationOnPresence() {
        bond(HID)
        ready(Capability.CONNECT_HID_HOST)
        assertSame(notify, chooser.choose(device(ReconnectMode.NOTIFY), Trigger.PRESENCE_APPEARED, false).strategy)
    }

    @Test
    fun classicNotifyModeNotifiesOnDrop() {
        assertSame(notify, chooser.choose(device(ReconnectMode.NOTIFY), Trigger.ACL_DISCONNECTED, false).strategy)
        assertNull(chooser.choose(device(ReconnectMode.NOTIFY, Transport.LE), Trigger.ACL_DISCONNECTED, false).strategy)
    }

    @Test
    fun missingCapabilityFallsBackToTier0() {
        bond(HID)
        ready(Capability.CONNECT_A2DP)
        assertSame(notify, chooser.choose(device(ReconnectMode.AUTO), Trigger.USER_CONNECT, true).strategy)
        assertNull(chooser.choose(device(ReconnectMode.AUTO), Trigger.BOOT, false).strategy)
    }

    @Test
    fun capabilityIgnoredWhileBackendDown() {
        bond(HID)
        caps.value = Capabilities(uid = null, results = mapOf(Capability.CONNECT_HID_HOST to true))
        assertSame(notify, chooser.choose(device(ReconnectMode.AUTO), Trigger.PRESENCE_APPEARED, false).strategy)
    }

    @Test
    fun leDevicesKeepGatt() {
        bond(HID)
        ready(Capability.CONNECT_HID_HOST)
        assertSame(gatt, chooser.choose(device(ReconnectMode.AUTO, Transport.LE), Trigger.USER_CONNECT, true).strategy)
    }

    @Test
    fun profilesFromUuidsOrClass() {
        bond(A2DP_SINK, HANDSFREE)
        assertEquals(listOf(Profile.A2DP, Profile.HEADSET), profilesOf(bt.bondedDevices.value.single()))
        bond(major = 0x0500)
        assertEquals(listOf(Profile.HID_HOST), profilesOf(bt.bondedDevices.value.single()))
        ready(Capability.CONNECT_HEADSET)
        bond(A2DP_SINK, HANDSFREE)
        assertEquals(listOf(Profile.HEADSET), privileged.capableProfiles(ADDR))
    }

    private companion object {
        const val ADDR = "00:11:22:33:44:55"
        const val HID = "00001124-0000-1000-8000-00805f9b34fb"
        const val A2DP_SINK = "0000110b-0000-1000-8000-00805f9b34fb"
        const val HANDSFREE = "0000111e-0000-1000-8000-00805f9b34fb"
    }
}
