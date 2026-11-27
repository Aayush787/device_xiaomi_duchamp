/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.thermal

import android.app.KeyguardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.PowerManager
import androidx.preference.PreferenceManager
import com.xiaomi.settings.corecontrol.CoreControlProfilePolicy
import com.xiaomi.settings.utils.FileUtils
import com.xiaomi.settings.utils.ForegroundAppDetector

object PerAppThermalStore {

    const val PREF_ENABLED = "per_app_thermal_enabled"
    private const val PREF_APP_PREFIX = "per_app_thermal_profile_"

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
        val profile = when {
            !screenOn && autoMode -> ThermalProfileFragment.THERMAL_PROFILE_MBATTERY
            screenOn && isEnabled(context) && keyguard?.isKeyguardLocked != true -> {
                val pkg = ForegroundAppDetector.getForegroundPackageName(context)
                getAppProfile(context, pkg) ?: getGlobalProfile(context)
            }
            else -> getGlobalProfile(context)
        }

        val path = ThermalProfileFragment.THERMAL_PROFILE_PATH
        if (force || FileUtils.readLineInt(path) != profile) {
            if (FileUtils.writeLine(path, profile.toString())) {
                CoreControlProfilePolicy.applyForProfile(context, profile)
            }
        }
    }
}
