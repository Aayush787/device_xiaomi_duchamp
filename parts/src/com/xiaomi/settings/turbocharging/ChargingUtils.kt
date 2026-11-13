/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.turbocharging

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.util.Log
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileReader
import java.io.FileWriter

/**
 * Low-level multi-node writer and reader for the MediaTek charging hardware.
 * All intent/state decisions live in ChargeController; nothing else may write
 * to the bypass or charge-current nodes.
 */
object ChargingUtils {
    private const val TAG = "ChargingUtils"

    // Sysfs and Proc Node Definitions for Xiaomi / MediaTek (duchamp)
    const val PROC_CURRENT_CMD = "/proc/mtk_battery_cmd/current_cmd"
    const val PROC_EN_POWER_PATH = "/proc/mtk_battery_cmd/en_power_path"
    const val NODE_INPUT_SUSPEND = "/sys/class/power_supply/battery/input_suspend"
    const val NODE_INPUT_SUSPEND_FALLBACK = "/sys/class/power_supply/battery/charging_enabled"
    const val NODE_CHARGE_CURRENT = "/sys/class/power_supply/battery/constant_charge_current"
    const val NODE_USB_ONLINE = "/sys/class/power_supply/usb/online"
    const val NODE_BATTERY_TEMP = "/sys/class/power_supply/battery/temp"
    const val NODE_BATTERY_CAPACITY = "/sys/class/power_supply/battery/capacity"
    const val NODE_BATTERY_STATUS = "/sys/class/power_supply/battery/status"
    const val NODE_BATTERY_CURRENT = "/sys/class/power_supply/battery/current_now"
    const val NODE_BATTERY_VOLTAGE = "/sys/class/power_supply/battery/voltage_now"

    // Candidate current_cmd nodes for MediaTek charger framework
    private val CANDIDATE_CURRENT_CMD_NODES = listOf(
        PROC_CURRENT_CMD
    )

    // Candidate power path sysfs/proc nodes
    private val CANDIDATE_POWER_PATH_NODES = listOf(
        PROC_EN_POWER_PATH,
        "/sys/devices/platform/charger/en_power_path",
        "/sys/class/power_supply/mtk-master-charger/enable_power_path"
    )

    // Candidate suspend sysfs nodes
    private val CANDIDATE_SUSPEND_NODES = listOf(
        NODE_INPUT_SUSPEND,
        "/sys/devices/platform/11f01000.i2c/i2c-5/5-0034/11f01000.i2c:mt6375@34:mtk-gauge/power_supply/battery/input_suspend",
        "/sys/devices/platform/11f01000.i2c/i2c-5/5-0034/11f01000.i2c:mt6375@34:chg/power_supply/battery/input_suspend",
        "/sys/devices/platform/11b72000.i2c/i2c-10/10-0055/power_supply/battery/input_suspend",
        "/sys/devices/platform/11b72000.i2c/i2c-10/10-006f/power_supply/battery/input_suspend"
    )

    private val CANDIDATE_CHARGING_ENABLED_NODES = listOf(
        NODE_INPUT_SUSPEND_FALLBACK,
        "/sys/class/power_supply/battery/battery_charging_enabled",
        "/sys/devices/platform/11f01000.i2c/i2c-5/5-0034/11f01000.i2c:mt6375@34:mtk-gauge/power_supply/battery/charging_enabled",
        "/sys/devices/platform/11f01000.i2c/i2c-5/5-0034/11f01000.i2c:mt6375@34:chg/power_supply/battery/charging_enabled"
    )

    private val CANDIDATE_CURRENT_NODES = listOf(
        NODE_CHARGE_CURRENT,
        "/sys/devices/platform/11f01000.i2c/i2c-5/5-0034/11f01000.i2c:mt6375@34:mtk-gauge/power_supply/battery/constant_charge_current",
        "/sys/devices/platform/11f01000.i2c/i2c-5/5-0034/11f01000.i2c:mt6375@34:chg/power_supply/battery/constant_charge_current"
    )

    private val CANDIDATE_USB_ONLINE_NODES = listOf(
        NODE_USB_ONLINE,
        "/sys/devices/platform/charger/power_supply/usb/online",
        "/sys/class/power_supply/charger/online",
        "/sys/class/power_supply/primary_chg/online"
    )

