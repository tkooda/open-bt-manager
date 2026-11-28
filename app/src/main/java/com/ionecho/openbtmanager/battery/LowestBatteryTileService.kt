package com.ionecho.openbtmanager.battery

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.ionecho.openbtmanager.MainActivity
import com.ionecho.openbtmanager.OpenBtManagerApp
import com.ionecho.openbtmanager.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Lowest battery" tile: the managed device with the lowest latest level. Tap opens the app. */
class LowestBatteryTileService : TileService() {
    override fun onStartListening() {
        val container = (application as OpenBtManagerApp).container
        container.appScope.launch {
            val samples = container.database.batterySampleDao()
            val lowest = container.database.managedDeviceDao().observeAll().first()
                .filter { it.managed }
                .mapNotNull { device -> samples.latest(device.address)?.let { device to it.percent } }
                .minByOrNull { it.second }
            val subtitle = lowest?.let { (device, percent) -> getString(R.string.tile_lowest_battery_value, device.displayName, percent) }
                ?: getString(R.string.tile_lowest_battery_none)
            withContext(Dispatchers.Main) {
                qsTile?.apply {
                    state = Tile.STATE_INACTIVE
                    this.subtitle = subtitle
                    updateTile()
                }
            }
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
