/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.turbocharging

import android.content.Context
import android.util.Log
import androidx.preference.PreferenceManager
import java.util.concurrent.Executors

/**
 * Single owner of the bypass intent. Every write to current_cmd and
 * constant_charge_current is folded into apply(), which recomputes the desired
 * state from prefs on every call, so no snapshot can go stale. Readers use
 * isNodeBypassEnabled(), which reads the node itself.
 */
object ChargeController {
    private const val TAG = "ChargeController"

    /** Serializes hardware applies so node writes never block the UI thread. */
    private val applyExecutor = Executors.newSingleThreadExecutor()

    /** Auto-intent from automation; merged with the manual pref, never persisted. */
    @Volatile
    var sAutoEngaged = false
        private set

    /** Bypass auto-disables below this capacity and resumes at RESUME_CAPACITY_PCT. */
    const val MIN_BYPASS_CAPACITY_PCT = 15
    const val RESUME_CAPACITY_PCT = 18

    /** Bypass auto-disables above this temperature and resumes at RESUME_TEMP_C. */
    const val MAX_BYPASS_TEMP_C = 46
    const val RESUME_TEMP_C = 43

    @Volatile
    private var sLowBatteryLockout = false

    @Volatile
    private var sHighTempLockout = false

    @JvmStatic
    fun isBypassSupported(): Boolean = ChargingUtils.isBypassChargingSupported()

    /** Reads the bypass node, which is the source of truth for bypass state. */
    @JvmStatic
    fun isNodeBypassEnabled(): Boolean = ChargingUtils.isNodeBypassEnabled()

    /** True when the manual pref or the auto-intent wants bypass. */
    @JvmStatic
    fun isBypassWanted(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context)
            .getBoolean(ChargingUtils.PREF_BYPASS_ENABLED, false) || sAutoEngaged

    /** True while a safety gate currently blocks a bypass session. */
    @JvmStatic
    fun isSafetyGated(context: Context): Boolean =
        ChargingUtils.getBatteryLevel(context) < MIN_BYPASS_CAPACITY_PCT ||
            ChargingUtils.getBatteryTemperature(context) > MAX_BYPASS_TEMP_C

    @JvmStatic
    fun isLowBatteryGated(): Boolean = sLowBatteryLockout

    @JvmStatic
    fun isHighTempGated(): Boolean = sHighTempLockout

    /** Manual toggle from the page, tile or notification. Disabling also drops the auto-intent. */
    @Synchronized
    @JvmStatic
    fun setBypass(context: Context, enable: Boolean): Boolean {
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit().putBoolean(ChargingUtils.PREF_BYPASS_ENABLED, enable).apply()
        if (!enable) sAutoEngaged = false
        return apply(context)
    }

    /**
     * UI-entry toggle: persists the intent synchronously so the switch, tile and
     * notification reflect it immediately, then applies the hardware state off
     * the UI thread (proc-node writes can stall for seconds on MTK).
     */
    @JvmStatic
    fun setBypassAsync(context: Context, enable: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit().putBoolean(ChargingUtils.PREF_BYPASS_ENABLED, enable).apply()
        if (!enable) sAutoEngaged = false
        applyExecutor.execute { apply(context) }
    }

    /** Auto-intent from automation; never touches the manual pref. */
    @Synchronized
    @JvmStatic
    fun setAutoEngaged(context: Context, enable: Boolean): Boolean {
        sAutoEngaged = enable
        return apply(context)
    }

    /** Re-applies the desired state after boot, plug events or pref changes. */
    @Synchronized
    @JvmStatic
    fun reapply(context: Context): Boolean = apply(context)

    /** Writes only when the node disagrees with the recomputed desired state. */
    @Synchronized
    @JvmStatic
    fun reconcile(context: Context) {
        if (isNodeBypassEnabled() != desiredEnable(context)) {
            apply(context)
        }
    }

    @JvmStatic
    fun onBoot(context: Context) {
        sAutoEngaged = false
        sLowBatteryLockout = false
        sHighTempLockout = false
        ChargingUtils.ensureInputNotSuspended()
        apply(context)
    }

    @JvmStatic
    fun onPowerConnected(context: Context) {
        ChargingUtils.ensureInputNotSuspended()
        apply(context)
    }

    @JvmStatic
    fun onPowerDisconnected(context: Context) {
        sAutoEngaged = false
        ChargingUtils.applyBypassHardware(context, false)
        ChargingUtils.ensureInputNotSuspended()
        ChargingUtils.notifyStateChanged(context)
    }

    @Synchronized
    private fun apply(context: Context): Boolean {
        val plugged = ChargingUtils.isUsbOnline(context)
        val enable = isBypassWanted(context) && plugged && safetyAllows(context)
        ChargingUtils.applyBypassHardware(context, enable)
        val verified = !plugged || isNodeBypassEnabled() == enable
        if (!verified) Log.e(TAG, "Bypass node desync: wanted=$enable")
        ChargingUtils.notifyStateChanged(context)
        return verified
    }

    private fun desiredEnable(context: Context): Boolean =
        isBypassWanted(context) && ChargingUtils.isUsbOnline(context) && safetyAllows(context)

    /** Hysteresis on both gates so a boundary value cannot flap the session. */
    private fun safetyAllows(context: Context): Boolean {
        val level = ChargingUtils.getBatteryLevel(context)
        if (level < MIN_BYPASS_CAPACITY_PCT) sLowBatteryLockout = true
        else if (level >= RESUME_CAPACITY_PCT) sLowBatteryLockout = false
        val temp = ChargingUtils.getBatteryTemperature(context)
        if (temp > MAX_BYPASS_TEMP_C) sHighTempLockout = true
        else if (temp <= RESUME_TEMP_C) sHighTempLockout = false
        return !sLowBatteryLockout && !sHighTempLockout
    }
}
