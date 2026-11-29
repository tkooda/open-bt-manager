package com.ionecho.openbtmanager.reconnect

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import com.ionecho.openbtmanager.AppContainer
import com.ionecho.openbtmanager.OpenBtManagerApp
import com.ionecho.openbtmanager.core.data.Transport
import com.ionecho.openbtmanager.feature.reconnect.ReconnectNotifier
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Foreground service (type connectedDevice) that keeps the process, and so the GATT sessions
 * and the reconnect engine, alive while at least one managed device has mode Auto or Notify
 * or keep-alive on.
 * Shows a silent "Watching N devices" notification with a "Reconnect all" action.
 */
class DeviceKeeperService : Service() {
    private var watchJob: Job? = null
    private var lastCount = 0

    private val container: AppContainer get() = (application as OpenBtManagerApp).container

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // The extra is only trusted for the first start; later commands (Reconnect all) carry none.
        if (watchJob == null) lastCount = intent?.getIntExtra(EXTRA_COUNT, 0) ?: 0
        val count = lastCount
        try {
            startForeground(
                ReconnectNotifier.STATUS_NOTIFICATION_ID,
                container.notifier.status(count, reconnectAllIntent()),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } catch (e: RuntimeException) {
            container.reconnectLog("keeper", "could not enter foreground: ${e.javaClass.simpleName}: ${e.message}", null)
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_RECONNECT_ALL) {
            container.reconnect.userConnectAll("status notification")
        }
        if (watchJob == null) {
            container.reconnectLog("keeper", "started", null)
            watchJob = container.appScope.launch {
                launch { scanWhileScreenOn() }
                watch()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        watchJob?.cancel()
        container.scanFallback.update(emptySet())
        container.reconnectLog("keeper", "stopped", null)
        super.onDestroy()
    }

    private suspend fun watch() {
        combine(
            container.database.managedDeviceDao().observeAll().map { all -> all.count(::needsKeeper) },
            container.settingsState.map { it.keepRunning },
        ) { count, keepRunning -> if (keepRunning) count else 0 }
            .distinctUntilChanged()
            .collect { count ->
                lastCount = count
                if (count == 0) {
                    container.reconnectLog("keeper", "no watched or keep-alive devices, or keep running is off; stopping", null)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    getSystemService(NotificationManager::class.java)
                        ?.notify(ReconnectNotifier.STATUS_NOTIFICATION_ID, container.notifier.status(count, reconnectAllIntent()))
                }
            }
    }

    /** Opt-in scan for watched LE and dual devices that are not connected, while the screen is on. */
    private suspend fun scanWhileScreenOn() {
        val targets = container.database.managedDeviceDao().observeAll().map { all ->
            all.filter { isWatched(it) && it.transport != Transport.CLASSIC }.map { it.address }.toSet()
        }
        combine(
            container.settingsState.map { it.scanFallback }.distinctUntilChanged(),
            screenOn(),
            targets,
            container.bluetooth.connectedAddresses,
        ) { enabled, screen, watched, connected ->
            if (enabled && screen) watched - connected else emptySet()
        }
            .distinctUntilChanged()
            .collect { container.scanFallback.update(it) }
    }

    // RECEIVER_NOT_EXPORTED is ignored before API 33; screen broadcasts come from the system.
    @SuppressLint("InlinedApi")
    private fun screenOn() = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(intent.action == Intent.ACTION_SCREEN_ON)
            }
        }
        trySend(getSystemService(PowerManager::class.java)?.isInteractive != false)
        registerReceiver(
            receiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            },
            RECEIVER_NOT_EXPORTED,
        )
        awaitClose { unregisterReceiver(receiver) }
    }

    private fun reconnectAllIntent(): PendingIntent = PendingIntent.getService(
        this,
        0,
        Intent(this, DeviceKeeperService::class.java).setAction(ACTION_RECONNECT_ALL),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val ACTION_RECONNECT_ALL = "com.ionecho.openbtmanager.action.RECONNECT_ALL"
        private const val EXTRA_COUNT = "count"

        /** Starts the service; logs instead of failing when the system refuses a background start. */
        fun start(context: Context, container: AppContainer, count: Int) {
            if (!container.settingsState.value.keepRunning) {
                container.reconnectLog("keeper", "start skipped: keep running in background is off", null)
                return
            }
            try {
                context.startForegroundService(Intent(context, DeviceKeeperService::class.java).putExtra(EXTRA_COUNT, count))
            } catch (e: IllegalStateException) {
                container.reconnectLog("keeper", "start refused: ${e.javaClass.simpleName}: ${e.message}", null)
            }
        }
    }
}
