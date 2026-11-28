package com.ionecho.openbtmanager.feature.battery

import org.junit.Assert.assertEquals
import org.junit.Test

class LowBatteryAlertTest {
    private fun run(levels: List<Int>, threshold: Int = 20): List<Int> {
        var alerted = false
        val fired = mutableListOf<Int>()
        for (level in levels) {
            val step = lowBatteryStep(alerted, level, threshold)
            if (step.notify) fired += level
            alerted = step.alerted
        }
        return fired
    }

    @Test
    fun firesOncePerDischarge() {
        assertEquals(listOf(20), run(listOf(50, 30, 21, 20, 19, 10, 5)))
    }

    @Test
    fun noRearmWithinMargin() {
        assertEquals(listOf(18), run(listOf(25, 18, 24, 25, 19, 15)))
    }

    @Test
    fun rearmsAboveThresholdPlusMargin() {
        assertEquals(listOf(19, 20), run(listOf(30, 19, 26, 20)))
    }

    @Test
    fun spentAlertStaysSpentAcrossRestart() {
        val step = lowBatteryStep(alerted = true, percent = 12, threshold = 20)
        assertEquals(AlertStep(notify = false, alerted = true), step)
    }

    @Test
    fun zeroThresholdNeverFires() {
        assertEquals(emptyList<Int>(), run(listOf(10, 0), threshold = 0))
    }
}
