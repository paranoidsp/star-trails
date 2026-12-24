package org.wisefowl.startrails.astronomy.redlight

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Quick Settings tile for one-tap toggling of the system-wide Red Light Filter.
 */
class RedFilterTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        if (RedFilterService.isEnabled.value) {
            RedFilterService.stop(this)
            updateTileUi(enabled = false, level = RedFilterService.intensity.value)
            return
        }

        if (Settings.canDrawOverlays(this)) {
            val level = RedFilterService.loadSavedIntensity(this)
            RedFilterService.start(this, level)
            updateTileUi(enabled = true, level = level)
        } else {
            val intent = Intent(this, RedLightActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this,
                    10,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
    }

    private fun syncTile() {
        val enabled = RedFilterService.isEnabled.value
        val level = RedFilterService.loadSavedIntensity(this)
        updateTileUi(enabled, level)
    }

    private fun updateTileUi(enabled: Boolean, level: Int) {
        val tile = qsTile ?: return
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Red Light"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (enabled) "$level%" else "Off"
        }
        tile.updateTile()
    }
}
