package com.ionecho.openbtmanager.feature.remap

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinuxKeysTest {
    @Test
    fun linuxCodesAreUnique() {
        val codes = LinuxKeys.table.map { it.first }
        assertEquals(codes.size, codes.toSet().size)
    }

    @Test
    fun androidCodesAreReal() {
        // KEYCODE_VOICE_ASSIST (231) is the highest code used here.
        assertTrue(LinuxKeys.table.all { it.second in 1..KeyEvent.KEYCODE_VOICE_ASSIST })
    }

    @Test
    fun lettersAndDigits() {
        val rows = listOf("QWERTYUIOP" to 16, "ASDFGHJKL" to 30, "ZXCVBNM" to 44)
        for ((letters, first) in rows) {
            letters.forEachIndexed { i, c ->
                assertEquals("$c", KeyEvent.KEYCODE_A + (c - 'A'), LinuxKeys.toAndroid(first + i))
            }
        }
        for (d in 1..9) assertEquals(KeyEvent.KEYCODE_0 + d, LinuxKeys.toAndroid(1 + d))
        assertEquals(KeyEvent.KEYCODE_0, LinuxKeys.toAndroid(11))
    }

    @Test
    fun commonKeys() {
        assertEquals(KeyEvent.KEYCODE_ENTER, LinuxKeys.toAndroid(28))
        assertEquals(KeyEvent.KEYCODE_DEL, LinuxKeys.toAndroid(14))
        assertEquals(KeyEvent.KEYCODE_DPAD_UP, LinuxKeys.toAndroid(103))
        assertEquals(KeyEvent.KEYCODE_VOLUME_DOWN, LinuxKeys.toAndroid(114))
        assertEquals(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, LinuxKeys.toAndroid(164))
        assertEquals(KeyEvent.KEYCODE_BACK, LinuxKeys.toAndroid(158))
        assertNull(LinuxKeys.toAndroid(0x110))
    }

    @Test
    fun modifiersCarryMeta() {
        assertEquals(KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON, LinuxKeys.metaOf(KeyEvent.KEYCODE_SHIFT_LEFT))
        assertEquals(0, LinuxKeys.metaOf(KeyEvent.KEYCODE_A))
    }
}
