/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.touchsampling

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import androidx.preference.Preference
import androidx.preference.PreferenceFragment
import androidx.preference.PreferenceManager
import androidx.preference.TwoStatePreference
import com.xiaomi.settings.R

class TouchSamplingFragment : PreferenceFragment(),
    SharedPreferences.OnSharedPreferenceChangeListener {
    private lateinit var prefs: SharedPreferences
    private lateinit var master: TwoStatePreference
    private lateinit var auto: TwoStatePreference
    private lateinit var apps: Preference

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.touch_sampling_settings, rootKey)
        prefs = PreferenceManager.getDefaultSharedPreferences(activity)
        master = findPreference(PerAppTouchSamplingStore.PREF_GLOBAL)!!
        auto = findPreference(PerAppTouchSamplingStore.PREF_ENABLED)!!
        apps = findPreference("htsr_per_app_select")!!
        master.onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, value ->
            PerAppTouchSamplingStore.setGlobalEnabled(activity, value as Boolean)
            TouchSamplingService.updateService(activity)
            true
        }
        auto.onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, value ->
            PerAppTouchSamplingStore.setEnabled(activity, value as Boolean)
            TouchSamplingService.updateService(activity)
            true
        }
        apps.setOnPreferenceClickListener {
            startActivity(Intent(activity, TouchSamplingAppSelectActivity::class.java))
            true
        }
        updateUi()
    }

    override fun onResume() {
        super.onResume()
        prefs.registerOnSharedPreferenceChangeListener(this)
        updateUi()
    }

    override fun onPause() {
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        super.onPause()
    }

    override fun onSharedPreferenceChanged(shared: SharedPreferences, key: String?) {
        if (key == PerAppTouchSamplingStore.PREF_GLOBAL || key == PerAppTouchSamplingStore.PREF_ENABLED ||
            key == PerAppTouchSamplingStore.PREF_APPS || key == null) updateUi()
    }

    private fun updateUi() {
        val supported = TouchSamplingController.isSupported()
        master.isChecked = PerAppTouchSamplingStore.isGlobalEnabled(activity)
        auto.isChecked = PerAppTouchSamplingStore.isEnabled(activity)
        master.isEnabled = supported
        auto.isEnabled = supported
        apps.isEnabled = supported && auto.isChecked
        val count = PerAppTouchSamplingStore.count(activity)
        apps.summary = if (count == 0) getString(R.string.htsr_per_app_summary_none)
            else getString(R.string.htsr_per_app_summary_count, count)
        master.summary = if (supported) getString(R.string.htsr_global_summary)
            else getString(R.string.htsr_unavailable)
    }
}
