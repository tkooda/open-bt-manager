package com.ionecho.openbtmanager

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MainActivityTest {
    @Test
    fun launchesWithAppName() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertEquals("Open Bluetooth Manager", activity.getString(R.string.app_name))
    }
}
