package com.ionecho.openbtmanager.reconnect

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ionecho.openbtmanager.OpenBtManagerApp
import com.ionecho.openbtmanager.feature.reconnect.Trigger

/** After boot: re-arms presence and fires the BOOT trigger. The app start starts the keeper when needed. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val container = (context.applicationContext as OpenBtManagerApp).container
        container.reconnectLog("boot", "boot completed", null)
        container.coordinator.rearm("boot")
        container.reconnect.triggerAll(Trigger.BOOT)
    }
}

/** Bluetooth turned on: re-arms presence and fires BT_ON, in case the process was not running. */
class BluetoothStateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
        if (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR) != BluetoothAdapter.STATE_ON) return
        val container = (context.applicationContext as OpenBtManagerApp).container
        container.reconnectLog("bluetooth_on", "Bluetooth on (manifest receiver)", null)
        container.coordinator.rearm("Bluetooth on")
        container.reconnect.triggerAll(Trigger.BT_ON)
    }
}

/** Delivery target of the opt-in scan fallback. */
class ScanResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        (context.applicationContext as OpenBtManagerApp).container.scanFallback.onResult(intent)
    }
}
