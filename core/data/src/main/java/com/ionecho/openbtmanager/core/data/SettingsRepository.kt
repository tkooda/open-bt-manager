package com.ionecho.openbtmanager.core.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class GlobalSettings(
    val notificationsEnabled: Boolean = true,
    val scanFallback: Boolean = false,
    val keepRunning: Boolean = true,
)

private val Context.settingsStore by preferencesDataStore(name = "settings")

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.settingsStore

    val settings: Flow<GlobalSettings> = store.data.map { p ->
        GlobalSettings(
            notificationsEnabled = p[NOTIFICATIONS] ?: true,
            scanFallback = p[SCAN_FALLBACK] ?: false,
            keepRunning = p[KEEP_RUNNING] ?: true,
        )
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) = set(NOTIFICATIONS, enabled)

    suspend fun setScanFallback(enabled: Boolean) = set(SCAN_FALLBACK, enabled)

    suspend fun setKeepRunning(enabled: Boolean) = set(KEEP_RUNNING, enabled)

    private suspend fun set(key: Preferences.Key<Boolean>, value: Boolean) {
        store.edit { it[key] = value }
    }

    private companion object {
        val NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        val SCAN_FALLBACK = booleanPreferencesKey("scan_fallback")
        val KEEP_RUNNING = booleanPreferencesKey("keep_running")
    }
}
