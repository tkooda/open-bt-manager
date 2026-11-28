package com.ionecho.openbtmanager.feature.reconnect

import android.bluetooth.le.ScanFilter
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.ObservingDevicePresenceRequest
import android.content.Context
import android.content.IntentSender
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.Transport

/**
 * Companion device association and presence observation for one managed device (by MAC).
 * API 36+ observes by association id; API 31-35 by address. Association ids exist from API 33.
 */
class CompanionPresence(
    context: Context,
    private val log: (String, String, String?) -> Unit,
) {
    private val context = context.applicationContext
    private val cdm = this.context.getSystemService(CompanionDeviceManager::class.java)

    /** Association id for [address] (API 33+), or null. */
    fun associationId(address: String): Int? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) association(address)?.id else null

    /** Address of association [id], uppercase, or null. */
    fun addressOf(id: Int): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            cdm?.myAssociations?.firstOrNull { it.id == id }?.deviceMacAddress?.toString()?.uppercase()
        } else {
            null
        }

    fun isAssociated(address: String): Boolean = when {
        cdm == null -> false
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> association(address) != null
        else -> @Suppress("DEPRECATION") cdm.associations.any { it.equals(address, ignoreCase = true) }
    }

    /**
     * Asks the system to associate [device]. [onPending] gets the confirmation dialog to launch
     * from an Activity; [onCreated] gets the new id (API 33+; null below, where the dialog
     * result is the only signal).
     */
    fun associate(device: ManagedDevice, onPending: (IntentSender) -> Unit, onCreated: (Int?) -> Unit) {
        val manager = cdm ?: run {
            log("cdm_associate", "failed: no companion device service", device.address)
            return
        }
        val request = AssociationRequest.Builder().setSingleDevice(true).apply {
            if (device.transport != Transport.CLASSIC) {
                val scan = ScanFilter.Builder().setDeviceAddress(device.address).build()
                addDeviceFilter(BluetoothLeDeviceFilter.Builder().setScanFilter(scan).build())
            }
            if (device.transport != Transport.LE) {
                addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(device.address).build())
            }
        }.build()
        val callback = object : CompanionDeviceManager.Callback() {
            @Deprecated("Replaced by onAssociationPending on API 33")
            override fun onDeviceFound(intentSender: IntentSender) = pending(intentSender)

            override fun onAssociationPending(intentSender: IntentSender) = pending(intentSender)

            @RequiresApi(Build.VERSION_CODES.TIRAMISU)
            override fun onAssociationCreated(associationInfo: AssociationInfo) {
                log("cdm_associate", "association created: id=${associationInfo.id}", device.address)
                onCreated(associationInfo.id)
            }

            override fun onFailure(error: CharSequence?) {
                log("cdm_associate", "failed: $error", device.address)
            }

            private fun pending(sender: IntentSender) {
                log("cdm_associate", "waiting for the user to confirm the system dialog", device.address)
                onPending(sender)
            }
        }
        log("cdm_associate", "requesting association (${device.transport}, single device)", device.address)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            manager.associate(request, context.mainExecutor, callback)
        } else {
            @Suppress("DEPRECATION")
            manager.associate(request, callback, Handler(Looper.getMainLooper()))
        }
    }

    /** Starts presence observation. Returns false and logs when it cannot. */
    fun startObserving(device: ManagedDevice): Boolean = observe(device, start = true)

    fun stopObserving(device: ManagedDevice): Boolean = observe(device, start = false)

    private fun observe(device: ManagedDevice, start: Boolean): Boolean {
        val verb = if (start) "start" else "stop"
        val manager = cdm ?: return false
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                val id = device.cdmAssociationId ?: associationId(device.address)
                if (id == null) {
                    log("cdm_presence", "$verb observing skipped: no association", device.address)
                    return false
                }
                val request = ObservingDevicePresenceRequest.Builder().setAssociationId(id).build()
                if (start) manager.startObservingDevicePresence(request) else manager.stopObservingDevicePresence(request)
                log("cdm_presence", "$verb observing presence (association $id)", device.address)
            } else {
                if (!isAssociated(device.address)) {
                    log("cdm_presence", "$verb observing skipped: no association", device.address)
                    return false
                }
                @Suppress("DEPRECATION")
                if (start) manager.startObservingDevicePresence(device.address) else manager.stopObservingDevicePresence(device.address)
                log("cdm_presence", "$verb observing presence (by address)", device.address)
            }
            true
        } catch (e: Exception) {
            log("cdm_presence", "$verb observing failed: ${e.javaClass.simpleName}: ${e.message}", device.address)
            false
        }
    }

    private fun association(address: String): AssociationInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            cdm?.myAssociations?.firstOrNull { it.deviceMacAddress?.toString().equals(address, ignoreCase = true) }
        } else {
            null
        }
}
