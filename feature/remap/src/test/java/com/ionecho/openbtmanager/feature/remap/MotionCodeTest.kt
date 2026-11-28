package com.ionecho.openbtmanager.feature.remap

import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.Transport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionCodeTest {
    @Test
    fun scrollSigns() {
        assertEquals(MotionCode.SCROLL_UP, MotionCode.ofScroll(1f, 0f))
        assertEquals(MotionCode.SCROLL_DOWN, MotionCode.ofScroll(-0.5f, 0f))
        assertEquals(MotionCode.SCROLL_LEFT, MotionCode.ofScroll(0f, -1f))
        assertEquals(MotionCode.SCROLL_RIGHT, MotionCode.ofScroll(0f, 2f))
        assertNull(MotionCode.ofScroll(0f, 0f))
    }

    @Test
    fun buttons() {
        assertNull(MotionCode.ofButton(0))
        assertEquals(0x101, MotionCode.ofButton(1))
        assertTrue(MotionCode.isButton(0x102))
        assertFalse(MotionCode.isButton(MotionCode.SCROLL_UP))
        assertFalse(MotionCode.isButton(MotionCode.BUTTON_BASE))
    }

    @Test
    fun descriptions() {
        assertEquals("Scroll up", MotionCode.describe(MotionCode.SCROLL_UP))
        assertEquals("Scroll down", MotionCode.describe(MotionCode.SCROLL_DOWN))
        assertEquals("Scroll left", MotionCode.describe(MotionCode.SCROLL_LEFT))
        assertEquals("Scroll right", MotionCode.describe(MotionCode.SCROLL_RIGHT))
        assertEquals("Mouse move", MotionCode.describe(MotionCode.MOUSE_MOVE))
        assertEquals("Mouse button primary", MotionCode.describe(MotionCode.ofButton(1)!!))
        assertEquals("Mouse button secondary", MotionCode.describe(MotionCode.ofButton(2)!!))
        assertEquals("Mouse button tertiary", MotionCode.describe(MotionCode.ofButton(4)!!))
        assertEquals("Mouse button back", MotionCode.describe(MotionCode.ofButton(8)!!))
        assertEquals("Mouse button forward", MotionCode.describe(MotionCode.ofButton(16)!!))
        assertEquals("Mouse button 0x20", MotionCode.describe(MotionCode.ofButton(32)!!))
        assertEquals("Motion 99", MotionCode.describe(99))
    }

    private fun device(name: String?, vendor: Int?, product: Int?) =
        ManagedDevice("AA:BB:CC:DD:EE:FF", "Remote", Transport.LE, inputDeviceName = name, vendorId = vendor, productId = product)

    @Test
    fun inputIdentity() {
        val d = device("BT Remote", 0x1234, 0x5678)
        assertTrue(d.hasInputIdentity)
        assertTrue(d.matchesInput("BT Remote", 0x1234, 0x5678))
        assertFalse(d.matchesInput("Keyboard", 0x1234, 0x5678))
        assertFalse(d.matchesInput("BT Remote", 0x1234, 0x9999))
        assertFalse(d.matchesInput("BT Remote", 0x1111, 0x5678))
        assertTrue(device("BT Remote", 0, 0).matchesInput("BT Remote", 7, 8))
        assertFalse(device(null, null, null).hasInputIdentity)
        assertFalse(device(null, null, null).matchesInput("BT Remote", 1, 2))
    }
}
