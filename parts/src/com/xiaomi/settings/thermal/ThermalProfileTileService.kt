/*
 * Copyright (C) 2024 Paranoid Android
 * Copyright (C) 2026 Luxured
 * SPDX-License-Identifier: Apache-2.0
 */
package com.xiaomi.settings.thermal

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
    }

    private fun updateUI(profile: Int) {
        val tile = qsTile
        tile.label = getString(R.string.thermalprofile_title)
        tile.subtitle = when (profile) {
            THEMRAL_PROFILE_DEFAULT -> getString(R.string.thermalprofile_default)
            THEMRAL_PROFILE_MPERFORMANCE -> getString(R.string.thermalprofile_performance)
            THEMRAL_PROFILE_MBATTERY -> getString(R.string.thermalprofile_battery)
            THEMRAL_PROFILE_MGAME -> getString(R.string.thermalprofile_game)
            else -> getString(R.string.thermalprofile_unknown)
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
        updateUI(PerAppThermalStore.getGlobalProfile(this))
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
        updateUI(newThermalProfile)
    }
}
