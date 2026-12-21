package com.chiraglabs.meru.live

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager

/**
 * Whether Live may use the phone's calendar: the person's own yes, kept apart from Android's
 * permission. Meru's Calendar asks for that permission too, and showing events on a screen is
 * not a yes to sending them in a session.
 */
object LiveCalendar {
    val permissions = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
    private const val YES = "calendar_yes"

    private fun prefs(context: Context) = context.getSharedPreferences("meru_live", 0)
    fun permitted(context: Context) = permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /** Up to 0.9.1 only Live's switch asked for the permission, so having it then was a yes to Live. Settled once. */
    @Synchronized fun settle(context: Context) {
        val p = prefs(context)
        if (!p.contains(YES)) p.edit().putBoolean(YES, permitted(context)).commit()
    }

    fun on(context: Context): Boolean {
        settle(context)
        return prefs(context).getBoolean(YES, false) && permitted(context)
    }

    fun set(context: Context, on: Boolean) { prefs(context).edit().putBoolean(YES, on).apply() }
}
