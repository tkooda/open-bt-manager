package com.ionecho.openbtmanager.reconnect

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.ionecho.openbtmanager.AppContainer
import com.ionecho.openbtmanager.OpenBtManagerApp
import com.ionecho.openbtmanager.feature.reconnect.ReconnectNotifier
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Foreground service (type connectedDevice) that keeps the process, and so the GATT sessions
 * and the reconnect engine, alive while at least one managed device has mode Auto or Notify.
 * Shows a silent "Watching N devices" notification with a "Reconnect all" action.
 */
class DeviceKeeperService : Service() {
    private var watchJob: Job? = null

    private val container: AppContainer get() = (application as OpenBtManagerApp).container

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val count = intent?.getIntExtra(EXTRA_COUNT, 0) ?: 0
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
            watchJob = container.appScope.launch { watch() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        watchJob?.cancel()
        container.reconnectLog("keeper", "stopped", null)
        super.onDestroy()
    }

    private suspend fun watch() {
        container.database.managedDeviceDao().observeAll()
            .map { all -> all.count(::isWatched) }
            .distinctUntilChanged()
            .collect { count ->
                if (count == 0) {
                    container.reconnectLog("keeper", "no watched devices; stopping", null)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    getSystemService(NotificationManager::class.java)
                        ?.notify(ReconnectNotifier.STATUS_NOTIFICATION_ID, container.notifier.status(count, reconnectAllIntent()))
                }
            }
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
            try {
                context.startForegroundService(Intent(context, DeviceKeeperService::class.java).putExtra(EXTRA_COUNT, count))
            } catch (e: IllegalStateException) {
                container.reconnectLog("keeper", "start refused: ${e.javaClass.simpleName}: ${e.message}", null)
            }
        }
    }
}
