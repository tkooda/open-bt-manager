package com.ionecho.openbtmanager.feature.reconnect

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import com.ionecho.openbtmanager.core.data.ManagedDevice

/**
 * Reconnect notifications. Channels: [CHANNEL_STATUS] (silent keeper status),
 * [CHANNEL_CONNECT] (tap to connect) and [CHANNEL_FAILURE] (backoff ran out).
 * [enabled] is the global notifications setting; the status notification ignores it.
 */
class ReconnectNotifier(
    context: Context,
    private val enabled: () -> Boolean,
    private val log: (String, String, String?) -> Unit,
) {
    private val context = context.applicationContext
    private val manager = this.context.getSystemService(NotificationManager::class.java)

    fun ensureChannels() {
        manager?.createNotificationChannels(
            listOf(
                channel(CHANNEL_STATUS, R.string.channel_status, R.string.channel_status_description, NotificationManager.IMPORTANCE_LOW),
                channel(CHANNEL_CONNECT, R.string.channel_connect, R.string.channel_connect_description, NotificationManager.IMPORTANCE_DEFAULT),
                channel(CHANNEL_FAILURE, R.string.channel_failure, R.string.channel_failure_description, NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    /** Keeper service notification, with a "Reconnect all" action. */
    fun status(count: Int, reconnectAll: PendingIntent): Notification =
        Notification.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_stat_bluetooth)
            .setContentTitle(context.resources.getQuantityString(R.plurals.status_watching, count, count))
            .setContentIntent(openApp(null))
            .setOngoing(true)
            .setShowWhen(false)
            .addAction(Notification.Action.Builder(null, context.getString(R.string.action_reconnect_all), reconnectAll).build())
            .build()

    /** "Name is nearby. Tap to connect"; opens system Bluetooth settings. */
    fun nearby(device: ManagedDevice): Boolean {
        val settings = PendingIntent.getActivity(
            context,
            0,
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(context, CHANNEL_CONNECT)
            .setSmallIcon(R.drawable.ic_stat_bluetooth)
            .setContentTitle(context.getString(R.string.nearby_title, device.displayName))
            .setContentText(context.getString(R.string.nearby_text))
            .setContentIntent(settings)
            .setAutoCancel(true)
            .setTimeoutAfter(ReconnectEngine.HOLD_MS)
            .build()
        return post("nearby", nearbyId(device.address), n, device.address)
    }

    fun cancelNearby(address: String) {
        manager?.cancel(nearbyId(address))
    }

    /** Removes the reconnect notifications of a device that is now connected. */
    fun cancelReconnect(address: String) {
        manager?.cancel(nearbyId(address))
        manager?.cancel(failureId(address))
    }

    /** "Could not reconnect Name"; opens the device screen on its Log tab. */
    fun failure(device: ManagedDevice): Boolean {
        val n = Notification.Builder(context, CHANNEL_FAILURE)
            .setSmallIcon(R.drawable.ic_stat_bluetooth)
            .setContentTitle(context.getString(R.string.failure_title, device.displayName))
            .setContentText(context.getString(R.string.failure_text))
            .setContentIntent(openApp(device.address))
            .setAutoCancel(true)
            .build()
        return post("failure", failureId(device.address), n, device.address)
    }

    @SuppressLint("MissingPermission")
    private fun post(kind: String, id: Int, notification: Notification, address: String): Boolean {
        val reason = when {
            manager == null -> "no notification service"
            !enabled() -> "notifications are off in Settings"
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                "notification permission not granted"
            !manager.areNotificationsEnabled() -> "notifications blocked for the app"
            else -> null
        }
        if (reason != null) {
            log("notify_skipped", "$kind notification not shown: $reason", address)
            return false
        }
        manager?.notify(id, notification)
        log("notify", "$kind notification shown", address)
        return true
    }

    /** Launch intent for the app; with [address] it opens that device's Log tab. */
    private fun openApp(address: String?): PendingIntent {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent().setPackage(context.packageName)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (address != null) {
            intent.putExtra(EXTRA_DEVICE_ADDRESS, address).putExtra(EXTRA_DEVICE_TAB, TAB_LOG)
        }
        return PendingIntent.getActivity(
            context,
            address?.let(::failureId) ?: 0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun channel(id: String, name: Int, description: Int, importance: Int) =
        NotificationChannel(id, context.getString(name), importance).apply {
            this.description = context.getString(description)
            if (id == CHANNEL_STATUS) setShowBadge(false)
        }

    private fun nearbyId(address: String) = address.hashCode() * 2
    private fun failureId(address: String) = address.hashCode() * 2 + 1

    companion object {
        const val CHANNEL_STATUS = "status"
        const val CHANNEL_CONNECT = "connect"
        const val CHANNEL_FAILURE = "failure"
        const val STATUS_NOTIFICATION_ID = 1

        const val EXTRA_DEVICE_ADDRESS = "com.ionecho.openbtmanager.extra.DEVICE_ADDRESS"
        const val EXTRA_DEVICE_TAB = "com.ionecho.openbtmanager.extra.DEVICE_TAB"
        const val TAB_LOG = "log"
    }
}
