/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.turbocharging

import android.content.Context
import android.content.SharedPreferences

import androidx.preference.PreferenceManager

object PerAppBypassStore {

    const val PREF_ENABLED = "per_app_bypass_enabled"
    const val PREF_APPS = "per_app_bypass_apps"
    const val PREF_AUTO_ACTIVE = "per_app_bypass_auto_active"

    private fun prefs(context: Context): SharedPreferences =
        PreferenceManager.getDefaultSharedPreferences(context)

    @JvmStatic
    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(PREF_ENABLED, false)

    @JvmStatic
    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(PREF_ENABLED, enabled).apply()
    }

    @JvmStatic
    fun getApps(context: Context): Set<String> =
        prefs(context).getStringSet(PREF_APPS, emptySet())?.toSet() ?: emptySet()

    @JvmStatic
    fun setAppEnabled(context: Context, packageName: String, enabled: Boolean) {
        val updated = getApps(context).toMutableSet()
        if (enabled) updated.add(packageName) else updated.remove(packageName)
        prefs(context).edit().putStringSet(PREF_APPS, updated).apply()
    }

    @JvmStatic
    fun count(context: Context): Int = getApps(context).size

    /** True while bypass charging is on because of a selected app, not the user. */
    @JvmStatic
    fun isAutoActive(context: Context): Boolean =
        prefs(context).getBoolean(PREF_AUTO_ACTIVE, false)

    @JvmStatic
    fun setAutoActive(context: Context, active: Boolean) {
        prefs(context).edit().putBoolean(PREF_AUTO_ACTIVE, active).apply()
    }
}
