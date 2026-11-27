/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.utils

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import java.util.ArrayDeque

/** One process-wide FIFO for the thermal, bypass and touch automation toasts. */
object PerAppToastQueue {
    private data class Entry(val context: Context, val message: String)
    private val handler = Handler(Looper.getMainLooper())
    private val pending = ArrayDeque<Entry>()
    private var current: Toast? = null
    private var watchdog: Runnable? = null
    private var gapPending = false

    fun show(context: Context, message: String) {
        handler.post {
            pending.addLast(Entry(context.applicationContext, message))
            showNext()
        }
    }

    private fun showNext() {
        if (current != null || gapPending || pending.isEmpty()) return
        val entry = pending.removeFirst()
        try {
            val toast = Toast.makeText(entry.context, entry.message, Toast.LENGTH_SHORT)
            current = toast
            toast.addCallback(object : Toast.Callback() {
                override fun onToastHidden() {
                    handler.post { finish(toast) }
                }
            })
            // Avoid wedging the queue if SystemUI drops a toast or its callback.
            watchdog = Runnable {
                if (current === toast) {
                    toast.cancel()
                    finish(toast)
                }
            }.also { handler.postDelayed(it, 10000L) }
            toast.show()
        } catch (e: Exception) {
            Log.w("PerAppToastQueue", "Unable to show automation toast", e)
            watchdog?.let { handler.removeCallbacks(it) }
            watchdog = null
            current = null
            scheduleNext()
        }
    }

    private fun finish(toast: Toast) {
        if (current !== toast) return
        watchdog?.let { handler.removeCallbacks(it) }
        watchdog = null
        current = null
        scheduleNext()
    }

    private fun scheduleNext() {
        gapPending = true
        handler.postDelayed({
            gapPending = false
            showNext()
        }, 150L)
    }
}
