package dev.macroid.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.macroid.clipboard.ClipboardPushActivity
import dev.macroid.clipboard.ClipboardPushReason

/**
 * Quick Settings tile: launches [ClipboardPushActivity] so the app briefly
 * gains focus, reads the clipboard, pushes, and finishes. Does not toggle a
 * background watcher (Android 10+ cannot read the clipboard from a tile service).
 */
class MacroidTileService : TileService() {
    override fun onStartListening() {
        qsTile?.state = Tile.STATE_INACTIVE
        qsTile?.label = getString(dev.macroid.R.string.tile_label)
        qsTile?.updateTile()
    }

    override fun onClick() {
        val intent = Intent(this, ClipboardPushActivity::class.java).apply {
            putExtra(ClipboardPushActivity.EXTRA_REASON, ClipboardPushReason.QUICK_SETTINGS_TILE.name)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (Build.VERSION.SDK_INT >= 34) {
            val pending = PendingIntent.getActivity(
                this,
                3,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
