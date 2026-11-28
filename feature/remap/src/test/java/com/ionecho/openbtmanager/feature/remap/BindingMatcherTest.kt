package com.ionecho.openbtmanager.feature.remap

import com.ionecho.openbtmanager.core.data.InputKind
import com.ionecho.openbtmanager.core.data.PressType
import com.ionecho.openbtmanager.core.data.RemapBinding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BindingMatcherTest {
    private val dev = "AA:BB:CC:DD:EE:FF"
    private val other = "11:22:33:44:55:66"
    private val key = 24

    private fun binding(
        id: Long,
        press: PressType = PressType.SHORT,
        app: String? = null,
        enabled: Boolean = true,
        address: String = dev,
        code: Int = key,
    ) = RemapBinding(id, address, InputKind.KEY, code, press, app, "action$id", null, enabled)

    private val matcher = BindingMatcher()

    private fun down(t: Long, bindings: List<RemapBinding>, app: String? = null, address: String = dev) =
        matcher.onDown(address, InputKind.KEY, key, t, bindings, app)

    private fun up(t: Long, address: String = dev) = matcher.onUp(address, InputKind.KEY, key, t)

    private fun ids(result: MatchResult) = result.fired.map { it.binding.id to it.pressType }

    @Test
    fun shortFiresOnUpWithoutDoubleBinding() {
        val b = listOf(binding(1))
        val d = down(0, b)
        assertTrue(d.consume)
        assertTrue(d.fired.isEmpty())
        val u = up(80)
        assertTrue(u.consume)
        assertEquals(listOf(1L to PressType.SHORT), ids(u))
        assertNull(u.nextDeadline)
    }

    @Test
    fun unboundKeyPassesThrough() {
        val b = listOf(binding(1, code = 25))
        assertFalse(down(0, b).consume)
        assertFalse(up(50).consume)
    }

    @Test
    fun longFiresAfterMoreThan500ms() {
        val b = listOf(binding(1), binding(2, PressType.LONG))
        val d = down(1000, b)
        assertEquals(1501L, d.nextDeadline)
        assertTrue(matcher.onTick(1500).fired.isEmpty())
        assertEquals(listOf(2L to PressType.LONG), ids(matcher.onTick(1501)))
        val u = up(2000)
        assertTrue(u.consume)
        assertTrue(u.fired.isEmpty())
    }

    @Test
    fun releaseAtExactly500msIsShort() {
        val b = listOf(binding(1), binding(2, PressType.LONG))
        down(0, b)
        assertEquals(listOf(1L to PressType.SHORT), ids(up(500)))
    }

    @Test
    fun longFiresOnUpWhenTickIsLate() {
        val b = listOf(binding(1), binding(2, PressType.LONG))
        down(0, b)
        assertEquals(listOf(2L to PressType.LONG), ids(up(700)))
    }

    @Test
    fun heldPressIsShortWithoutLongBinding() {
        val b = listOf(binding(1))
        down(0, b)
        assertEquals(listOf(1L to PressType.SHORT), ids(up(2000)))
    }

    @Test
    fun doubleWithin300ms() {
        val b = listOf(binding(1), binding(2, PressType.DOUBLE))
        down(0, b)
        val u = up(50)
        assertTrue(u.fired.isEmpty())
        assertEquals(351L, u.nextDeadline)
        val d2 = down(350, b)
        assertTrue(d2.consume)
        assertEquals(listOf(2L to PressType.DOUBLE), ids(d2))
        val u2 = up(400)
        assertTrue(u2.consume)
        assertTrue(u2.fired.isEmpty())
        assertNull(u2.nextDeadline)
        assertTrue(matcher.onTick(1000).fired.isEmpty())
    }

    @Test
    fun secondPressAfter300msIsTwoShorts() {
        val b = listOf(binding(1), binding(2, PressType.DOUBLE))
        down(0, b)
        up(50)
        assertEquals(listOf(1L to PressType.SHORT), ids(matcher.onTick(351)))
        down(400, b)
        up(450)
        assertEquals(listOf(1L to PressType.SHORT), ids(matcher.onTick(751)))
    }

    @Test
    fun lateTickShortFiresOnNextDown() {
        val b = listOf(binding(1), binding(2, PressType.DOUBLE))
        down(0, b)
        up(50)
        val d = down(400, b)
        assertEquals(listOf(1L to PressType.SHORT), ids(d))
        assertTrue(d.consume)
    }

    @Test
    fun appScopedBeatsGlobal() {
        val b = listOf(binding(1), binding(2, app = "com.example.player"))
        down(0, b, app = "com.example.player")
        assertEquals(listOf(2L to PressType.SHORT), ids(up(50)))
        down(100, b, app = "com.example.other")
        assertEquals(listOf(1L to PressType.SHORT), ids(up(150)))
    }

    @Test
    fun scopedOnlyBindingPassesInOtherApps() {
        val b = listOf(binding(1, app = "com.example.player"))
        assertFalse(down(0, b, app = "com.example.other").consume)
        assertFalse(up(50).consume)
        assertTrue(down(100, b, app = "com.example.player").consume)
    }

    @Test
    fun disabledBindingsAreIgnored() {
        val b = listOf(binding(1, enabled = false))
        assertFalse(down(0, b).consume)
        assertFalse(up(50).consume)
    }

    @Test
    fun disabledGlobalLeavesScoped() {
        val b = listOf(binding(1, app = "com.example.player", enabled = false), binding(2))
        down(0, b, app = "com.example.player")
        assertEquals(listOf(2L to PressType.SHORT), ids(up(50)))
    }

    @Test
    fun bindingForAnotherDeviceIsIgnored() {
        val b = listOf(binding(1, address = other))
        assertFalse(down(0, b).consume)
        assertFalse(up(50).consume)
    }

    @Test
    fun repeatsOfAConsumedKeyAreConsumed() {
        val b = listOf(binding(1))
        down(0, b)
        assertTrue(matcher.onDown(dev, InputKind.KEY, key, 40, b, null, repeat = true).consume)
        assertEquals(listOf(1L to PressType.SHORT), ids(up(90)))
    }

    @Test
    fun repeatsOfAPassedKeyPass() {
        assertFalse(matcher.onDown(dev, InputKind.KEY, key, 40, emptyList(), null, repeat = true).consume)
    }

    @Test
    fun longOnlyBindingSwallowsShortPress() {
        val b = listOf(binding(2, PressType.LONG))
        assertTrue(down(0, b).consume)
        val u = up(100)
        assertTrue(u.consume)
        assertTrue(u.fired.isEmpty())
    }
}
