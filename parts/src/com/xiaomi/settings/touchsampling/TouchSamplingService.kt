/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.touchsampling

import android.app.KeyguardManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.FileObserver
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.preference.PreferenceManager
import com.xiaomi.settings.R
import com.xiaomi.settings.thermal.ThermalProfileFragment
import com.xiaomi.settings.utils.ForegroundAppDetector
import com.xiaomi.settings.utils.PerAppToastQueue

/** Owns the touch sampling node; all evaluations are serialized on the main looper. */
class TouchSamplingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val tick = Runnable { refresh() }
    private var activeApp: String? = null
    private var activeState: Boolean? = null
    private var screenOff = false
    private var destroyed = false
    private var thermalObserver: FileObserver? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenOff = intent.action == Intent.ACTION_SCREEN_OFF
            refresh()
        }
    }

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == PerAppTouchSamplingStore.PREF_GLOBAL ||
            key == PerAppTouchSamplingStore.PREF_ENABLED || key == PerAppTouchSamplingStore.PREF_APPS ||
            key == ThermalProfileFragment.PREF_THERMAL_PROFILE) {
            handler.post { refresh() }
        }
    }

    override fun onCreate() {
        super.onCreate()
        screenOff = getSystemService(PowerManager::class.java)?.isInteractive == false
        registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }, Context.RECEIVER_NOT_EXPORTED)
        PreferenceManager.getDefaultSharedPreferences(this)
            .registerOnSharedPreferenceChangeListener(prefListener)
        // Sysfs notifications are best-effort. The periodic check also catches resets.
        @Suppress("DEPRECATION")
        thermalObserver = object : FileObserver(ThermalProfileFragment.THERMAL_PROFILE_PATH, FileObserver.MODIFY) {
            override fun onEvent(event: Int, path: String?) {
                handler.post { refresh() }
            }
        }.also { it.startWatching() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (PerAppTouchSamplingStore.isEnabled(this)) {
            ForegroundAppDetector.ensureUsageStatsAccess(this)
        }
        refresh()
        return START_STICKY
    }

    private fun refresh() {
        if (destroyed) return
        handler.removeCallbacks(tick)
        val armed = PerAppTouchSamplingStore.isArmed(this)
        val interactive = !screenOff &&
            getSystemService(PowerManager::class.java)?.isInteractive != false
        val global = armed && interactive && PerAppTouchSamplingStore.isGlobalEnabled(this)
        val unlocked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != true
        val target = if (armed && interactive && unlocked && PerAppTouchSamplingStore.isEnabled(this)) {
            val foreground = ForegroundAppDetector.getForegroundPackageName(this)
            val pkg = if (foreground == "com.android.systemui") activeApp else foreground
            pkg?.takeIf { it in PerAppTouchSamplingStore.getApps(this) }
        } else null
        val desired = global || target != null
        val previousApp = activeApp
        if (TouchSamplingController.apply(desired)) {
            val changed = activeState != desired || previousApp != target
            activeState = desired
            activeApp = target
            if (changed) TouchSamplingTileService.refresh(this)
            if (target != null && target != previousApp) {
                val label = try {
                    packageManager.getApplicationLabel(packageManager.getApplicationInfo(target, 0)).toString()
                } catch (_: Exception) { target }
                PerAppToastQueue.show(this, getString(R.string.htsr_per_app_engaged_toast, label))
            } else if (previousApp != null && target == null && interactive && unlocked && !global) {
                PerAppToastQueue.show(this, getString(R.string.htsr_per_app_released_toast))
            }
        } else if (activeState != null) {
            activeState = null
            TouchSamplingTileService.refresh(this)
        }
        if (!armed && activeState == false) {
            stopSelf()
        } else if (!armed && !TouchSamplingController.isSupported()) {
            stopSelf()
        } else {
            // Match the existing thermal/bypass foreground cadence; no fast polling asleep.
            handler.postDelayed(tick, if (interactive) 1500L else 15000L)
        }
    }

    override fun onDestroy() {
        destroyed = true
        thermalObserver?.stopWatching()
        handler.removeCallbacksAndMessages(null)
        unregisterReceiver(receiver)
        PreferenceManager.getDefaultSharedPreferences(this)
            .unregisterOnSharedPreferenceChangeListener(prefListener)
        TouchSamplingController.apply(false)
        TouchSamplingTileService.refresh(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun updateService(context: Context) {
            // Start even when disarmed so an existing stale hardware state is cleared.
            context.startService(Intent(context, TouchSamplingService::class.java))
        }
    }
}
