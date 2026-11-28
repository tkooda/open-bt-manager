package com.ionecho.openbtmanager.feature.remap

import android.view.KeyEvent
import com.ionecho.openbtmanager.core.data.InputKind
import com.ionecho.openbtmanager.feature.remap.EvdevTranslator.Companion.BTN_EXTRA
import com.ionecho.openbtmanager.feature.remap.EvdevTranslator.Companion.BTN_LEFT
import com.ionecho.openbtmanager.feature.remap.EvdevTranslator.Companion.BTN_MIDDLE
import com.ionecho.openbtmanager.feature.remap.EvdevTranslator.Companion.BTN_RIGHT
import com.ionecho.openbtmanager.feature.remap.EvdevTranslator.Companion.BTN_SIDE
import com.ionecho.openbtmanager.feature.remap.EvdevTranslator.Companion.EV_KEY
import com.ionecho.openbtmanager.feature.remap.EvdevTranslator.Companion.EV_REL
import com.ionecho.openbtmanager.feature.remap.EvdevTranslator.Companion.EV_SYN
import com.ionecho.openbtmanager.feature.remap.EvdevTranslator.Companion.REL_HWHEEL
import com.ionecho.openbtmanager.feature.remap.EvdevTranslator.Companion.REL_WHEEL
import com.ionecho.openbtmanager.feature.remap.EvdevTranslator.Companion.REL_X
import com.ionecho.openbtmanager.feature.remap.EvdevTranslator.Companion.REL_Y
import com.ionecho.openbtmanager.feature.remap.EvdevTranslator.Companion.SYN_DROPPED
import com.ionecho.openbtmanager.feature.remap.EvdevTranslator.Companion.SYN_REPORT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EvdevTranslatorTest {
    private fun ev(timeUs: Long, type: Int, code: Int, value: Int) = longArrayOf(timeUs, type.toLong(), code.toLong(), value.toLong())
    private fun batch(vararg events: LongArray) = events.reduce { a, b -> a + b }
    private fun syn(timeUs: Long) = ev(timeUs, EV_SYN, SYN_REPORT, 0)

    private fun shot(code: Int, timeMs: Long) = listOf(
        GrabInput(InputKind.MOTION, code, true, timeMs),
        GrabInput(InputKind.MOTION, code, false, timeMs),
    )

    @Test
    fun wheelsAreScrollShots() {
        val t = EvdevTranslator()
        val out = t.translate(
            batch(
                ev(1_000, EV_REL, REL_WHEEL, 1), syn(1_000),
                ev(2_000, EV_REL, REL_WHEEL, -2), syn(2_000),
                ev(3_000, EV_REL, REL_HWHEEL, 1), syn(3_000),
                ev(4_000, EV_REL, REL_HWHEEL, -1), syn(4_000),
            ),
        )
        assertEquals(
            shot(MotionCode.SCROLL_UP, 1) + shot(MotionCode.SCROLL_DOWN, 2) +
                shot(MotionCode.SCROLL_RIGHT, 3) + shot(MotionCode.SCROLL_LEFT, 4),
            out,
        )
    }

    @Test
    fun highResolutionWheelIsIgnored() {
        assertTrue(EvdevTranslator().translate(batch(ev(1_000, EV_REL, 0x0b, 120), syn(1_000))).isEmpty())
    }

    @Test
    fun movementIsOneShotPerFrame() {
        val t = EvdevTranslator()
        val out = t.translate(batch(ev(5_000, EV_REL, REL_X, 3), ev(5_000, EV_REL, REL_Y, -1), syn(5_000)))
        assertEquals(shot(MotionCode.MOUSE_MOVE, 5), out)
    }

    @Test
    fun frameMaySpanBatches() {
        val t = EvdevTranslator()
        assertTrue(t.translate(ev(7_000, EV_REL, REL_Y, 2)).isEmpty())
        assertEquals(shot(MotionCode.MOUSE_MOVE, 7), t.translate(syn(7_000)))
    }

    @Test
    fun droppedFrameForgetsMovement() {
        val t = EvdevTranslator()
        val out = t.translate(batch(ev(1_000, EV_REL, REL_X, 1), ev(1_000, EV_SYN, SYN_DROPPED, 0), syn(2_000)))
        assertTrue(out.isEmpty())
    }

    @Test
    fun mouseButtonsMapToMotionButtonBits() {
        val t = EvdevTranslator()
        val bits = mapOf(BTN_LEFT to 1, BTN_RIGHT to 2, BTN_MIDDLE to 4, BTN_SIDE to 8, BTN_EXTRA to 16)
        for ((btn, bit) in bits) {
            val out = t.translate(batch(ev(1_000, EV_KEY, btn, 1), syn(1_000), ev(2_000, EV_KEY, btn, 0), syn(2_000)))
            assertEquals(
                listOf(
                    GrabInput(InputKind.MOTION, MotionCode.BUTTON_BASE or bit, true, 1),
                    GrabInput(InputKind.MOTION, MotionCode.BUTTON_BASE or bit, false, 2),
                ),
                out,
            )
        }
        assertEquals("Mouse button back", MotionCode.describe(MotionCode.BUTTON_BASE or 8))
    }

    @Test
    fun keysMapToAndroidKeycodesWithRepeat() {
        val t = EvdevTranslator()
        val out = t.translate(batch(ev(1_000, EV_KEY, 115, 1), ev(1_500, EV_KEY, 115, 2), ev(2_000, EV_KEY, 115, 0)))
        assertEquals(
            listOf(
                GrabInput(InputKind.KEY, KeyEvent.KEYCODE_VOLUME_UP, true, 1),
                GrabInput(InputKind.KEY, KeyEvent.KEYCODE_VOLUME_UP, true, 1, repeat = true),
                GrabInput(InputKind.KEY, KeyEvent.KEYCODE_VOLUME_UP, false, 2),
            ),
            out,
        )
    }

    @Test
    fun unknownKeysAreCollectedNotPassed() {
        val t = EvdevTranslator()
        assertTrue(t.translate(batch(ev(1_000, EV_KEY, 0x130, 1), ev(1_000, EV_KEY, 0x130, 0))).isEmpty())
        assertEquals(setOf(0x130), t.unknownKeys)
    }
}
