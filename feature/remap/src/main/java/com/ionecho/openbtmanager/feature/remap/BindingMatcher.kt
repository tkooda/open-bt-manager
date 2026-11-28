package com.ionecho.openbtmanager.feature.remap

import com.ionecho.openbtmanager.core.data.InputKind
import com.ionecho.openbtmanager.core.data.PressType
import com.ionecho.openbtmanager.core.data.RemapBinding

/** One binding that matched, and the press type that made it match. */
data class Fired(val binding: RemapBinding, val pressType: PressType)

/**
 * What to do with one input event: [consume] it or pass it on, the bindings that [fired],
 * and the time [nextDeadline] at which [BindingMatcher.onTick] must run, or null.
 */
data class MatchResult(
    val consume: Boolean,
    val fired: List<Fired> = emptyList(),
    val nextDeadline: Long? = null,
)

/**
 * Turns down/up events into Short, Long and Double presses. A press is Long when held more
 * than [longPressMs]; a press is Double when the second down comes within [doubleTapMs] of
 * the first up. An input with at least one enabled binding in scope (global, or scoped to
 * the foreground app) is consumed whole, down and up; other inputs pass through. For each
 * press type an app-scoped binding beats a global one. A Short press waits for the double
 * window only when a Double binding exists, and a held press counts as Short when no Long
 * binding exists. Times are in milliseconds on one clock. Not thread safe.
 */
class BindingMatcher(
    private val longPressMs: Long = LONG_PRESS_MS,
    private val doubleTapMs: Long = DOUBLE_TAP_MS,
) {
    private data class Key(val address: String, val kind: InputKind, val code: Int)

    private class Press(val candidates: List<RemapBinding>, var downAt: Long) {
        var held = true
        var longFired = false
        var secondTap = false
        var lastUpAt: Long? = null
        fun has(type: PressType) = candidates.any { it.pressType == type }
    }

    private val presses = HashMap<Key, Press>()

    fun onDown(
        address: String,
        kind: InputKind,
        code: Int,
        timeMs: Long,
        bindings: List<RemapBinding>,
        foregroundPackage: String?,
        repeat: Boolean = false,
    ): MatchResult {
        val key = Key(address, kind, code)
        val fired = expire(timeMs)
        val press = presses[key]
        if (repeat) return result(press != null, fired)
        val waiting = press?.lastUpAt
        if (press != null && waiting != null && timeMs - waiting <= doubleTapMs) {
            press.held = true
            press.secondTap = true
            press.downAt = timeMs
            best(press.candidates, PressType.DOUBLE)?.let { fired += Fired(it, PressType.DOUBLE) }
            return result(true, fired)
        }
        val candidates = bindings.filter {
            it.enabled && it.deviceAddress == address && it.inputKind == kind && it.code == code &&
                (it.appPackage == null || it.appPackage == foregroundPackage)
        }
        if (candidates.isEmpty()) {
            presses.remove(key)
            return result(false, fired)
        }
        presses[key] = Press(candidates, timeMs)
        return result(true, fired)
    }

    fun onUp(address: String, kind: InputKind, code: Int, timeMs: Long): MatchResult {
        val key = Key(address, kind, code)
        val fired = expire(timeMs)
        val press = presses[key] ?: return result(false, fired)
        if (!press.held) return result(true, fired)
        press.held = false
        when {
            press.secondTap || press.longFired -> presses.remove(key)
            timeMs - press.downAt > longPressMs && press.has(PressType.LONG) -> {
                presses.remove(key)
                best(press.candidates, PressType.LONG)?.let { fired += Fired(it, PressType.LONG) }
            }
            press.has(PressType.DOUBLE) -> press.lastUpAt = timeMs
            else -> {
                presses.remove(key)
                best(press.candidates, PressType.SHORT)?.let { fired += Fired(it, PressType.SHORT) }
            }
        }
        return result(true, fired)
    }

    /** Fires Long presses held past the limit and Short presses whose double window closed. */
    fun onTick(timeMs: Long): MatchResult = result(true, expire(timeMs))

    private fun expire(timeMs: Long): MutableList<Fired> {
        val fired = mutableListOf<Fired>()
        val iterator = presses.entries.iterator()
        while (iterator.hasNext()) {
            val press = iterator.next().value
            val lastUp = press.lastUpAt
            if (press.held && !press.secondTap && !press.longFired && press.has(PressType.LONG) &&
                timeMs - press.downAt > longPressMs
            ) {
                press.longFired = true
                best(press.candidates, PressType.LONG)?.let { fired += Fired(it, PressType.LONG) }
            } else if (!press.held && lastUp != null && timeMs - lastUp > doubleTapMs) {
                iterator.remove()
                best(press.candidates, PressType.SHORT)?.let { fired += Fired(it, PressType.SHORT) }
            }
        }
        return fired
    }

    private fun result(consume: Boolean, fired: List<Fired>): MatchResult {
        var next: Long? = null
        for (press in presses.values) {
            val lastUp = press.lastUpAt
            val at = when {
                press.held && !press.secondTap && !press.longFired && press.has(PressType.LONG) -> press.downAt + longPressMs + 1
                !press.held && lastUp != null -> lastUp + doubleTapMs + 1
                else -> null
            } ?: continue
            if (next == null || at < next) next = at
        }
        return MatchResult(consume, fired, next)
    }

    /**
     * Best binding of [type]: app-scoped first, then global. Candidates were picked at press
     * time, so a scoped one is always for the app that was in front then.
     */
    private fun best(candidates: List<RemapBinding>, type: PressType): RemapBinding? {
        val ofType = candidates.filter { it.pressType == type }
        return ofType.firstOrNull { it.appPackage != null } ?: ofType.firstOrNull()
    }

    companion object {
        const val LONG_PRESS_MS = 500L
        const val DOUBLE_TAP_MS = 300L
    }
}
