package com.ionecho.openbtmanager.feature.remap

import com.ionecho.openbtmanager.core.data.InputKind

/** One input for [Remapper.onInput]. Keys carry Android keycodes, motion a [MotionCode]. */
data class GrabInput(val kind: InputKind, val code: Int, val down: Boolean, val timeMs: Long, val repeat: Boolean = false)

/**
 * Turns raw evdev events of one grabbed node into remap inputs:
 * REL_WHEEL and REL_HWHEEL are scroll shots, REL_X/REL_Y are one MOUSE_MOVE per frame,
 * BTN_LEFT..BTN_EXTRA are mouse buttons, other EV_KEY codes go through [LinuxKeys]. Each
 * event is four longs: time in microseconds, type, code, value. Frames may span batches.
 * Not thread safe.
 */
class EvdevTranslator {
    private var moved = false
    private var moveTimeMs = 0L

    /** Linux key codes seen that have no Android keycode, in order of first sight. */
    val unknownKeys = LinkedHashSet<Int>()

    fun translate(events: LongArray): List<GrabInput> {
        val out = ArrayList<GrabInput>()
        var i = 0
        while (i + 3 < events.size) {
            val timeMs = events[i] / 1000
            val type = events[i + 1].toInt()
            val code = events[i + 2].toInt()
            val value = events[i + 3].toInt()
            i += 4
            when (type) {
                EV_SYN -> when (code) {
                    SYN_REPORT -> if (moved) {
                        moved = false
                        shot(out, MotionCode.MOUSE_MOVE, moveTimeMs)
                    }
                    SYN_DROPPED -> moved = false
                }
                EV_REL -> when (code) {
                    REL_X, REL_Y -> if (value != 0) {
                        moved = true
                        moveTimeMs = timeMs
                    }
                    REL_WHEEL -> if (value != 0) shot(out, if (value > 0) MotionCode.SCROLL_UP else MotionCode.SCROLL_DOWN, timeMs)
                    REL_HWHEEL -> if (value != 0) shot(out, if (value > 0) MotionCode.SCROLL_RIGHT else MotionCode.SCROLL_LEFT, timeMs)
                    // High resolution wheel events duplicate REL_WHEEL / REL_HWHEEL.
                }
                EV_KEY -> key(out, code, value, timeMs)
            }
        }
        return out
    }

    private fun key(out: MutableList<GrabInput>, code: Int, value: Int, timeMs: Long) {
        val down = value != 0
        val repeat = value == 2
        val button = BUTTONS[code]
        if (button != null) {
            if (!repeat) out += GrabInput(InputKind.MOTION, MotionCode.BUTTON_BASE or button, down, timeMs)
            return
        }
        val android = LinuxKeys.toAndroid(code)
        if (android == null) {
            unknownKeys += code
            return
        }
        out += GrabInput(InputKind.KEY, android, down, timeMs, repeat)
    }

    private fun shot(out: MutableList<GrabInput>, code: Int, timeMs: Long) {
        out += GrabInput(InputKind.MOTION, code, true, timeMs)
        out += GrabInput(InputKind.MOTION, code, false, timeMs)
    }

    companion object {
        const val EV_SYN = 0
        const val EV_KEY = 1
        const val EV_REL = 2
        const val SYN_REPORT = 0
        const val SYN_DROPPED = 3
        const val REL_X = 0
        const val REL_Y = 1
        const val REL_HWHEEL = 6
        const val REL_WHEEL = 8
        const val BTN_LEFT = 0x110
        const val BTN_RIGHT = 0x111
        const val BTN_MIDDLE = 0x112
        const val BTN_SIDE = 0x113
        const val BTN_EXTRA = 0x114

        /** BTN_* to MotionEvent.BUTTON_* bits (PRIMARY, SECONDARY, TERTIARY, BACK, FORWARD). */
        private val BUTTONS = mapOf(BTN_LEFT to 1, BTN_RIGHT to 2, BTN_MIDDLE to 4, BTN_SIDE to 8, BTN_EXTRA to 16)
    }
}
