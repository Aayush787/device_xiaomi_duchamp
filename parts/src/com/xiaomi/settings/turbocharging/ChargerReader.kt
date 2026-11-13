/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.turbocharging

import com.xiaomi.settings.R
import com.xiaomi.settings.utils.FileUtils

/** One snapshot of the charger nodes, shared by the status card and the notification. */
data class ChargerStatus(
    val online: Boolean,
    /** The charge pump is carrying the charger input (fast charging). */
    val pumpActive: Boolean,
    val hintRes: Int,
    /** -1 when unknown. */
    val volts: Float,
    /** -1 when unknown. */
    val amps: Float,
    /** Whole degrees from the pump, or <= 0 when unknown. */
    val chipTemp: Int,
) {
    val watts: Float get() = if (volts > 0f && amps >= 0f) volts * amps else -1f
}

object ChargerReader {

    private const val USB = "/sys/class/power_supply/usb"
    private const val CP = "/sys/class/power_supply/cp_master"

    private const val USB_ONLINE = "$USB/online"
    private const val USB_REAL_TYPE = "$USB/real_type"
    private const val USB_TYPE = "$USB/type"
    private const val USB_VOLTAGE = "$USB/voltage_now"
    private const val USB_INPUT_CURRENT = "$USB/input_current_now"
    private const val CP_VBUS = "$CP/cp_vbus"
    private const val CP_IBUS = "$CP/cp_ibus"
    private const val CP_TDIE = "$CP/cp_tdie"

    private const val CP_MIN_MV = 3000
    private const val CP_MIN_MA = 100

    private val FAST_TYPES = listOf("PD", "HVDCP", "QC")

    @JvmStatic
    fun read(): ChargerStatus {
        if (readInt(USB_ONLINE) != 1) {
            return ChargerStatus(false, false, R.string.charger_hint_unplugged, -1f, -1f, 0)
        }

        // cp_master/present stays 0 on this kernel even while the pump is charging, so treat
        // the pump as active whenever it reports a real input voltage and current.
        val cpMillivolts = readInt(CP_VBUS)
        val cpMilliamps = readInt(CP_IBUS)
        val pumpActive = cpMillivolts >= CP_MIN_MV && cpMilliamps >= CP_MIN_MA

        val type = (FileUtils.readOneLine(USB_REAL_TYPE)
            ?: FileUtils.readOneLine(USB_TYPE))?.trim()?.uppercase().orEmpty()
        val hint = when {
            pumpActive || FAST_TYPES.any { type.contains(it) } -> R.string.charger_hint_fast
            type == "SDP" || type == "CDP" -> R.string.charger_hint_computer
            type == "DCP" -> R.string.charger_hint_wall
            else -> R.string.charger_hint_generic
        }

        // While the pump is running it carries the charger input, so its readings are the
        // real ones. The usb nodes read 0 during PD charging.
        val millivolts = if (pumpActive) cpMillivolts else readInt(USB_VOLTAGE)
        val milliamps = if (pumpActive) cpMilliamps else readInt(USB_INPUT_CURRENT)

        return ChargerStatus(
            online = true,
            pumpActive = pumpActive,
            hintRes = hint,
            volts = if (millivolts > 0) millivolts / 1000f else -1f,
            amps = if (milliamps >= 0) milliamps / 1000f else -1f,
            chipTemp = if (pumpActive) readInt(CP_TDIE) else 0,
        )
    }

    private fun readInt(path: String): Int {
        if (!FileUtils.isFileReadable(path)) return Int.MIN_VALUE
        return FileUtils.readOneLine(path)?.trim()?.toIntOrNull() ?: Int.MIN_VALUE
    }
}
