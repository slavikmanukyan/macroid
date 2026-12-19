package dev.macroid.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Quick Settings tile seam. Tapping SHOULD toggle the foreground sync service.
 */
class MacroidTileService : TileService() {
    override fun onStartListening() {
        qsTile?.state = Tile.STATE_INACTIVE
        qsTile?.updateTile()
    }

    override fun onClick() {
        val tile = qsTile ?: return
        tile.state = if (tile.state == Tile.STATE_ACTIVE) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        tile.updateTile()
    }
}
