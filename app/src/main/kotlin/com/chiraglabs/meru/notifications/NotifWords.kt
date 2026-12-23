package com.chiraglabs.meru.notifications

import com.chiraglabs.meru.calendar.News
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.clockWords
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A card's two lines. */
data class CardWords(val title: String, val body: String)

/** Where a habit sits in the day, for "Coffee done?" and "Before shower". */
sealed interface Anchor {
    val name: String
    data class After(override val name: String) : Anchor
    data class Before(override val name: String) : Anchor
}

/**
 * Every notification's words (NotifCatalog board, with the changes on the
 * Notifications review board). Pure, so the New habit preview and the shade
 * say the same thing and both are unit-tested.
 */
object NotifWords {

    /** "to meditate" for one-word names, "for digital sunset" otherwise. */
    fun subject(name: String): String {
        val lower = name.trim().replaceFirstChar { it.lowercaseChar() }
        return if (lower.contains(' ')) "for $lower" else "to $lower"
    }

    fun nudgeTitle(name: String, anchor: Anchor?): String = when (anchor) {
        is Anchor.After -> "${anchor.name} done? Time ${subject(name)}."
        is Anchor.Before -> "${anchor.name} soon. Time ${subject(name)}."
        null -> "Time ${subject(name)}."
    }

    private fun onPlanUntil(windowEnd: Int?, is24: Boolean): String? =
        windowEnd?.let { "on plan until ${clockWords(it, is24)}" }

    /** A check habit's one nudge: its why, then the window. */
    fun checkNudge(name: String, anchor: Anchor?, why: String, windowEnd: Int?, is24: Boolean): CardWords {
        val parts = listOfNotNull(why.trim().ifBlank { null }, onPlanUntil(windowEnd, is24))
        return CardWords(nudgeTitle(name, anchor), parts.joinToString(" · ").cap().ifBlank { "Once today" })
    }

    /** A time habit's one nudge: "20 min · on plan until 7:10 am". */
    fun timeNudge(name: String, anchor: Anchor?, minutes: Int, windowEnd: Int?, is24: Boolean): CardWords =
        CardWords(nudgeTitle(name, anchor), "$minutes min · " + (onPlanUntil(windowEnd, is24) ?: "today"))

    /** "Water · 3 of 8". */
    fun countTitle(name: String, done: Double, target: Double): String =
        "$name · ${Schedule.formatAmount(done)} of ${Schedule.formatAmount(target)}"

    fun goalMet(name: String, target: Double): CardWords =
        CardWords("$name · goal met, ${Schedule.formatAmount(target)} of ${Schedule.formatAmount(target)}", "Nudges stop for today.")

    /**
     * A count card: paced (next dose and pace) or a single nudge. [justLogged]
     * is the in-place update after +1 / +2.
     */
    fun countCard(
        name: String,
        done: Double,
        target: Double,
        nextDose: Int?,
        nextAt: Int?,
        behindBy: Double,
        windowEnd: Int?,
        justLogged: Boolean,
        is24: Boolean,
    ): CardWords {
        if (done >= target) return goalMet(name, target)
        val left = Schedule.formatAmount(target - done)
        val body = when {
            nextDose != null && nextAt != null -> {
                val next = "Next +$nextDose by ${clockWords(nextAt, is24)}"
                when {
                    justLogged -> "Logged. $next."
                    behindBy > 0 -> "$next · ${Schedule.formatAmount(behindBy)} behind"
                    else -> "$next · you’re on pace"
                }
            }
            justLogged -> "Logged. $left to go today."
            else -> onPlanUntil(windowEnd, is24)?.cap() ?: "$left to go today"
        }
        return CardWords(countTitle(name, done, target), body)
    }

    /** A paced time habit: "Stretch · next 5 min", "5 of 15 min today". */
    fun pacedTime(name: String, share: Int, doneMinutes: Double, target: Double): CardWords =
        CardWords("$name · next $share min", "${Schedule.formatAmount(doneMinutes)} of ${Schedule.formatAmount(target)} min today")

    fun step(habit: String, index: Int, count: Int, stepTitle: String): CardWords =
        CardWords("$habit · step ${index + 1} of $count", stepTitle)

    // ── After an action: the card updates in place with Undo ─────────────

    fun kept(name: String, onPlan: Boolean): CardWords =
        CardWords("$name kept", if (onPlan) "On plan" else "Logged for today")

    fun timeLogged(name: String, minutes: Int, onPlan: Boolean): CardWords =
        CardWords("$name · $minutes min logged", if (onPlan) "On plan · logged by hand" else "Logged by hand")

    fun stepDone(habit: String, stepTitle: String, habitDone: Boolean): CardWords =
        if (habitDone) CardWords("$habit kept", "Last step done: $stepTitle") else CardWords("$habit · step done", stepTitle)

    // ── Morning check-in: one card for the whole night ───────────────────

    fun checkIn(names: List<String>): CardWords = when (names.size) {
        0 -> CardWords("", "")
        1 -> CardWords("Did you keep ${names[0].replaceFirstChar { it.lowercaseChar() }} last night?", "One tap, logged for yesterday")
        else -> CardWords("${names.size} left open last night", names.joinToString(" · ") + ". One tap, logged for yesterday.")
    }

    fun checkInLogged(count: Int): CardWords =
        CardWords(if (count == 1) "Logged for last night" else (if (count == 2) "Both" else "All $count") + " logged for last night", "Marked logged later")

    // ── Evening plan ─────────────────────────────────────────────────────

