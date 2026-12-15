package com.chiraglabs.meru.meru

import android.content.Context
import com.chiraglabs.meru.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Dev app only: what the bead did through a day (shown, hidden, the unlock,
 * the service starting or refused, restarts), in files/meru_trace.txt, for
 * checking a day on a phone. Logcat doesn't hold a day. Nothing in the Play app.
 *
 *   adb exec-out run-as com.chiraglabs.sadhana.dev cat files/meru_trace.txt
 */
object MeruTrace {
    private const val MAX_BYTES = 400_000L
    private val io by lazy { Executors.newSingleThreadExecutor() }
    private val stamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    @Volatile private var last: String? = null

    fun log(context: Context, what: String) {
        if (!BuildConfig.DEV) return
        val dir = context.applicationContext.filesDir
        val at = System.currentTimeMillis()
        io.execute {
            runCatching {
                val f = File(dir, "meru_trace.txt")
                if (f.length() > MAX_BYTES) f.renameTo(File(dir, "meru_trace.1.txt"))
                f.appendText("${stamp.format(Date(at))} ${android.os.Process.myPid()} $what\n")
            }
        }
    }

    /** Logs only when [what] differs from the last such line (the frame shown, say). */
    fun change(context: Context, what: String) {
        if (!BuildConfig.DEV || what == last) return
        last = what
        log(context, what)
    }
}
