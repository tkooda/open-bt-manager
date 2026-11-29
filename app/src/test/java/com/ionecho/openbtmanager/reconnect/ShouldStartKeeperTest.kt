package com.ionecho.openbtmanager.reconnect

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShouldStartKeeperTest {
    @Test
    fun startsWhenAllowedNeededAndNotRequested() {
        assertTrue(shouldStartKeeper(keepRunning = true, needed = 2, alreadyRequested = false))
    }

    @Test
    fun neverStartsWhenKeepRunningIsOff() {
        assertFalse(shouldStartKeeper(keepRunning = false, needed = 2, alreadyRequested = false))
    }

    @Test
    fun doesNotStartWhenNothingNeedsIt() {
        assertFalse(shouldStartKeeper(keepRunning = true, needed = 0, alreadyRequested = false))
    }

    @Test
    fun doesNotStartTwice() {
        assertFalse(shouldStartKeeper(keepRunning = true, needed = 1, alreadyRequested = true))
    }
}
