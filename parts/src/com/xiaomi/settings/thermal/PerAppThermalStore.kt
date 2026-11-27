/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.thermal

import android.app.KeyguardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.PowerManager
import android.widget.Toast
import androidx.preference.PreferenceManager
import com.xiaomi.settings.R
import com.xiaomi.settings.corecontrol.CoreControlProfilePolicy
import com.xiaomi.settings.utils.FileUtils
import com.xiaomi.settings.utils.ForegroundAppDetector

object PerAppThermalStore {

    const val PREF_ENABLED = "per_app_thermal_enabled"
    private const val PREF_APP_PREFIX = "per_app_thermal_profile_"

    private data class ActiveProfile(val profile: Int, val packageName: String? = null)

    private var activeProfile: ActiveProfile? = null
    private var lastToast: Toast? = null

    fun getActiveProfile(): Int = activeProfile?.profile
        ?: FileUtils.readLineInt(ThermalProfileFragment.THERMAL_PROFILE_PATH)

    fun isAppProfileActive(): Boolean = activeProfile?.packageName != null

    fun getProfileName(context: Context, profile: Int): String = context.getString(when (profile) {
        ThermalProfileFragment.THERMAL_PROFILE_DEFAULT -> R.string.thermalprofile_default
        ThermalProfileFragment.THERMAL_PROFILE_MPERFORMANCE -> R.string.thermalprofile_performance
        ThermalProfileFragment.THERMAL_PROFILE_MBATTERY -> R.string.thermalprofile_battery
        ThermalProfileFragment.THERMAL_PROFILE_MGAME -> R.string.thermalprofile_game
        else -> R.string.thermalprofile_unknown
    })

    private fun prefs(context: Context): SharedPreferences =
        PreferenceManager.getDefaultSharedPreferences(context)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(PREF_ENABLED, false)

    fun getAppProfile(context: Context, packageName: String): Int? =
        prefs(context).getString(PREF_APP_PREFIX + packageName, null)?.toIntOrNull()

    fun setAppProfile(context: Context, packageName: String, profile: Int?) {
        val key = PREF_APP_PREFIX + packageName
        val editor = prefs(context).edit()
        if (profile == null) editor.remove(key)
        else editor.putString(key, profile.toString())
        editor.apply()
    }

    fun count(context: Context): Int = prefs(context).all.keys.count {
        it.startsWith(PREF_APP_PREFIX)
    }

    fun getGlobalProfile(context: Context): Int = prefs(context).getString(
        ThermalProfileFragment.PREF_THERMAL_PROFILE,
        ThermalProfileFragment.THERMAL_PROFILE_DEFAULT.toString()
    )?.toIntOrNull() ?: ThermalProfileFragment.THERMAL_PROFILE_DEFAULT

    fun setGlobalProfile(context: Context, profile: Int) {
        prefs(context).edit()
            .putString(ThermalProfileFragment.PREF_THERMAL_PROFILE, profile.toString())
            .apply()
        applyCurrentProfile(context, force = true)
    }

    fun isScreenOn(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isInteractive ?: true

    fun applyCurrentProfile(context: Context, force: Boolean = false) {
        val screenOn = isScreenOn(context)
        val autoMode = prefs(context).getBoolean(ThermalProfileFragment.PREF_AUTO_MODE, false)
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val global = ActiveProfile(getGlobalProfile(context))
        val previous = activeProfile
        val desired = when {
            !screenOn && autoMode -> ActiveProfile(ThermalProfileFragment.THERMAL_PROFILE_MBATTERY)
            screenOn && isEnabled(context) && keyguard?.isKeyguardLocked != true -> {
                val foreground = ForegroundAppDetector.getForegroundPackageName(context)
                val pkg = if (foreground == "com.android.systemui") previous?.packageName
                    else foreground
                val profile = pkg?.let { getAppProfile(context, it) }
                if (profile != null) ActiveProfile(profile, pkg) else global
            }
            else -> global
        }

        val path = ThermalProfileFragment.THERMAL_PROFILE_PATH
        val needsWrite = force || FileUtils.readLineInt(path) != desired.profile
        if (needsWrite) {
            if (!FileUtils.writeLine(path, desired.profile.toString())) return
            CoreControlProfilePolicy.applyForProfile(context, desired.profile)
        }

        activeProfile = desired
        if (previous != desired) {
            ThermalProfileTileService.refresh(context)
            if (desired.packageName != null || previous?.packageName != null) {
                showProfileToast(context, desired)
            }
        }
    }

    private fun showProfileToast(context: Context, active: ActiveProfile) {
        val profile = getProfileName(context, active.profile)
        val pkg = active.packageName
        val message = if (pkg != null) {
            val label = try {
                context.packageManager.getApplicationLabel(
                    context.packageManager.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Exception) {
                pkg
            }
            context.getString(R.string.thermalprofile_per_app_engaged_toast, profile, label)
        } else {
            context.getString(R.string.thermalprofile_per_app_released_toast, profile)
        }
        try {
            lastToast?.cancel()
            lastToast = Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).also {
                it.show()
            }
        } catch (_: Exception) {}
    }
}
