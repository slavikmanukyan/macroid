package dev.macroid.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.macroid.R
import dev.macroid.clipboard.ClipboardPushReason

/**
 * Quick Settings tile that opens [ClipboardPushActivity] so the app briefly
 * gains focus, reads the clipboard, and pushes it to the paired Mac.
 *
 * API 34+ requires [startActivityAndCollapse] with a [PendingIntent]. Older
 * releases use the legacy Intent overload.
 */
open class ClipboardPushTileService : TileService() {
    override fun onStartListening() {
        qsTile?.state = Tile.STATE_INACTIVE
        qsTile?.label = getString(R.string.tile_label)
        qsTile?.updateTile()
    }

    // The PendingIntent overload is unavailable below API 34.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val intent = Intent(this, ClipboardPushActivity::class.java).apply {
            putExtra(ClipboardPushActivity.EXTRA_REASON, ClipboardPushReason.QUICK_SETTINGS_TILE.name)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (Build.VERSION.SDK_INT >= 34) {
            val pending = PendingIntent.getActivity(
                this,
                REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        private const val REQUEST_CODE = 34
    }
}
