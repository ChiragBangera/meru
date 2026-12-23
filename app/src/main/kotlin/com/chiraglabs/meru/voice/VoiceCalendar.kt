package com.chiraglabs.meru.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import com.chiraglabs.meru.live.BookState

/**
 * Whether voice may find, add and change events: the person's own yes, kept apart from Android's
 * permission. Showing events in Meru is not a yes to sending them in a session, and the yes from
 * before voice could change events is asked for once more.
 */
object VoiceCalendar {
    val permissions = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
    /** The yes from before: finding and adding only. */
    private const val OLD_YES = "calendar_yes"
    private const val YES = "calendar_change_yes"

    private fun prefs(context: Context) = context.getSharedPreferences("meru_live", 0)
    fun permitted(context: Context) = permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /** Up to 0.9.1 only Live's switch asked for the permission, so having it then was a yes to Live. Settled once, before Meru's Calendar can ask. */
    @Synchronized fun settle(context: Context) {
        val p = prefs(context)
        if (!p.contains(OLD_YES)) p.edit().putBoolean(OLD_YES, permitted(context)).commit()
    }

    /** OFF, ASK_AGAIN, or READY for yes. It says nothing about Android's permission. */
    fun state(context: Context): BookState {
        settle(context)
        val p = prefs(context)
        return when {
            p.contains(YES) -> if (p.getBoolean(YES, false)) BookState.READY else BookState.OFF
            p.getBoolean(OLD_YES, false) -> BookState.ASK_AGAIN
            else -> BookState.OFF
        }
    }

    fun on(context: Context) = state(context) == BookState.READY

    fun set(context: Context, on: Boolean) { prefs(context).edit().putBoolean(YES, on).apply() }

    /** Meru shows no calendar any more: the yes was for those, and one shown later needs a new one. */
    fun noneShown(context: Context) { if (on(context)) set(context, false) }
}