    // Preference Keys
    // Uses the panel's key so the UI switch, QS tile and engine share one switch.
    const val PREF_BYPASS_ENABLED = "bypass_enable"
    const val PREF_TURBO_ENABLED = "turbo_enable"
    const val PREF_TURBO_CURRENT = "turbo_current"

    // Action broadcast for real-time UI & Tile synchronization
    const val ACTION_CHARGING_STATE_CHANGED =
        "com.xiaomi.settings.turbocharging.ACTION_CHARGING_STATE_CHANGED"

    // Default Values
    const val DEFAULT_TURBO_CURRENT = "22000000" // 67W HyperCharge
    const val DEFAULT_NORMAL_CURRENT = "21000000"

    @JvmStatic
    fun getResolvedSuspendNode(): String? {
        return CANDIDATE_SUSPEND_NODES.firstOrNull { File(it).exists() }
    }

    @JvmStatic
    fun getResolvedChargingEnabledNode(): String? {
        return CANDIDATE_CHARGING_ENABLED_NODES.firstOrNull { File(it).exists() }
    }

    @JvmStatic
    fun getResolvedChargeCurrentNode(): String? {
        return CANDIDATE_CURRENT_NODES.firstOrNull { File(it).exists() }
    }

    @JvmStatic
    fun isBypassChargingSupported(): Boolean {
        return getResolvedChargeCurrentNode() != null || File(PROC_CURRENT_CMD).exists()
    }

    @JvmStatic
    fun isNodeBypassEnabled(): Boolean {
        val line = readOneLine(PROC_CURRENT_CMD)?.trim() ?: return false
        val parts = line.split(Regex("\\s+"))
        return parts.size > 1 && parts[1] == "1"
    }

    @JvmStatic
    fun ensureInputNotSuspended() {
        for (node in CANDIDATE_SUSPEND_NODES) {
            if (File(node).exists()) {
                writeOneLine(node, "0")
            }
        }
        for (node in CANDIDATE_POWER_PATH_NODES) {
            if (File(node).exists()) {
                writeOneLine(node, "1")
            }
        }
    }

    @Synchronized
    @JvmStatic
    fun applyBypassHardware(context: Context, enable: Boolean): Boolean {
        var success = false

        if (enable) {
            for (node in CANDIDATE_POWER_PATH_NODES) {
                if (File(node).exists()) {
                    writeOneLine(node, "1")
                }
            }

            for (node in CANDIDATE_SUSPEND_NODES) {
                if (File(node).exists()) {
                    writeOneLine(node, "0")
                }
            }

            // Command format: [usb_unlimited] [disable]; duchamp-tested value: "0 1"
            for (node in CANDIDATE_CURRENT_CMD_NODES) {
                if (File(node).exists()) {
                    if (writeOneLine(node, "0 1")) {
                        success = true
                    }
                }
            }

            if (writeChargeCurrent("0")) {
                success = true
            }

            for (node in CANDIDATE_CHARGING_ENABLED_NODES) {
                if (File(node).exists()) {
                    writeOneLine(node, "0")
                }
            }

            Log.i(TAG, "Hardware bypass ACTIVATED: current_cmd='0 1', charge_current=0 (success=$success)")
        } else {
            for (node in CANDIDATE_CURRENT_CMD_NODES) {
                if (File(node).exists()) {
                    if (writeOneLine(node, "0 0")) {
                        success = true
                    }
                }
            }

            for (node in CANDIDATE_POWER_PATH_NODES) {
                if (File(node).exists()) {
                    writeOneLine(node, "1")
                }
            }

            for (node in CANDIDATE_SUSPEND_NODES) {
                if (File(node).exists()) {
                    writeOneLine(node, "0")
                }
            }

            for (node in CANDIDATE_CHARGING_ENABLED_NODES) {
                if (File(node).exists()) {
                    writeOneLine(node, "1")
                }
            }

            val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
            val turboEnabled = prefs.getBoolean(PREF_TURBO_ENABLED, false)
            val targetCurrent = if (turboEnabled) {
                prefs.getString(PREF_TURBO_CURRENT, DEFAULT_TURBO_CURRENT) ?: DEFAULT_TURBO_CURRENT
            } else {
                DEFAULT_NORMAL_CURRENT
            }
            if (writeChargeCurrent(targetCurrent)) {
                success = true
            }

            Log.i(TAG, "Hardware bypass DEACTIVATED: current_cmd='0 0', charge_current=$targetCurrent (success=$success)")
        }

        return success
    }

