package com.ionecho.openbtmanager.ui.home

import com.ionecho.openbtmanager.core.bluetooth.BtDeviceInfo
import com.ionecho.openbtmanager.core.bluetooth.DeviceType
import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.Transport
import com.ionecho.openbtmanager.ui.device.transportOf
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceSectionsTest {
    private fun bonded(address: String, name: String?, alias: String? = null) =
        BtDeviceInfo(address, name, alias, DeviceType.LE, 12, null, null, emptyList())

    @Test
    fun eachDeviceInExactlyOneSection() {
        val (managed, others) = deviceSections(
            bonded = listOf(bonded("A", "Pad", alias = "My pad"), bonded("B", "Mouse"), bonded("C", null)),
            managed = listOf(
                ManagedDevice("A", "Old name", Transport.LE),
                ManagedDevice("B", "Mouse", Transport.LE, managed = false),
                ManagedDevice("D", "Gone", Transport.CLASSIC),
            ),
        )
        assertEquals(listOf(DeviceRowData("A", "My pad"), DeviceRowData("D", "Gone")), managed)
        assertEquals(listOf(DeviceRowData("B", "Mouse"), DeviceRowData("C", null)), others)
    }

    @Test
    fun transportFollowsDeviceType() {
        assertEquals(Transport.LE, transportOf(DeviceType.LE))
        assertEquals(Transport.DUAL, transportOf(DeviceType.DUAL))
        assertEquals(Transport.CLASSIC, transportOf(DeviceType.CLASSIC))
        assertEquals(Transport.CLASSIC, transportOf(null))
    }

    @Test
    fun filterMatchesNameOrAddressIgnoringCase() {
        val row = DeviceRowData("AA:BB:CC:01:02:03", "Game Pad")
        assertEquals(true, matchesFilter(row, ""))
        assertEquals(true, matchesFilter(row, "GAME p"))
        assertEquals(true, matchesFilter(row, "bb:cc"))
        assertEquals(true, matchesFilter(row, "aa:bb"))
        assertEquals(false, matchesFilter(row, "mouse"))
        assertEquals(false, matchesFilter(DeviceRowData("X", null), "pad"))
    }
}
