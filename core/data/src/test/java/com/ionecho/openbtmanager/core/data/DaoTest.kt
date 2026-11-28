package com.ionecho.openbtmanager.core.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DaoTest {
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun eventRingBufferKeepsNewest() = runTest {
        val dao = db.eventDao()
        val total = EventDao.CAPACITY + 25
        repeat(total) { i ->
            dao.insert(EventEntry(timestamp = i.toLong(), category = "c", type = "t", detail = "$i"))
        }
        assertEquals(EventDao.CAPACITY, dao.count())
        val rows = dao.observeAll().first()
        assertEquals("25", rows.first().detail)
        assertEquals("${total - 1}", rows.last().detail)
    }

    @Test
    fun batteryThrottledToOnePerWindow() = runTest {
        val dao = db.batterySampleDao()
        val t0 = 1_000_000_000_000L
        dao.record(BatterySample("AA", t0, 90, "gatt"))
        dao.record(BatterySample("AA", t0 + 60_000, 88, "gatt"))
        dao.record(BatterySample("BB", t0 + 60_000, 50, "gatt"))
        dao.record(BatterySample("AA", t0 + BatterySampleDao.WINDOW_MS, 80, "gatt"))
        val aa = dao.observeForDevice("AA").first()
        assertEquals(listOf(t0 to 88, t0 + BatterySampleDao.WINDOW_MS to 80), aa.map { it.timestamp to it.percent })
        assertEquals(1, dao.observeForDevice("BB").first().size)
    }

    @Test
    fun batteryPrunesOlderThanRetention() = runTest {
        val dao = db.batterySampleDao()
        val t0 = 1_000_000_000_000L
        dao.record(BatterySample("AA", t0, 90, "gatt"))
        dao.record(BatterySample("BB", t0 + 1, 70, "gatt"))
        dao.record(BatterySample("AA", t0 + BatterySampleDao.RETENTION_MS + 1, 60, "gatt"))
        assertEquals(listOf(60), dao.observeForDevice("AA").first().map { it.percent })
        assertEquals(1, dao.observeForDevice("BB").first().size)
    }

    @Test
    fun manualDisconnectTimeIsStored() = runTest {
        val dao = db.managedDeviceDao()
        dao.upsert(ManagedDevice("AA", displayName = "Pad", transport = Transport.LE))
        dao.setManualDisconnectAt("AA", 1234L)
        assertEquals(1234L, dao.get("AA")?.manualDisconnectAt)
        dao.setManualDisconnectAt("AA", null)
        assertEquals(null, dao.get("AA")?.manualDisconnectAt)
    }
}
