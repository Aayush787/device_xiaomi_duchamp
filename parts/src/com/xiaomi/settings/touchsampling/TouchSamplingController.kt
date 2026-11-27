/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.touchsampling

import android.util.Log
import com.xiaomi.settings.utils.FileUtils
import java.io.FileWriter

object TouchSamplingController {
    const val HTSR_PATH = "/sys/devices/virtual/touch/touch_dev/bump_sample_rate"

    fun isSupported() = FileUtils.fileExists(HTSR_PATH) &&
        FileUtils.isFileReadable(HTSR_PATH) && FileUtils.isFileWritable(HTSR_PATH)

    fun readState(): Boolean? = when (FileUtils.readOneLine(HTSR_PATH)?.trim()) {
        "0" -> false
        "1" -> true
        else -> null
    }

    /** Verify the node before publishing success; retry on the next service tick. */
    fun apply(enabled: Boolean): Boolean {
        if (!isSupported()) return false
        if (readState() == enabled) return true
        try {
            FileWriter(HTSR_PATH).use { it.write(if (enabled) "1" else "0") }
        } catch (e: Exception) {
            Log.w("TouchSamplingController", "Failed to write touch sampling state", e)
            return false
        }
        return readState() == enabled
    }
}
