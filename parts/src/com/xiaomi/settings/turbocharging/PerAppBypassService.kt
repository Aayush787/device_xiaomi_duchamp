/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.turbocharging

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.UserHandle
import android.util.Log

import androidx.preference.PreferenceManager

import com.xiaomi.settings.R
import com.xiaomi.settings.bypasscharging.BypassChargingActivity
import com.xiaomi.settings.bypasscharging.BypassChargingService
import com.xiaomi.settings.bypasscharging.BypassChargingTileService
import com.xiaomi.settings.utils.ForegroundAppDetector
import com.xiaomi.settings.utils.PerAppToastQueue

/**
 * Foreground watcher for per-app bypass charging. Turns bypass charging on while
 * a target app is in the foreground and a charger is connected, and back off when the app
 * leaves or the charger is removed. Target apps are the explicit per-app set.
 *
 * Only bypass that this service enabled is ever disabled by it: if the user turned bypass
 * on themselves it is left alone, and if they turn it off while a target app is open, it
 * stays off for that app until the charger is disconnected.
 */
class PerAppBypassService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var screenOn = true
    private var pluggedIn = false
    private var monitoring = false
    /** Target apps the user turned bypass off for during the current charging session. */
    private val suppressedPackages = mutableSetOf<String>()
    /** The target app bypass was last turned on for. */
    private var activatedFor: String? = null
    /** The app whose per-app notification is currently posted. */
    private var notifiedApp: String? = null

    private val tick = object : Runnable {
        override fun run() {
            if (screenOn && pluggedIn) evaluate()
            if (monitoring) handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    pluggedIn = true
                    handler.postDelayed({ evaluate() }, SETTLE_DELAY_MS)
                    startMonitor()
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    pluggedIn = false
                    suppressedPackages.clear()
                    activatedFor = null
                    releaseBypass()
                    refreshSessionPublishers()
                    stopMonitor()
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    handler.postDelayed({ evaluate() }, SETTLE_DELAY_MS)
                    startMonitor()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    stopMonitor()
                    // Nothing is in the foreground while the screen is off, so the
                    // auto-intent must not outlive it. A selected app re-engages
                    // on the next poll after ACTION_SCREEN_ON.
                    releaseBypass()
                    refreshSessionPublishers()
                }
            }
        }
    }

    private val prefListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                PerAppBypassStore.PREF_ENABLED,
                PerAppBypassStore.PREF_APPS -> handler.post { evaluate() }
            }
        }

    override fun onCreate() {
        super.onCreate()
        ForegroundAppDetector.ensureUsageStatsAccess(this)
        createNotificationChannel()
        screenOn = try {
            (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive ?: true
        } catch (_: Exception) {
            true
        }
        pluggedIn = isPluggedIn()

        registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }, Context.RECEIVER_NOT_EXPORTED)
        PreferenceManager.getDefaultSharedPreferences(this)
            .registerOnSharedPreferenceChangeListener(prefListener)

        if (pluggedIn) {
            if (screenOn) startMonitor()
            handler.postDelayed({ evaluate() }, SETTLE_DELAY_MS)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handler.post { evaluate() }
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        unregisterReceiver(receiver)
        PreferenceManager.getDefaultSharedPreferences(this)
            .unregisterOnSharedPreferenceChangeListener(prefListener)
        releaseBypass()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun evaluate() {
        if (!ChargeController.isBypassSupported()) return

        if (!PerAppBypassStore.isEnabled(this)) {
            releaseBypass()
            stopSelf()
            return
        }

        if (!pluggedIn) {
            releaseBypass()
            suppressedPackages.clear()
            activatedFor = null
            return
        }

        val foreground = ForegroundAppDetector.getForegroundPackageName(this)
        if (foreground.isEmpty() || foreground == "com.xiaomi.settings" ||
            foreground == "com.android.systemui" || foreground == "android"
        ) {
            return
        }
        val apps = PerAppBypassStore.getApps(this)
        val selected = foreground in apps

        val autoActive = PerAppBypassStore.isAutoActive(this)
        // The MTK current_cmd read-back lags the hardware write by seconds, so
        // the effective on-state must also cover the intent that was just
        // applied; judging by the node alone false-suppressed freshly engaged
        // apps and re-fired the engage toast on every poll.
        val bypassOn = ChargeController.isBypassWanted(this)
                || ChargeController.isNodeBypassEnabled()
        if (autoActive && !bypassOn && !ChargeController.isSafetyGated(this)) {
            // Turned off from the page, tile or notification: keep it off for this app
            // until the charger is disconnected. Safety gates retry on their own.
            PerAppBypassStore.setAutoActive(this, false)
            activatedFor?.let { suppressedPackages.add(it) }
            if (selected) suppressedPackages.add(foreground)
            activatedFor = null
            cancelAutoBypassNotification()
            refreshSessionPublishers()
            return
        }

        val wanted = selected && foreground !in suppressedPackages
        if (wanted && !autoActive) {
            Log.i(TAG, "Enabling bypass charging for $foreground")
            ChargeController.setAutoEngaged(this, true)
            PerAppBypassStore.setAutoActive(this, true)
            activatedFor = foreground
            showAutoBypassToast(true, foreground)
            refreshAutoBypassNotification(foreground)
            refreshSessionPublishers()
        } else if (wanted && autoActive) {
            // A different selected app inherits the active auto session. Announce
            // the new app once, like the thermal and touch automation do.
            if (activatedFor != foreground) {
                activatedFor = foreground
                showAutoBypassToast(true, foreground)
            }
            refreshAutoBypassNotification(foreground)
        } else if (!wanted && autoActive) {
            Log.i(TAG, "Disabling bypass charging, $foreground is not a target")
            ChargeController.setAutoEngaged(this, false)
            PerAppBypassStore.setAutoActive(this, false)
            activatedFor = null
            showAutoBypassToast(false, foreground)
            cancelAutoBypassNotification()
            refreshSessionPublishers()
        }
    }

    /** Drops only the auto-intent; a manual bypass session is left untouched. */
    private fun releaseBypass() {
        val wasActive = PerAppBypassStore.isAutoActive(this)
        if (wasActive) {
            ChargeController.setAutoEngaged(this, false)
            PerAppBypassStore.setAutoActive(this, false)
        }
        cancelAutoBypassNotification()
    }

    /**
     * Makes the QS tile and the bypass status publisher follow the auto session
     * immediately instead of waiting for the next idle tick.
     */
    private fun refreshSessionPublishers() {
        try {
            startService(Intent(this, BypassChargingService::class.java)
                    .setAction(BypassChargingService.ACTION_REFRESH))
        } catch (_: Exception) {}
        BypassChargingTileService.refresh(this)
    }

    private fun startMonitor() {
        if (monitoring) return
        monitoring = true
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    private fun stopMonitor() {
        monitoring = false
        handler.removeCallbacks(tick)
    }

    private fun createNotificationChannel() {
        try {
            val channel = NotificationChannel(
                    PER_APP_NOTIFICATION_CHANNEL,
                    getString(R.string.bypass_notification_channel_per_app),
                    NotificationManager.IMPORTANCE_LOW)
            channel.description =
                    getString(R.string.bypass_notification_channel_per_app_summary)
            channel.setShowBadge(false)
            getSystemService(NotificationManager::class.java)
                    .createNotificationChannel(channel)
        } catch (_: Exception) {}
    }

    /**
     * Posts the ongoing per-app notification while a selected app keeps the
     * auto-intent engaged, and cancels it otherwise. A manual bypass session
     * already publishes its own notification, so nothing is duplicated.
     */
    private fun refreshAutoBypassNotification(packageName: String?) {
        val manualOn = PreferenceManager.getDefaultSharedPreferences(this)
                .getBoolean(ChargingUtils.PREF_BYPASS_ENABLED, false)
        val active = packageName != null && PerAppBypassStore.isAutoActive(this)
        if (!active || manualOn) {
            if (notifiedApp != null) cancelAutoBypassNotification()
            return
        }
        if (packageName == notifiedApp) return
        try {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(
                        android.Manifest.permission.POST_NOTIFICATIONS
                ) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                return
            }
            val openSettings = Intent(this, BypassChargingActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val contentIntent = PendingIntent.getActivity(this, 1, openSettings,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val notification = Notification.Builder(this, PER_APP_NOTIFICATION_CHANNEL)
                    .setSmallIcon(R.drawable.ic_bypass_charging)
                    .setContentTitle(getString(R.string.bypass_notification_per_app_title))
                    .setContentText(getString(
                            R.string.bypass_notification_per_app_text,
                            appLabel(packageName!!)))
                    .setContentIntent(contentIntent)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setShowWhen(false)
                    .build()
            getSystemService(NotificationManager::class.java)
                    .notify(PER_APP_NOTIFICATION_ID, notification)
            notifiedApp = packageName
        } catch (_: Exception) {}
    }

    private fun cancelAutoBypassNotification() {
        if (notifiedApp == null) return
        notifiedApp = null
        try {
            getSystemService(NotificationManager::class.java)
                    .cancel(PER_APP_NOTIFICATION_ID)
        } catch (_: Exception) {}
    }

    private fun appLabel(packageName: String): String = try {
        packageManager.getApplicationLabel(
                packageManager.getApplicationInfo(packageName, 0)).toString()
    } catch (_: Exception) {
        packageName
    }

    private fun showAutoBypassToast(engaged: Boolean, packageName: String) {
        try {
            val label = appLabel(packageName)
            val message = if (engaged) {
                getString(R.string.bypass_auto_engaged_toast, label)
            } else {
                getString(R.string.bypass_auto_released_toast, label)
            }
            PerAppToastQueue.show(this, message)
        } catch (_: Exception) {}
    }

    private fun isPluggedIn(): Boolean {
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return battery != null && battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
    }

    companion object {
        private const val TAG = "PerAppBypassService"
        private const val POLL_INTERVAL_MS = 1500L
        private const val SETTLE_DELAY_MS = 600L
        private const val PER_APP_NOTIFICATION_ID = 8174
        private const val PER_APP_NOTIFICATION_CHANNEL = "per_app_bypass_charging"

        @JvmStatic
        fun start(context: Context) {
            try {
                context.startServiceAsUser(
                    Intent(context, PerAppBypassService::class.java), UserHandle.CURRENT)
            } catch (e: Exception) {
                Log.w(TAG, "start failed", e)
            }
        }

        @JvmStatic
        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, PerAppBypassService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "stop failed", e)
            }
        }
    }
}
