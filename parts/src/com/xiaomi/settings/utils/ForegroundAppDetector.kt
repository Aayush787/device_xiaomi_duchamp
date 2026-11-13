/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.utils

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.WindowConfiguration
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import android.util.Log
import android.view.Display

object ForegroundAppDetector {

    private const val TAG = "ForegroundAppDetector"
    private const val EVENT_WINDOW_MS = 15_000L
    private const val MAX_TASKS = 10

    private var appOpsGranted = false

    @JvmStatic
    fun ensureUsageStatsAccess(context: Context) {
        if (appOpsGranted) return
        try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
                ?: return
            appOps.setMode(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
                AppOpsManager.MODE_ALLOWED
            )
            appOpsGranted = true
            Log.i(TAG, "PACKAGE_USAGE_STATS app-op granted (uid=${Process.myUid()})")
        } catch (e: Exception) {
            Log.w(TAG, "Could not self-grant usage-stats app-op: ${e.message}")
        }
    }

    @JvmStatic
    fun getForegroundPackageName(context: Context): String {
        return fromTasks(context) ?: fromUsageEvents(context) ?: ""
    }

    private fun fromTasks(context: Context): String? = try {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val visible = am?.getRunningTasks(MAX_TASKS).orEmpty()
            .filter {
                it.displayId == Display.DEFAULT_DISPLAY && it.isVisible && it.topActivity != null
            }
        val task = visible.firstOrNull {
            it.configuration.windowConfiguration.windowingMode ==
                WindowConfiguration.WINDOWING_MODE_FULLSCREEN
        } ?: visible.firstOrNull {
            val mode = it.configuration.windowConfiguration.windowingMode
            it.isFocused && mode != WindowConfiguration.WINDOWING_MODE_FREEFORM &&
                mode != WindowConfiguration.WINDOWING_MODE_PINNED
        }
        (task?.baseActivity ?: task?.topActivity)?.packageName
    } catch (e: Exception) {
        null
    }

    private fun fromUsageEvents(context: Context): String? = try {
        ensureUsageStatsAccess(context)
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
        var candidate: String? = null
        if (usm != null) {
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(now - EVENT_WINDOW_MS, now)
            val event = UsageEvents.Event()
            var latest = 0L
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED &&
                    event.timeStamp > latest) {
                    latest = event.timeStamp
                    candidate = event.packageName
                }
            }
        }
        candidate
    } catch (e: Exception) {
        null
    }
}