    @JvmStatic
    fun isUsbOnline(context: Context? = null): Boolean {
        // 1. Android BatteryManager plugged extra (fastest & most authoritative in framework)
        if (context != null) {
            try {
                val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                if (intent != null) {
                    val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                    if (plugged != 0) return true
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
                    if (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL) {
                        return true
                    }
                }
                val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                if (bm?.isCharging == true) {
                    return true
                }
            } catch (_: Exception) {}
        }

        // 2. Physical USB connection check via power_supply/usb/type
        val usbType = readOneLine("/sys/class/power_supply/usb/type")?.trim()
        if (!usbType.isNullOrEmpty() &&
            !usbType.equals("Unknown", ignoreCase = true) &&
            !usbType.equals("None", ignoreCase = true)
        ) {
            return true
        }

        // 3. Candidate USB online nodes
        for (node in CANDIDATE_USB_ONLINE_NODES) {
            val state = readOneLine(node)?.trim()
            if (state == "1") return true
        }

        // 4. Type-C port power role
        val typecRole = readOneLine("/sys/class/typec/port0/power_role")?.trim()
        if (typecRole?.contains("sink", ignoreCase = true) == true) {
            return true
        }

        return false
    }

    @JvmStatic
    fun getBatteryLevel(context: Context): Int {
        if (File(NODE_BATTERY_CAPACITY).exists()) {
            val cap = readOneLine(NODE_BATTERY_CAPACITY)?.trim()?.toIntOrNull()
            if (cap != null && cap in 0..100) return cap
        }
        return try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt() else 0
        } catch (_: Exception) {
            0
        }
    }

    @JvmStatic
    fun getBatteryTemperature(context: Context? = null): Float {
        if (File(NODE_BATTERY_TEMP).exists()) {
            val raw = readOneLine(NODE_BATTERY_TEMP)?.trim()?.toIntOrNull()
            if (raw != null) {
                val temp = when {
                    raw > 10000 -> raw / 1000f
                    raw > 100 -> raw / 10f
                    else -> raw.toFloat()
                }
                if (temp in -30f..110f) return temp
            }
        }
        if (context != null) {
            try {
                val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val temp = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
                if (temp != Int.MIN_VALUE) {
                    return temp / 10f
                }
            } catch (_: Exception) {}
        }
        return 25.0f
    }

    @JvmStatic
    fun writeChargeCurrent(value: String): Boolean {
        var anyWritten = false
        val node = getResolvedChargeCurrentNode()
        if (node != null && writeOneLine(node, value)) {
            anyWritten = true
        }
        for (n in CANDIDATE_CURRENT_NODES) {
            if (n != node && File(n).exists()) {
                if (writeOneLine(n, value)) {
                    anyWritten = true
                }
            }
        }
        return anyWritten
    }

    @JvmStatic
    fun notifyStateChanged(context: Context) {
        try {
            val intent = Intent(ACTION_CHARGING_STATE_CHANGED)
            intent.setPackage(context.packageName)
            context.sendBroadcast(intent)
        } catch (_: Exception) {}
    }

    private fun readOneLine(path: String): String? {
        val file = File(path)
        if (!file.exists() || !file.canRead()) return null
        return try {
            BufferedReader(FileReader(file)).use { it.readLine() }
        } catch (_: Exception) {
            null
        }
    }

    private fun writeOneLine(path: String, value: String): Boolean {
        val file = File(path)
        if (!file.exists()) {
            return false
        }
        return try {
            BufferedWriter(FileWriter(file)).use {
                it.write(value)
                it.newLine()
                it.flush()
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write '$value' to $path: ${e.message}")
            false
        }
    }
}
