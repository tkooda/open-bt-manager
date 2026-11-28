package com.ionecho.openbtmanager.reconnect

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ionecho.openbtmanager.OpenBtManagerApp
import com.ionecho.openbtmanager.feature.reconnect.Trigger

/** After boot: fires the BOOT trigger. The app start itself starts the keeper when needed. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val container = (context.applicationContext as OpenBtManagerApp).container
        container.reconnectLog("boot", "boot completed", null)
        container.reconnect.triggerAll(Trigger.BOOT)
    }
}

/** Bluetooth turned on: fires the BT_ON trigger, in case the process was not running. */
class BluetoothStateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
        if (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR) != BluetoothAdapter.STATE_ON) return
        val container = (context.applicationContext as OpenBtManagerApp).container
        container.reconnectLog("bluetooth_on", "Bluetooth on (manifest receiver)", null)
        container.reconnect.triggerAll(Trigger.BT_ON)
    }
}
