package com.ionecho.openbtmanager.feature.diagnostics

import com.ionecho.openbtmanager.core.data.EventEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IdleDropTest {
    private var id = 0L

    private fun ev(t: Long, type: String, category: String = BtEventCollector.CATEGORY) =
        EventEntry(id = ++id, timestamp = t, deviceAddress = ADDR, category = category, type = type, detail = "")

    /** One session per entry: connected for that many seconds, 1000 s apart. */
    private fun sessions(vararg seconds: Long, userAt: Int? = null): List<EventEntry> = buildList {
        seconds.forEachIndexed { i, s ->
            val start = i * 1_000_000L
            add(ev(start, ACL_CONNECTED))
            if (i == userAt) add(ev(start + s * 1000 - 10, "user_disconnect", "connect"))
            add(ev(start + s * 1000, ACL_DISCONNECTED))
        }
    }

    @Test
    fun threeSimilarDropsGiveMedian() {
        assertEquals(300_000L, idleDropMs(sessions(290, 300, 320)))
    }

    @Test
    fun twoDropsAreNotEnough() {
        assertNull(idleDropMs(sessions(300, 300)))
    }

    @Test
    fun spreadOutsideTwentyPercentIsNoPattern() {
        assertNull(idleDropMs(sessions(100, 300, 900)))
    }

    @Test
    fun outliersAreIgnored() {
        assertEquals(600_000L, idleDropMs(sessions(600, 30, 610, 4000, 590)))
    }

    @Test
    fun userDisconnectsDoNotCount() {
        assertNull(idleDropMs(sessions(300, 300, 300, userAt = 1)))
        assertEquals(300_000L, idleDropMs(sessions(300, 300, 300, 300, userAt = 1)))
    }

    @Test
    fun shortFlapsAndUnpairedEventsAreIgnored() {
        assertNull(idleDropMs(sessions(2, 3, 2)))
        assertNull(idleDropMs(listOf(ev(0, ACL_DISCONNECTED), ev(1, ACL_DISCONNECTED), ev(2, ACL_DISCONNECTED))))
    }

    private companion object {
        const val ADDR = "AA:BB:CC:DD:EE:03"
    }
}
