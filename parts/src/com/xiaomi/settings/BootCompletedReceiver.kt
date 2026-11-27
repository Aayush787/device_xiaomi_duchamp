/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder;
import android.hardware.display.DisplayManager;
import android.util.Log
import android.view.Display;
import android.view.Display.HdrCapabilities;
import androidx.preference.PreferenceManager
import com.xiaomi.settings.bypasscharging.BypassChargingService
import com.xiaomi.settings.corecontrol.CoreControlProfilePolicy
import com.xiaomi.settings.display.ColorService
import com.xiaomi.settings.thermal.ThermalAutoModeService
import com.xiaomi.settings.thermal.ThermalProfileFragment
import com.xiaomi.settings.touchsampling.TouchSamplingService
import com.xiaomi.settings.utils.FileUtils
import com.xiaomi.settings.turbocharging.ChargeController
import com.xiaomi.settings.turbocharging.PerAppBypassService
import com.xiaomi.settings.turbocharging.PerAppBypassStore
import com.xiaomi.settings.turbocharging.TurboChargingService;

class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (DEBUG) Log.d(TAG, "Received boot completed intent: ${intent.action}")
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> onBootCompleted(context)
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> onLockedBootCompleted(context)
        }

        // Override HDR types
        val displayManager = context.getSystemService(DisplayManager::class.java)
        displayManager.overrideHdrTypes(
            Display.DEFAULT_DISPLAY,
            intArrayOf(
                HdrCapabilities.HDR_TYPE_DOLBY_VISION,
                HdrCapabilities.HDR_TYPE_HDR10,
                HdrCapabilities.HDR_TYPE_HLG,
                HdrCapabilities.HDR_TYPE_HDR10_PLUS
            )
        )

        // Restore thermal profile from SharedPreferences
        restoreThermalProfile(context)

        // Restore touch sampling after the thermal profile has been written.
        TouchSamplingService.updateService(context)

        // Re-start thermal automation if it was enabled before reboot
        if (ThermalAutoModeService.isEnabled(context)) {
            context.startService(Intent(context, ThermalAutoModeService::class.java))
        }
    }

    private fun onBootCompleted(context: Context) {
    }

    private fun onLockedBootCompleted(context: Context) {
        // Bypass Charging: safely reset bypass and restore the saved charge
        // profile before anything else touches the charging nodes.
        ChargeController.onBoot(context)
        PerAppBypassStore.setAutoActive(context, false)

        // Display
        ColorService.startService(context)

        // Start TurboChargingService
        val turboChargingIntent = Intent(context, TurboChargingService::class.java)
        context.startService(turboChargingIntent)

        // Keep the bypass status publisher available for charger
        // attach/detach events and tile/status-card updates.
        context.startService(Intent(context, BypassChargingService::class.java))

        // Start the per-app bypass watcher when its automation is armed.
        if (PerAppBypassStore.isEnabled(context)) {
            PerAppBypassService.start(context)
        }
    }

    private fun restoreThermalProfile(context: Context) {
        val storedValue = PreferenceManager.getDefaultSharedPreferences(context)
            .getString(
                ThermalProfileFragment.PREF_THERMAL_PROFILE,
                ThermalProfileFragment.THERMAL_PROFILE_DEFAULT.toString()
            )

        val profile = storedValue?.toIntOrNull()
            ?: ThermalProfileFragment.THERMAL_PROFILE_DEFAULT

        val previousProfile = FileUtils.readLineInt(
            ThermalProfileFragment.THERMAL_PROFILE_PATH
        )

        FileUtils.writeLine(ThermalProfileFragment.THERMAL_PROFILE_PATH, profile)

        if (previousProfile != profile) {
            CoreControlProfilePolicy.applyForProfile(context, profile)
        }

        if (DEBUG) Log.d(TAG, "Restored thermal profile: $profile")
    }

    companion object {
        private const val TAG = "BootReceiver"
        private val DEBUG = Log.isLoggable(TAG, Log.DEBUG)
    }
}
