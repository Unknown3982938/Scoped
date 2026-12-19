package com.scoped.app.overlay

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.scoped.app.MainActivity

/**
 * A Quick Settings tile, so the sight can be switched on or off from the notification shade
 * without leaving the game.
 */
class ScopedTileService : TileService() {
    private val handler = Handler(Looper.getMainLooper())

    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        if (OverlayStatus.running) {
            OverlayService.stop(this)
        } else if (!Settings.canDrawOverlays(this)) {
            openApp()
        } else {
            try {
                OverlayService.start(this)
            } catch (ignored: Exception) {
                openApp()
            }
        }
        // The service flips its status a moment after being asked to start or stop.
        handler.postDelayed({ refresh() }, 450)
    }

    private fun refresh() {
        val tile = qsTile ?: return
        tile.state = if (OverlayStatus.running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Scoped sight"
        tile.updateTile()
    }

    @Suppress("DEPRECATION")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            )
        } else {
            startActivityAndCollapse(intent)
        }
    }
}
