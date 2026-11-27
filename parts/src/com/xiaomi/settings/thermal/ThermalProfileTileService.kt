/*
 * Copyright (C) 2024 Paranoid Android
 * Copyright (C) 2026 Luxured
 * SPDX-License-Identifier: Apache-2.0
 */
package com.xiaomi.settings.thermal

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.xiaomi.settings.R

class ThermalProfileTileService : TileService() {
    companion object {
        private const val THEMRAL_PROFILE_DEFAULT = 50
        private const val THEMRAL_PROFILE_MPERFORMANCE = 6
        private const val THEMRAL_PROFILE_MBATTERY = 1
        private const val THEMRAL_PROFILE_MGAME = 19

        fun refresh(context: Context) {
            TileService.requestListeningState(context,
                ComponentName(context, ThermalProfileTileService::class.java))
        }
    }

    private fun updateUI() {
        val tile = qsTile ?: return
        val profile = PerAppThermalStore.getActiveProfile()
        val name = PerAppThermalStore.getProfileName(this, profile)
        tile.label = getString(R.string.thermalprofile_title)
        tile.subtitle = if (PerAppThermalStore.isAppProfileActive()) {
            getString(R.string.thermalprofile_tile_per_app, name)
        } else {
            name
        }
        tile.icon = Icon.createWithResource(this, when (profile) {
            THEMRAL_PROFILE_DEFAULT -> R.drawable.ic_thermal_default
            THEMRAL_PROFILE_MPERFORMANCE -> R.drawable.ic_thermal_performance
            THEMRAL_PROFILE_MBATTERY -> R.drawable.ic_thermal_battery
            THEMRAL_PROFILE_MGAME -> R.drawable.ic_thermal_gaming
            else -> R.drawable.ic_thermal_default
        })
        tile.state = Tile.STATE_ACTIVE
        tile.updateTile()
    }

    override fun onStartListening() {
        super.onStartListening()
        updateUI()
    }

    override fun onStopListening() {
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val currentThermalProfile = PerAppThermalStore.getGlobalProfile(this)
        val newThermalProfile = when (currentThermalProfile) {
            THEMRAL_PROFILE_DEFAULT -> THEMRAL_PROFILE_MPERFORMANCE
            THEMRAL_PROFILE_MPERFORMANCE -> THEMRAL_PROFILE_MBATTERY
            THEMRAL_PROFILE_MBATTERY -> THEMRAL_PROFILE_MGAME
            THEMRAL_PROFILE_MGAME -> THEMRAL_PROFILE_DEFAULT
            else -> THEMRAL_PROFILE_DEFAULT
        }
        PerAppThermalStore.setGlobalProfile(this, newThermalProfile)
        updateUI()
    }
}
