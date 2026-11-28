package com.ionecho.openbtmanager.reconnect

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.ionecho.openbtmanager.OpenBtManagerApp

/** "Reconnect devices" tile: a connect request for every managed device with mode other than Off. */
class ReconnectTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        val container = (application as OpenBtManagerApp).container
        container.reconnectLog("tile", "Reconnect devices tile tapped", null)
        container.reconnect.userConnectAll("quick settings tile")
    }
}
