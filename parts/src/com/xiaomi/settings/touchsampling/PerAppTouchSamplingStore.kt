/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.touchsampling

import android.content.Context
import androidx.preference.PreferenceManager

object PerAppTouchSamplingStore {
    const val PREF_GLOBAL = "htsr_enabled"
    const val PREF_ENABLED = "per_app_htsr_enabled"
    const val PREF_APPS = "per_app_htsr_apps"

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    fun isGlobalEnabled(context: Context) = prefs(context).getBoolean(PREF_GLOBAL, false)
    fun isEnabled(context: Context) = prefs(context).getBoolean(PREF_ENABLED, false)
    fun isArmed(context: Context) = isGlobalEnabled(context) || isEnabled(context)

    fun setGlobalEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(PREF_GLOBAL, enabled).apply()
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(PREF_ENABLED, enabled).apply()
    }

    fun getApps(context: Context): Set<String> =
        prefs(context).getStringSet(PREF_APPS, emptySet())?.toSet() ?: emptySet()

    fun setAppEnabled(context: Context, packageName: String, enabled: Boolean) {
        val updated = getApps(context).toMutableSet()
        if (enabled) updated.add(packageName) else updated.remove(packageName)
        prefs(context).edit().putStringSet(PREF_APPS, updated).apply()
    }

    fun count(context: Context) = getApps(context).size
}
