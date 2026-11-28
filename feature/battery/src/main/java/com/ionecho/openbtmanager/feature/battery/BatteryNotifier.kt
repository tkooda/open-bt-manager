package com.ionecho.openbtmanager.feature.battery

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.ionecho.openbtmanager.core.data.ManagedDevice

/** Low-battery notifications on [CHANNEL_BATTERY]. [enabled] is the global notifications setting. */
class BatteryNotifier(
    context: Context,
    private val enabled: () -> Boolean,
    private val log: (String, String, String?) -> Unit,
) {
    private val context = context.applicationContext
    private val manager = this.context.getSystemService(NotificationManager::class.java)

    fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_BATTERY,
            context.getString(R.string.channel_battery),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = context.getString(R.string.channel_battery_description) }
        manager?.createNotificationChannel(channel)
    }

    /** "Name battery at N%"; opens the app. */
    @SuppressLint("MissingPermission")
    fun lowBattery(device: ManagedDevice, percent: Int): Boolean {
        val address = device.address
        val reason = when {
            manager == null -> "no notification service"
            !enabled() -> "notifications are off in Settings"
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                "notification permission not granted"
            !manager.areNotificationsEnabled() -> "notifications blocked for the app"
            else -> null
        }
        if (reason != null) {
            log("notify_skipped", "low battery notification not shown: $reason", address)
            return false
        }
        val intent = (context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent().setPackage(context.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val n = Notification.Builder(context, CHANNEL_BATTERY)
            .setSmallIcon(R.drawable.ic_stat_battery_low)
            .setContentTitle(context.getString(R.string.low_battery_title, device.displayName, percent))
            .setContentIntent(PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setAutoCancel(true)
            .build()
        manager?.notify(address.hashCode(), n)
        log("notify", "low battery notification shown", address)
        return true
    }

    companion object {
        const val CHANNEL_BATTERY = "battery"
    }
}
