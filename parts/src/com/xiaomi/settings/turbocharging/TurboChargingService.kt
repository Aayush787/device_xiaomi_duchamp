/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.turbocharging

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.BatteryManager
import android.os.IBinder
import android.util.Log

import androidx.preference.PreferenceManager

/**
 * Turbo charge-current plumbing: applies the charge-current limit on pref changes and
 * makes sure a bypass session never survives an unplug. Foreground automation lives in
 * PerAppBypassService.
 */
class TurboChargingService : Service() {

    private var preferenceChangeListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED ->
                    ChargeController.onPowerConnected(context)
                Intent.ACTION_POWER_DISCONNECTED ->
                    ChargeController.onPowerDisconnected(context)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()

        registerReceiver(powerReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }, Context.RECEIVER_NOT_EXPORTED)

        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        preferenceChangeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (ChargingUtils.PREF_TURBO_ENABLED == key || ChargingUtils.PREF_TURBO_CURRENT == key) {
                ChargeController.reapply(this)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(preferenceChangeListener)

        if (!isPluggedIn()) {
            Log.i(TAG, "Not plugged in on start, ensuring bypass is off")
        }
        ChargeController.reapply(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        preferenceChangeListener?.let {
            prefs.unregisterOnSharedPreferenceChangeListener(it)
        }
        unregisterReceiver(powerReceiver)
        super.onDestroy()
    }

    private fun isPluggedIn(): Boolean {
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return battery != null && battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
    }

    companion object {
        private const val TAG = "TurboChargingService"
    }
}
