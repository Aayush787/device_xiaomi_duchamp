/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.touchsampling

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.xiaomi.settings.R

class TouchSamplingTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (!TouchSamplingController.isSupported()) return
        PerAppTouchSamplingStore.setGlobalEnabled(this, !PerAppTouchSamplingStore.isGlobalEnabled(this))
        TouchSamplingService.updateService(this)
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val supported = TouchSamplingController.isSupported()
        val global = PerAppTouchSamplingStore.isGlobalEnabled(this)
        val active = supported && TouchSamplingController.readState() == true
        tile.state = when {
            !supported -> Tile.STATE_UNAVAILABLE
            active -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.subtitle = getString(when {
            !supported -> R.string.htsr_unavailable
            global && active -> R.string.htsr_tile_on
            global -> R.string.htsr_tile_pending
            active -> R.string.htsr_tile_per_app
            else -> R.string.htsr_tile_off
        })
        tile.updateTile()
    }

    companion object {
        fun refresh(context: Context) {
            TileService.requestListeningState(context, ComponentName(context, TouchSamplingTileService::class.java))
        }
    }
}
