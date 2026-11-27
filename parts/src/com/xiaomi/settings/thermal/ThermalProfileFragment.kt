/*
 * Copyright (C) 2024 Paranoid Android
 * Copyright (C) 2026 Luxured
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.thermal

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import androidx.preference.Preference
import androidx.preference.PreferenceFragment
import androidx.preference.PreferenceManager
import androidx.preference.SwitchPreferenceCompat
import com.android.settingslib.widget.SelectorWithWidgetPreference
import com.xiaomi.settings.R

class ThermalProfileFragment : PreferenceFragment(),
    SelectorWithWidgetPreference.OnClickListener,
    Preference.OnPreferenceChangeListener,
    SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var mSharedPrefs: SharedPreferences
    private lateinit var mSwitchAutoMode: SwitchPreferenceCompat
    private lateinit var mSwitchPerApp: SwitchPreferenceCompat
    private lateinit var mPerAppApps: Preference
    private val mProfilePrefs = mutableMapOf<Int, SelectorWithWidgetPreference>()

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.thermal_profile_settings, rootKey)

        mSharedPrefs = PreferenceManager.getDefaultSharedPreferences(activity)

        val profileKeys = mapOf(
            THERMAL_PROFILE_DEFAULT      to KEY_PROFILE_DEFAULT,
            THERMAL_PROFILE_MPERFORMANCE to KEY_PROFILE_PERFORMANCE,
            THERMAL_PROFILE_MBATTERY     to KEY_PROFILE_BATTERY,
            THERMAL_PROFILE_MGAME        to KEY_PROFILE_GAME
        )

        profileKeys.forEach { (profile, key) ->
            findPreference<SelectorWithWidgetPreference>(key)?.let { pref ->
                pref.setOnClickListener(this)
                mProfilePrefs[profile] = pref
            }
        }

        mSwitchAutoMode = findPreference(PREF_AUTO_MODE)!!
        mSwitchAutoMode.isChecked = mSharedPrefs.getBoolean(PREF_AUTO_MODE, false)
        mSwitchAutoMode.onPreferenceChangeListener = this

        mSwitchPerApp = findPreference(PerAppThermalStore.PREF_ENABLED)!!
        mSwitchPerApp.isChecked = PerAppThermalStore.isEnabled(activity)
        mSwitchPerApp.onPreferenceChangeListener = this
        mPerAppApps = findPreference("thermal_per_app_apps")!!
        mPerAppApps.setOnPreferenceClickListener {
            startActivity(Intent(activity, ThermalProfileAppSelectActivity::class.java))
            true
        }

        updateUi(PerAppThermalStore.getGlobalProfile(activity))
        updatePerAppSummary()
    }

    override fun onResume() {
        super.onResume()
        updateUi(PerAppThermalStore.getGlobalProfile(activity))
        updatePerAppSummary()
        mSharedPrefs.registerOnSharedPreferenceChangeListener(this)
    }

    override fun onPause() {
        super.onPause()
        mSharedPrefs.unregisterOnSharedPreferenceChangeListener(this)
    }

    override fun onRadioButtonClicked(emiter: SelectorWithWidgetPreference) {
        val selectedProfile = mProfilePrefs.entries.find { it.value == emiter }?.key
            ?: THERMAL_PROFILE_DEFAULT
        selectProfile(selectedProfile)
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean {
        if (preference == mSwitchAutoMode || preference == mSwitchPerApp) {
            mSharedPrefs.edit().putBoolean(preference.key, newValue as Boolean).apply()
            ThermalAutoModeService.updateService(activity)
            return true
        }
        return false
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) {
        if (key == PREF_THERMAL_PROFILE) {
            updateUi(PerAppThermalStore.getGlobalProfile(activity))
        }
    }

    private fun selectProfile(profile: Int) {
        PerAppThermalStore.setGlobalProfile(activity, profile)
        updateUi(profile)
    }

    private fun updatePerAppSummary() {
        val count = PerAppThermalStore.count(activity)
        mPerAppApps.summary = if (count == 0) {
            getString(R.string.thermalprofile_per_app_summary_none)
        } else {
            getString(R.string.thermalprofile_per_app_summary_count, count)
        }
    }

    private fun updateUi(activeProfile: Int) {
        mProfilePrefs.forEach { (profile, pref) ->
            pref.isChecked = (profile == activeProfile)
        }
    }

    companion object {
        const val THERMAL_PROFILE_PATH         = "/sys/class/thermal/thermal_message/sconfig"
        const val PREF_THERMAL_PROFILE         = "thermal_profile"
        const val PREF_AUTO_MODE               = "thermal_auto_mode"
        const val THERMAL_PROFILE_DEFAULT      = 50
        const val THERMAL_PROFILE_MPERFORMANCE = 6
        const val THERMAL_PROFILE_MBATTERY     = 1
        const val THERMAL_PROFILE_MGAME        = 19

        private const val KEY_PROFILE_DEFAULT     = "thermal_profile_default"
        private const val KEY_PROFILE_PERFORMANCE = "thermal_profile_performance"
        private const val KEY_PROFILE_BATTERY     = "thermal_profile_battery"
        private const val KEY_PROFILE_GAME        = "thermal_profile_game"
    }
}
