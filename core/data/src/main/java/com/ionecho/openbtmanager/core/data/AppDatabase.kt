package com.ionecho.openbtmanager.core.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ManagedDevice::class,
        RemapBinding::class,
        BatterySample::class,
        EventEntry::class,
        CapabilityProbe::class,
    ],
    version = 2,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun managedDeviceDao(): ManagedDeviceDao
    abstract fun remapBindingDao(): RemapBindingDao
    abstract fun batterySampleDao(): BatterySampleDao
    abstract fun eventDao(): EventDao
    abstract fun capabilityProbeDao(): CapabilityProbeDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "open-bt-manager.db")
                .build()
    }
}
