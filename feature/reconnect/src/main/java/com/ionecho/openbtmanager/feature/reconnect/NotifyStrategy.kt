package com.ionecho.openbtmanager.feature.reconnect

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.ionecho.openbtmanager.core.data.ManagedDevice

/**
 * Tier 0 for devices the app cannot connect itself: posts "Name is nearby. Tap to connect",
 * or, when the user is in the app, opens the system Bluetooth settings.
 */
class NotifyStrategy(
    context: Context,
    private val notifier: ReconnectNotifier,
    private val log: (String, String, String?) -> Unit,
) : ReconnectStrategy {
    private val context = context.applicationContext

    override val name = "notify"

    override suspend fun attempt(device: ManagedDevice, attempt: Int, interactive: Boolean): Outcome {
        if (!interactive) {
            // Retrying cannot help when the notification is blocked; the notifier logs why.
            notifier.nearby(device)
            return Outcome.HANDED_TO_USER
        }
        return try {
            context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            log("open_settings", "opened system Bluetooth settings; connect there", device.address)
            Outcome.HANDED_TO_USER
        } catch (_: ActivityNotFoundException) {
            log("open_settings", "failed: no Bluetooth settings screen", device.address)
            Outcome.FAILED
        }
    }

    override fun release(address: String) {
        notifier.cancelNearby(address)
    }
}
