package com.chiraglabs.meru.meru

import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.ui.tasks.QuickRead
import com.chiraglabs.meru.ui.tasks.QuickState
import com.chiraglabs.meru.ui.tasks.TaskDraft
import com.chiraglabs.meru.ui.tasks.TaskWords
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Quick add's day chips on Meru's Tasks page (Prototype board `.opts`). */
enum class QuickPick(val words: String) { TODAY("Today"), TOMORROW("Tomorrow"), SOMEDAY("Someday") }

/**
 * What Meru's quick-add field holds while you type (5 Nov, Tasks in Meru).
 * Reads dates with the app's own parser ([QuickRead]) and saves through the
 * same [QuickState.draft] as the app's Quick add. A day chip overrides what
 * was read, keeping its time. No date at all goes to Someday, never Today.
 * Pure, JVM-tested (MeruQuickTest).
 */
data class MeruQuick(
    val text: String = "",
    /** Keep as text: the typed date stays in the title. */
    val keep: Boolean = false,
    /** A day chip, over what was read; null follows the text. */
    val pick: QuickPick? = null,
    /** Remind as tapped; null follows the date (on when it has a time), as the app's Quick add. */
    val remind: Boolean? = null,
    val high: Boolean = false,
) {
    val hasText: Boolean get() = text.isNotBlank()

    fun read(now: LocalDateTime): QuickRead? = if (keep || !hasText) null else QuickRead.of(text, now)

    /** The app's Quick add state for this: the chip becomes its picked day. */
    fun state(now: LocalDateTime): QuickState {
        val today = now.toLocalDate()
        val minute = read(now)?.minute
        val picked = pick?.let {
            when (it) {
                QuickPick.TODAY -> TaskDraft(day = today, minute = minute)
                QuickPick.TOMORROW -> TaskDraft(day = today.plusDays(1), minute = minute)
                QuickPick.SOMEDAY -> TaskDraft(day = null, minute = null)
            }
        }
        return QuickState(text = text, keep = keep, picked = picked, remind = remind, high = high)
    }

    /** What Add saves. The title starts with a capital, as the board's. */
    fun draft(now: LocalDateTime): TaskDraft {
        val d = state(now).draft(now.toLocalDate(), landsToday = false, now = now)
        return d.copy(title = d.title.trim().replaceFirstChar { it.uppercaseChar() })
    }

    fun toTask(now: LocalDateTime, zone: ZoneId = ZoneId.systemDefault()): TaskEntity = draft(now).toTask(null, zone)

    /** The lit day chip: Today or Tomorrow by the day it lands on, Someday only when tapped. */
    fun litDay(now: LocalDateTime): QuickPick? {
        if (pick == QuickPick.SOMEDAY) return QuickPick.SOMEDAY
        val today = now.toLocalDate()
        return when (draft(now).day) {
            today -> QuickPick.TODAY
            today.plusDays(1) -> QuickPick.TOMORROW
            else -> null
        }
    }

    /** Remind is lit: on, and there's a day to remind on. */
    fun remindOn(now: LocalDateTime): Boolean = draft(now).let { it.remind && it.day != null }

    /** A chip tapped again lets go of it. */
    fun tap(p: QuickPick): MeruQuick = copy(pick = if (pick == p) null else p)

    fun tapRemind(now: LocalDateTime): MeruQuick = copy(remind = !remindOn(now))

    /** After Add: the field empties for the next one. */
    fun cleared(): MeruQuick = MeruQuick()

    companion object {
        /** "Tomorrow, 10:00 am" · "Fri" · "Someday": where it lands, for the read line and "Added to …". */
        fun whenWords(d: TaskDraft, today: LocalDate, is24: Boolean): String =
            if (d.day == null) "Someday" else TaskWords.chip(d, today, is24)
    }
}