    /** "Plan Wednesday". [voice]: it opens Meru listening; without it, Calendar. */
    fun eveningPlan(weekday: String, voice: Boolean): CardWords =
        CardWords("Plan $weekday", if (voice) "One minute: tell Meru what matters, and it finds the time" else "One minute: check tomorrow’s moments")

    /**
     * Sunday look-back (NotifCatalog): the week's on-plan share, then the one
     * drift suggestion if there is one, else next week's focus.
     */
    /** After two failed nightly backups in a row (NotifCatalog). */
    fun backupFailed(): CardWords = CardWords("Backup didn’t save", "The folder moved. Pick it again to keep nightly copies.")

    fun lookBack(onPlanPercent: Int?, drifted: String?, late: Boolean, focusSet: Boolean): CardWords = CardWords(
        if (onPlanPercent == null) "Your week in Meru" else "Your week: $onPlanPercent% on plan",
        when {
            drifted != null -> "$drifted drifted ${if (late) "late" else "early"}. One suggestion inside."
            focusSet -> "Next week’s focus is set. See how this one went."
            else -> "Pick one focus for next week."
        },
    )

    // ── Focus timer ──────────────────────────────────────────────────────

    /** "Before shower", "After coffee"; null for a clock-time or any-time plan. */
    fun planPhrase(anchor: Anchor?): String? = when (anchor) {
        is Anchor.Before -> "Before ${anchor.name.lowercase()}"
        is Anchor.After -> "After ${anchor.name.lowercase()}"
        null -> null
    }

    fun clock(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    fun focus(name: String, elapsedSec: Long, limitSec: Int?, paused: Boolean, anchor: Anchor?, dndOn: Boolean): CardWords {
        val title = when {
            limitSec == null -> "$name · ${clock(elapsedSec)}" + if (paused) " · paused" else ""
            paused -> "$name · paused, ${clock(limitSec - elapsedSec)} left"
            else -> "$name · ${clock(limitSec - elapsedSec)} left of ${clock(limitSec.toLong())}"
        }
        val body = listOfNotNull(
            planPhrase(anchor),
            if (dndOn) "Do Not Disturb is on until it ends" else null,
        ).joinToString(" · ").ifBlank { if (limitSec == null) "Open session" else "Focusing" }
        return CardWords(title, body)
    }

    fun timesUp(name: String, minutes: Int, onPlan: Boolean, strength: Int?): CardWords =
        CardWords(
            "Time’s up · $name",
            listOfNotNull("$minutes min logged", if (onPlan) "on plan" else null, strength?.let { "strength $it" }).joinToString(" · "),
        )

    // ── Tasks ────────────────────────────────────────────────────────────

    fun taskDue(title: String, notes: String): CardWords =
        CardWords("$title · due now", notes.trim().ifBlank { "Due now" })

    /** At the time it's planned for, which says nothing about when it's due. */
    fun taskPlanned(title: String, notes: String): CardWords =
        CardWords("$title · planned for now", notes.trim().ifBlank { "You planned it for this time" })

    /** An event Meru rings for. [calendar] says whose it is; an event without a name is one Meru couldn't read. */
    fun event(news: News, calendar: String, now: Long, is24: Boolean, zone: ZoneId): CardWords {
        fun time(at: Long) = Instant.ofEpochMilli(at).atZone(zone)
        val today = time(now).toLocalDate()
        fun clock(at: Long) = time(at).let { clockWords(it.hour * 60 + it.minute, is24) }
        fun weekday(at: Long) = time(at).format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault()))
        // "at 8 pm", "tomorrow at 8 pm", "Sat at 8 pm".
        fun on(at: Long) = when (time(at).toLocalDate()) { today -> ""; today.plusDays(1) -> "tomorrow "; else -> weekday(at) + " " } + "at " + clock(at)
        fun was(at: Long, start: Long) = (if (time(at).toLocalDate() == time(start).toLocalDate()) "" else weekday(at) + " ") + clock(at)
        fun body(vararg parts: String?) = (parts.toList() + calendar).filterNotNull().joinToString(" · ")
        return when (news) {
            is News.Starts -> CardWords(
                (news.title ?: "An event starts") + " " + on(news.start),
                body(soon(news.start - now), news.was?.let { "moved from " + was(it, news.start) }),
            )
            is News.Started -> CardWords("${news.title ?: "An event"} started ${on(news.start)}", body(news.was?.let { "It was ${was(it, news.start)} when you set this" }))
            is News.Gone -> CardWords("The event you set this for is gone", body("It was " + on(news.start)))
        }
    }

    /** "In 10 min", counting the seconds an alarm comes late as part of it. */
    private fun soon(left: Long): String {
        val minutes = ((left + 59_999) / 60_000).toInt()
        val days = minutes / (24 * 60)
        return when {
            minutes <= 0 -> "Starting now"
            minutes % (24 * 60) == 0 -> if (days == 1) "In 1 day" else "In $days days"
            minutes < 60 -> "In $minutes min"
            minutes % 60 == 0 -> "In ${minutes / 60} h"
            else -> "In ${minutes / 60} h ${minutes % 60} m"
        }
    }

    fun overdue(titles: List<String>, firstNotes: String, dueWords: String): CardWords = when (titles.size) {
        0 -> CardWords("", "")
        1 -> CardWords("Overdue: ${titles[0]}", listOfNotNull("Was due $dueWords.", firstNotes.trim().ifBlank { null }).joinToString(" "))
        else -> CardWords("${titles.size} tasks overdue", titles.joinToString(" · "))
    }

    private fun String.cap(): String = replaceFirstChar { it.uppercaseChar() }
}
