package com.ionecho.openbtmanager.reconnect

import android.companion.AssociationInfo
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.os.Build
import androidx.annotation.RequiresApi
import com.ionecho.openbtmanager.AppContainer
import com.ionecho.openbtmanager.OpenBtManagerApp
import com.ionecho.openbtmanager.feature.reconnect.Trigger
import kotlinx.coroutines.launch

/** Receives companion device presence events and fires PRESENCE_APPEARED. */
class CompanionPresenceService : CompanionDeviceService() {
    private val container: AppContainer get() = (application as OpenBtManagerApp).container

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        val id = event.associationId
        val type = event.event
        container.appScope.launch {
            val address = container.database.managedDeviceDao().getByAssociationId(id)?.address
                ?: container.presence.addressOf(id)
            container.reconnectLog("cdm_presence", "presence event ${eventName(type)} (association $id)", address)
            if (address != null && (type == DevicePresenceEvent.EVENT_BLE_APPEARED || type == DevicePresenceEvent.EVENT_BT_CONNECTED)) {
                appeared(address)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        val address = associationInfo.deviceMacAddress?.toString()?.uppercase()
        container.reconnectLog("cdm_presence", "device appeared (association ${associationInfo.id})", address)
        if (address != null) appeared(address)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onDeviceDisappeared(associationInfo: AssociationInfo) {
        container.reconnectLog(
            "cdm_presence",
            "device disappeared (association ${associationInfo.id})",
            associationInfo.deviceMacAddress?.toString()?.uppercase(),
        )
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onDeviceAppeared(address: String) {
        container.reconnectLog("cdm_presence", "device appeared", address.uppercase())
        appeared(address.uppercase())
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onDeviceDisappeared(address: String) {
        container.reconnectLog("cdm_presence", "device disappeared", address.uppercase())
    }

    private fun appeared(address: String) {
        container.reconnect.trigger(Trigger.PRESENCE_APPEARED, address)
        DeviceKeeperService.start(this, container, 0)
    }
}

private fun eventName(type: Int) = when (type) {
    DevicePresenceEvent.EVENT_BLE_APPEARED -> "BLE appeared"
    DevicePresenceEvent.EVENT_BLE_DISAPPEARED -> "BLE disappeared"
    DevicePresenceEvent.EVENT_BT_CONNECTED -> "BT connected"
    DevicePresenceEvent.EVENT_BT_DISCONNECTED -> "BT disconnected"
    else -> "event $type"
}
