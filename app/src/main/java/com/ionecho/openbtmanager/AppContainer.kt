package com.ionecho.openbtmanager

import android.content.Context
import com.ionecho.openbtmanager.core.bluetooth.AndroidBluetoothRepository
import com.ionecho.openbtmanager.core.bluetooth.BluetoothRepository
import com.ionecho.openbtmanager.core.data.AppDatabase
import com.ionecho.openbtmanager.core.data.SettingsRepository
import com.ionecho.openbtmanager.feature.diagnostics.BtEventCollector
import com.ionecho.openbtmanager.feature.diagnostics.EventLogger
import com.ionecho.openbtmanager.feature.reconnect.ManualDisconnects
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Process-wide dependencies. */
class AppContainer(context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val database: AppDatabase = AppDatabase.build(context)
    val settings = SettingsRepository(context)
    val bluetooth: BluetoothRepository = AndroidBluetoothRepository(context, appScope)
    val eventLogger = EventLogger(database.eventDao(), appScope)
    val btEventCollector = BtEventCollector(bluetooth, eventLogger)
    val manualDisconnects = ManualDisconnects()
}
