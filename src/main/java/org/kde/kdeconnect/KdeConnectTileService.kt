package org.kde.kdeconnect

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi

@RequiresApi(Build.VERSION_CODES.N)
class KdeConnectTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()

        val tile = qsTile ?: return
        val paused = BackgroundService.isUserPaused(applicationContext)

        tile.state = if (paused) {
            Tile.STATE_INACTIVE
        } else {
            Tile.STATE_ACTIVE
        }

        tile.updateTile()
    }



    override fun onClick() {
        super.onClick()

        val paused = BackgroundService.isUserPaused(applicationContext)
        val tile = qsTile ?: return

        if (paused) {
            // TURN ON
            BackgroundService.setUserPaused(applicationContext, false)
            tile.state = Tile.STATE_ACTIVE
            tile.updateTile()
            BackgroundService.Start(applicationContext)

        } else {
            // TURN OFF
            BackgroundService.setUserPaused(applicationContext, true)
            tile.state = Tile.STATE_INACTIVE
            tile.updateTile()
            BackgroundService.shutdown(applicationContext)
        }
    }

    override fun onTileAdded() {
        super.onTileAdded()
        updateTileState()
    }


    private fun updateTileState() {
        val tile = qsTile ?: return

        val paused = BackgroundService.isUserPaused(applicationContext)

        tile.state = if (paused) {
            Tile.STATE_INACTIVE
        } else {
            Tile.STATE_ACTIVE
        }

        tile.updateTile()
    }
}
