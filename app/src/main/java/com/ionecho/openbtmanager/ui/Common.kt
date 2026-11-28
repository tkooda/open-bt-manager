package com.ionecho.openbtmanager.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import com.ionecho.openbtmanager.R
import com.ionecho.openbtmanager.core.bluetooth.BtDeviceInfo

fun BtDeviceInfo.label(): String? = alias ?: name

fun Context.toast(resId: Int) {
    Toast.makeText(this, resId, Toast.LENGTH_SHORT).show()
}

fun Context.copyToClipboard(label: String, value: String) {
    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, value))
    toast(R.string.copied)
}

/** Opens the system Bluetooth settings. Returns false if no activity handles it. */
fun Context.openBluetoothSettings(): Boolean = try {
    startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
    true
} catch (_: ActivityNotFoundException) {
    false
}
