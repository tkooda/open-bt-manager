package com.ionecho.openbtmanager.feature.reconnect

import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.Transport
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GattAutoConnectTest {
    private fun device(managed: Boolean) = ManagedDevice("AA:BB:CC:DD:EE:FF", "dev", Transport.LE, managed = managed)

    @Test fun managedDeviceUsesAutoConnect() = assertTrue(autoConnectFor(device(true)))

    @Test fun unmanagedDeviceDoesNot() = assertFalse(autoConnectFor(device(false)))
}
