package com.ionecho.openbtmanager.core.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ManagedDeviceDao {
    @Query("SELECT * FROM managed_device ORDER BY displayName")
    fun observeAll(): Flow<List<ManagedDevice>>

    @Query("SELECT * FROM managed_device WHERE address = :address")
    fun observe(address: String): Flow<ManagedDevice?>

    @Query("SELECT * FROM managed_device WHERE address = :address")
    suspend fun get(address: String): ManagedDevice?

    @Upsert
    suspend fun upsert(device: ManagedDevice)

    @Query("UPDATE managed_device SET managed = :managed WHERE address = :address")
    suspend fun setManaged(address: String, managed: Boolean)

    @Query("UPDATE managed_device SET manualDisconnectAt = :at WHERE address = :address")
    suspend fun setManualDisconnectAt(address: String, at: Long?)

    @Query("SELECT * FROM managed_device WHERE cdmAssociationId = :id")
    suspend fun getByAssociationId(id: Int): ManagedDevice?

    @Query("UPDATE managed_device SET cdmAssociationId = :id WHERE address = :address")
    suspend fun setAssociationId(address: String, id: Int?)

    @Query("UPDATE managed_device SET inputDeviceName = :name, vendorId = :vendorId, productId = :productId WHERE address = :address")
    suspend fun setInputDevice(address: String, name: String, vendorId: Int, productId: Int)
}

@Dao
interface RemapBindingDao {
    @Query("SELECT * FROM remap_binding WHERE deviceAddress = :address ORDER BY id")
    fun observeForDevice(address: String): Flow<List<RemapBinding>>

    @Query("SELECT * FROM remap_binding ORDER BY id")
    fun observeAll(): Flow<List<RemapBinding>>

    @Upsert
    suspend fun upsert(binding: RemapBinding): Long

    @Delete
    suspend fun delete(binding: RemapBinding)
}

@Dao
abstract class BatterySampleDao {
    @Query("SELECT * FROM battery_sample WHERE deviceAddress = :address ORDER BY timestamp")
    abstract fun observeForDevice(address: String): Flow<List<BatterySample>>

    @Query("SELECT * FROM battery_sample WHERE deviceAddress = :address ORDER BY timestamp DESC LIMIT 1")
    abstract fun observeLatest(address: String): Flow<BatterySample?>

    @Query("SELECT * FROM battery_sample WHERE deviceAddress = :address ORDER BY timestamp DESC LIMIT 1")
    abstract suspend fun latest(address: String): BatterySample?

    @Insert
    protected abstract suspend fun insert(sample: BatterySample)

    @Query("UPDATE battery_sample SET percent = :percent, source = :source WHERE deviceAddress = :address AND timestamp = :timestamp")
    protected abstract suspend fun update(address: String, timestamp: Long, percent: Int, source: String)

    @Query("DELETE FROM battery_sample WHERE timestamp < :cutoff")
    abstract suspend fun pruneBefore(cutoff: Long)

    /**
     * Stores at most one sample per [WINDOW_MS] per device: a sample inside the window of the
     * latest stored one replaces that row's value. Also drops samples older than [RETENTION_MS].
     */
    @Transaction
    open suspend fun record(sample: BatterySample) {
        val last = latest(sample.deviceAddress)
        if (last != null && sample.timestamp - last.timestamp in 0 until WINDOW_MS) {
            update(last.deviceAddress, last.timestamp, sample.percent, sample.source)
        } else {
            insert(sample)
        }
        pruneBefore(sample.timestamp - RETENTION_MS)
    }

    companion object {
        const val WINDOW_MS = 5 * 60 * 1000L
        const val RETENTION_MS = 30 * 24 * 60 * 60 * 1000L
    }
}

@Dao
abstract class EventDao {
    @Query("SELECT * FROM event_entry ORDER BY id")
    abstract fun observeAll(): Flow<List<EventEntry>>

    @Query("SELECT * FROM event_entry WHERE deviceAddress = :address ORDER BY id")
    abstract fun observeForDevice(address: String): Flow<List<EventEntry>>

    @Query("SELECT COUNT(*) FROM event_entry")
    abstract suspend fun count(): Int

    @Insert
    protected abstract suspend fun insertRow(entry: EventEntry): Long

    @Query("DELETE FROM event_entry WHERE id <= (SELECT MAX(id) FROM event_entry) - :keep")
    protected abstract suspend fun trim(keep: Int)

    /** Inserts [entry] and keeps only the newest [CAPACITY] rows. */
    @Transaction
    open suspend fun insert(entry: EventEntry): Long {
        val id = insertRow(entry)
        trim(CAPACITY)
        return id
    }

    companion object {
        const val CAPACITY = 10_000
    }
}

@Dao
interface CapabilityProbeDao {
    @Query("SELECT * FROM capability_probe WHERE buildFingerprint = :fingerprint")
    fun observeFor(fingerprint: String): Flow<List<CapabilityProbe>>

    @Query("SELECT * FROM capability_probe WHERE buildFingerprint = :fingerprint")
    suspend fun getFor(fingerprint: String): List<CapabilityProbe>

    @Upsert
    suspend fun upsert(probe: CapabilityProbe)

    @Query("DELETE FROM capability_probe")
    suspend fun clear()
}
