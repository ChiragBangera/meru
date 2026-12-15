package com.chiraglabs.meru.meru

import android.content.Context
import com.chiraglabs.meru.BuildConfig

/**
 * The time Meru reads. In the dev app (debuggable or not) it can run ahead, so a whole day can be
 * walked through on the phone (Gap check: "Checking a whole day"). Release
 * builds always read the real clock.
 */
object MeruClock {
    private const val PREFS = "meru_debug"
    private const val KEY_OFFSET = "clock_offset_ms"

    fun now(context: Context): Long {
        if (!BuildConfig.DEV) return System.currentTimeMillis()
        val offset = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_OFFSET, 0L)
        return System.currentTimeMillis() + offset
    }

    /** Dev app only: make Meru's clock read [at]. Pass null to go back to the real time. */
    fun setDebugNow(context: Context, at: Long?) {
        if (!BuildConfig.DEV) return
        val offset = at?.let { it - System.currentTimeMillis() } ?: 0L
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_OFFSET, offset).apply()
    }
}
