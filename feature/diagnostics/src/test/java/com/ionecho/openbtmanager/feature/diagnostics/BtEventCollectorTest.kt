package com.ionecho.openbtmanager.feature.diagnostics

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ionecho.openbtmanager.core.bluetooth.BtEvent
import com.ionecho.openbtmanager.core.bluetooth.FakeBluetoothRepository
import com.ionecho.openbtmanager.core.bluetooth.Profile
import com.ionecho.openbtmanager.core.data.AppDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BtEventCollectorTest {
    @Test
    fun logsEveryEvent() = runTest(UnconfinedTestDispatcher()) {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val repo = FakeBluetoothRepository()
        val logger = EventLogger(db.eventDao(), backgroundScope) { 42L }
        BtEventCollector(repo, logger).start(backgroundScope)

        repo.emit(BtEvent.AclConnected("AA:BB:CC:DD:EE:FF"))
        repo.emit(BtEvent.ProfileConnectionChanged("AA:BB:CC:DD:EE:FF", Profile.HID_HOST, 2, 1))

        val rows = db.eventDao().observeAll().first { it.size == 2 }
        assertEquals(listOf("acl_connected", "profile_state"), rows.map { it.type })
        assertEquals("HID_HOST connecting -> connected", rows[1].detail)
        assertEquals("AA:BB:CC:DD:EE:FF", rows[0].deviceAddress)
        assertEquals(42L, rows[0].timestamp)
        db.close()
    }
}
