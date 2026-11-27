/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.thermal

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import androidx.preference.ListPreference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import com.xiaomi.settings.R

class ThermalProfileAppSelectFragment : PreferenceFragmentCompat() {

    private var searchBar: EditText? = null
    private var category: PreferenceCategory? = null
    private var allApps: List<ApplicationInfo> = emptyList()
    private var pm: PackageManager? = null

    private val profiles = linkedMapOf(
        ThermalProfileFragment.THERMAL_PROFILE_DEFAULT to R.string.thermalprofile_default,
        ThermalProfileFragment.THERMAL_PROFILE_MPERFORMANCE to R.string.thermalprofile_performance,
        ThermalProfileFragment.THERMAL_PROFILE_MBATTERY to R.string.thermalprofile_battery,
        ThermalProfileFragment.THERMAL_PROFILE_MGAME to R.string.thermalprofile_game
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val root = super.onCreateView(inflater, container, savedInstanceState)
        val context = requireContext()

        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        searchBar = EditText(context).apply {
            id = View.generateViewId()
            hint = context.getString(R.string.bypass_app_search_hint)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            setBackgroundResource(R.drawable.bg_card_single)
            setPadding(24, 24, 24, 24)
        }

        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        val margin = (context.resources.displayMetrics.density * 16).toInt()
        params.setMargins(margin, margin, margin, (margin / 2))
        layout.addView(searchBar, params)

        val listParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        )
        root?.let { layout.addView(it, listParams) }

        searchBar?.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                populateAppList(s?.toString()?.trim()?.lowercase().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        return layout
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val context = requireContext()
        preferenceScreen = preferenceManager.createPreferenceScreen(context)

        category = PreferenceCategory(context).apply {
            title = context.getString(R.string.thermalprofile_per_app_apps_title)
        }
        preferenceScreen.addPreference(category!!)

        pm = context.packageManager
        val packageManager = pm ?: return
        val installed = packageManager.getInstalledApplications(PackageManager.GET_META_DATA)

        allApps = installed.filter { app ->
            if (app.packageName == context.packageName) return@filter false
            val isSystemApp = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val hasLauncher = packageManager.getLaunchIntentForPackage(app.packageName) != null
            !isSystemApp || hasLauncher
        }.sortedBy { it.loadLabel(packageManager).toString().lowercase() }

        populateAppList("")
    }

    private fun populateAppList(filter: String) {
        val cat = category ?: return
        val context = context ?: return
        val packageManager = pm ?: return

        cat.removeAll()

        for (app in allApps) {
            val label = app.loadLabel(packageManager).toString()
            val pkg = app.packageName

            if (filter.isNotEmpty() &&
                !label.lowercase().contains(filter) &&
                !pkg.lowercase().contains(filter)
            ) {
                continue
            }

            val pref = ListPreference(context).apply {
                title = label
                dialogTitle = label
                key = "thermal_app_$pkg"
                isPersistent = false
                entries = (listOf(context.getString(R.string.thermalprofile_per_app_global)) +
                    profiles.values.map { context.getString(it) }).toTypedArray()
                entryValues = (listOf("") + profiles.keys.map { it.toString() }).toTypedArray()
                value = PerAppThermalStore.getAppProfile(context, pkg)?.toString().orEmpty()
                summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
                try {
                    icon = app.loadIcon(packageManager)
                } catch (_: Exception) {}

                setOnPreferenceChangeListener { _, newValue ->
                    PerAppThermalStore.setAppProfile(context, pkg, (newValue as String).toIntOrNull())
                    true
                }
            }
            cat.addPreference(pref)
        }
    }
}
