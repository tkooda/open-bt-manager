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
        assertEquals(listOf(DeviceRowData("D", "Gone"), DeviceRowData("A", "My pad (Pad)")), managed)
        assertEquals(listOf(DeviceRowData("C", null), DeviceRowData("B", "Mouse")), others)
    }

    @Test
    fun displayStringShowsAliasAndName() {
        assertEquals("Mine (Pad)", aliasAndName(bonded("A", "Pad", alias = "Mine")))
        assertEquals("Pad", aliasAndName(bonded("A", "Pad", alias = "Pad")))
        assertEquals("Pad", aliasAndName(bonded("A", "Pad", alias = "")))
        assertEquals("Pad", aliasAndName(bonded("A", "Pad")))
        assertEquals("Mine", aliasAndName(bonded("A", null, alias = "Mine")))
        assertEquals(null, aliasAndName(bonded("A", null)))
    }

    @Test
    fun sectionsSortByDisplayStringIgnoringCase() {
        val (managed, others) = deviceSections(
            bonded = listOf(
                bonded("A", "zeta"), bonded("B", "Alpha"), bonded("C", "Pad", alias = "beta"),
                bonded("D", "m1"), bonded("E", "M0"),
            ),
            managed = listOf(
                ManagedDevice("D", "m1", Transport.LE),
                ManagedDevice("E", "M0", Transport.LE),
                ManagedDevice("F", "Apple", Transport.LE),
            ),
        )
        assertEquals(listOf("Apple", "M0", "m1"), managed.map { it.name })
        assertEquals(listOf("Alpha", "beta (Pad)", "zeta"), others.map { it.name })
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

    @Test
    fun filterMatchesNameAliasAndAddressOfListRow() {
        val (managed, _) = deviceSections(
            bonded = listOf(bonded("AA:BB:CC:01:02:03", "Pad", alias = "Mine")),
            managed = listOf(ManagedDevice("AA:BB:CC:01:02:03", "Pad", Transport.LE)),
        )
        val row = managed.single()
        assertEquals(true, matchesFilter(row, "pad"))
        assertEquals(true, matchesFilter(row, "mine"))
        assertEquals(true, matchesFilter(row, "cc:01"))
        assertEquals(false, matchesFilter(row, "mouse"))
    }

    @Test
    fun labelsCoverManagedAndOtherDevicesOnly() {
        val labels = deviceLabels(
            bonded = listOf(bonded("A", "Pad", alias = "Mine"), bonded("B", "Mouse"), bonded("C", null)),
            managed = listOf(ManagedDevice("D", "Gone", Transport.CLASSIC)),
        )
        assertEquals(mapOf("A" to "Mine (Pad)", "B" to "Mouse", "D" to "Gone"), labels)
    }
}
