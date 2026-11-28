package com.ionecho.openbtmanager.feature.battery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryLevelTest {
    @Test
    fun parsesUnsignedPercent() {
        assertEquals(0, parseBatteryLevel(byteArrayOf(0)))
        assertEquals(57, parseBatteryLevel(byteArrayOf(57)))
        assertEquals(100, parseBatteryLevel(byteArrayOf(100)))
    }

    @Test
    fun usesFirstByteOnly() {
        assertEquals(42, parseBatteryLevel(byteArrayOf(42, 7)))
    }

    @Test
    fun rejectsEmptyAndOutOfRange() {
        assertNull(parseBatteryLevel(null))
        assertNull(parseBatteryLevel(byteArrayOf()))
        assertNull(parseBatteryLevel(byteArrayOf(101)))
        assertNull(parseBatteryLevel(byteArrayOf(0xFF.toByte())))
    }
}
