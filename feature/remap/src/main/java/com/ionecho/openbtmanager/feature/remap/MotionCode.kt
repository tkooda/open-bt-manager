package com.ionecho.openbtmanager.feature.remap

import java.util.Locale

/**
 * Codes stored in RemapBinding.code for InputKind.MOTION inputs. Scroll and movement are
 * single shots; a mouse button code is [BUTTON_BASE] or'ed with one MotionEvent.BUTTON_* bit.
 */
object MotionCode {
    /** AXIS_VSCROLL > 0. */
    const val SCROLL_UP = 1

    /** AXIS_VSCROLL < 0. */
    const val SCROLL_DOWN = 2

    /** AXIS_HSCROLL < 0. */
    const val SCROLL_LEFT = 3

    /** AXIS_HSCROLL > 0. */
    const val SCROLL_RIGHT = 4

    /** Relative movement (AXIS_RELATIVE_X / AXIS_RELATIVE_Y). */
    const val MOUSE_MOVE = 5

    const val BUTTON_BASE = 0x100

    // MotionEvent.BUTTON_* bits.
    private const val BUTTON_PRIMARY = 1
    private const val BUTTON_SECONDARY = 2
    private const val BUTTON_TERTIARY = 4
    private const val BUTTON_BACK = 8
    private const val BUTTON_FORWARD = 16

    /** Code for a scroll by the given axis values, vertical first, or null for no scroll. */
    fun ofScroll(vScroll: Float, hScroll: Float): Int? = when {
        vScroll > 0f -> SCROLL_UP
        vScroll < 0f -> SCROLL_DOWN
        hScroll < 0f -> SCROLL_LEFT
        hScroll > 0f -> SCROLL_RIGHT
        else -> null
    }

    /** Code for one MotionEvent.BUTTON_* bit, or null for none. */
    fun ofButton(button: Int): Int? = if (button == 0) null else BUTTON_BASE or button

    fun isButton(code: Int): Boolean = code and BUTTON_BASE != 0 && code != BUTTON_BASE

    fun describe(code: Int): String = when (code) {
        SCROLL_UP -> "Scroll up"
        SCROLL_DOWN -> "Scroll down"
        SCROLL_LEFT -> "Scroll left"
        SCROLL_RIGHT -> "Scroll right"
        MOUSE_MOVE -> "Mouse move"
        BUTTON_BASE or BUTTON_PRIMARY -> "Mouse button primary"
        BUTTON_BASE or BUTTON_SECONDARY -> "Mouse button secondary"
        BUTTON_BASE or BUTTON_TERTIARY -> "Mouse button tertiary"
        BUTTON_BASE or BUTTON_BACK -> "Mouse button back"
        BUTTON_BASE or BUTTON_FORWARD -> "Mouse button forward"
        else -> if (isButton(code)) String.format(Locale.ROOT, "Mouse button 0x%x", code and BUTTON_BASE.inv()) else "Motion $code"
    }
}
