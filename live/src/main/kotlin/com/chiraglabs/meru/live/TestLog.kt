package com.chiraglabs.meru.live

import android.util.Log
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Every test line goes to logcat and to a file on the phone, so a USB hiccup can't lose a test.
 * Files: /sdcard/Android/data/com.chiraglabs.meru.live/files/live-*.log (adb pull).
 */
object TestLog {
    @Volatile var file: File? = null
    private val stamp = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS")

    fun d(msg: String) {
        // The companion must never ship transcripts in logcat or on external storage.
        if (BuildConfig.BUILD_TYPE == "release") return
        Log.d("MeruLive", msg)
        val f = file ?: return
        synchronized(this) { runCatching { f.appendText("${LocalDateTime.now().format(stamp)} $msg\n") } }
    }
}
