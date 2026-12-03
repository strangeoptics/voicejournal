package com.example.voicejournal

import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Quick Settings tile allowing one-tap voice entry dictation—even directly from the lock screen—
 * by launching the privacy-isolated [QuickRecordActivity].
 */
class QuickRecordTileService : TileService() {

    override fun onTileAdded() {
        super.onTileAdded()
        updateTileState()
    }

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    private fun updateTileState() {
        qsTile?.let { tile ->
            tile.state = Tile.STATE_INACTIVE
            tile.label = getString(R.string.qs_tile_label)
            tile.subtitle = getString(R.string.qs_tile_subtitle)
            tile.icon = Icon.createWithResource(this, R.drawable.ic_quick_record_mic)
            tile.updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val pendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_CODE_QUICK_RECORD,
            QuickRecordActivity.newIntent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        startActivityAndCollapse(pendingIntent)
    }

    companion object {
        private const val REQUEST_CODE_QUICK_RECORD = 2001

        fun requestAddTile(context: Context, onResult: (Int) -> Unit) {
            val statusBarManager = context.getSystemService(StatusBarManager::class.java)
            if (statusBarManager == null) {
                onResult(StatusBarManager.TILE_ADD_REQUEST_ERROR_REQUEST_IN_PROGRESS)
                return
            }
            statusBarManager.requestAddTileService(
                ComponentName(context, QuickRecordTileService::class.java),
                context.getString(R.string.qs_tile_label),
                Icon.createWithResource(context, R.drawable.ic_quick_record_mic),
                context.mainExecutor,
                onResult
            )
        }
    }
}
