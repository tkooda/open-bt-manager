package com.ionecho.openbtmanager.feature.reconnect

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/**
 * Opt-in BLE scan, filtered to managed MACs, delivered to [receiver] by PendingIntent. A hit
 * calls [onHit] at most once per [HIT_INTERVAL_MS] per device.
 */
class ScanFallback(
    context: Context,
    receiver: Class<out BroadcastReceiver>,
    private val log: (String, String, String?) -> Unit,
    private val onHit: (String) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val context = context.applicationContext
    private val adapter = this.context.getSystemService(BluetoothManager::class.java)?.adapter
    private val pending = PendingIntent.getBroadcast(
        this.context,
        0,
        Intent(this.context, receiver),
        // Mutable: the system adds the scan results as extras.
        PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    private var active: Set<String> = emptySet()
    private val lastHit = HashMap<String, Long>()

    /** Scans for [addresses]; an empty set stops the scan. */
    @Synchronized
    @SuppressLint("MissingPermission")
    fun update(addresses: Set<String>) {
        if (addresses == active) return
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null || context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
            if (addresses.isNotEmpty()) log("scan_fallback", "cannot scan: Bluetooth off or BLUETOOTH_SCAN not granted", null)
            active = emptySet()
            return
        }
        if (active.isNotEmpty()) {
            scanner.stopScan(pending)
            log("scan_fallback", "scan stopped", null)
        }
        active = emptySet()
        if (addresses.isEmpty()) return
        val filters = addresses.map { ScanFilter.Builder().setDeviceAddress(it).build() }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_POWER).build()
        val code = scanner.startScan(filters, settings, pending)
        if (code == 0) {
            active = addresses
            log("scan_fallback", "scanning for ${addresses.size} device(s): ${addresses.joinToString()}", null)
        } else {
            log("scan_fallback", "startScan failed: error $code", null)
        }
    }

    /** Handles a delivery to the receiver. */
    fun onResult(intent: Intent) {
        val error = intent.getIntExtra(BluetoothLeScanner.EXTRA_ERROR_CODE, 0)
        if (error != 0) {
            log("scan_fallback", "scan error $error", null)
            return
        }
        val results = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT, ScanResult::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra(BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT)
        }
        val now = clock()
        results.orEmpty().map { it.device.address.uppercase() to it.rssi }.distinctBy { it.first }.forEach { (address, rssi) ->
            val fresh = synchronized(lastHit) {
                val last = lastHit[address]
                (last == null || now - last >= HIT_INTERVAL_MS).also { if (it) lastHit[address] = now }
            }
            if (fresh) {
                log("scan_fallback", "scan hit rssi=$rssi -> PRESENCE_APPEARED", address)
                onHit(address)
            }
        }
    }

    private companion object {
        const val HIT_INTERVAL_MS = 60_000L
    }
}
