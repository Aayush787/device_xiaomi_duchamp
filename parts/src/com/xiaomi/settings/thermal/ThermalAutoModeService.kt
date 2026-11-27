/*
 * Copyright (C) 2026 Luxured
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.thermal

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.preference.PreferenceManager
import com.xiaomi.settings.utils.ForegroundAppDetector

class ThermalAutoModeService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val tick = Runnable { refresh() }
    private val mReceiver = ThermalAutoModeReceiver { refresh() }

    override fun onCreate() {
        super.onCreate()
        registerReceiver(mReceiver, ThermalAutoModeReceiver.buildIntentFilter(),
            Context.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (PerAppThermalStore.isEnabled(this)) {
            ForegroundAppDetector.ensureUsageStatsAccess(this)
        }
        refresh()
        return START_STICKY
    }

    private fun refresh() {
        handler.removeCallbacks(tick)
        PerAppThermalStore.applyCurrentProfile(this)
        if (!isEnabled(this)) {
            stopSelf()
        } else if (PerAppThermalStore.isEnabled(this) && PerAppThermalStore.isScreenOn(this)) {
            handler.postDelayed(tick, POLL_INTERVAL_MS)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        unregisterReceiver(mReceiver)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val POLL_INTERVAL_MS = 1500L

        fun isEnabled(context: Context): Boolean = PerAppThermalStore.isEnabled(context) ||
            PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(ThermalProfileFragment.PREF_AUTO_MODE, false)

        fun updateService(context: Context) {
            val intent = Intent(context, ThermalAutoModeService::class.java)
            if (isEnabled(context)) {
                context.startService(intent)
            } else {
                PerAppThermalStore.applyCurrentProfile(context)
                context.stopService(intent)
            }
        }
    }
}
