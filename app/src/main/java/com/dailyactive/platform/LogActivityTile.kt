package com.dailyactive.platform

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class LogActivityTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    @Suppress("DEPRECATION")
    override fun onClick() {
        super.onClick()
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(logPendingIntent(this))
        } else {
            startActivityAndCollapse(logIntent(this).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
