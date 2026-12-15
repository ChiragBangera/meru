package com.chiraglabs.meru.share

import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.clockWords
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// ── Share to Meru (boards ShareSheet, ShareCapture; review changes 08–14) ──
// Pure: what a share carries, the five WHEN choices and their lines, the
// practice chips, the words on the button and the done state. The app has no
// internet access, so a page's title is whatever the other app sends.

/** What another app handed over. [title] may be blank; [url] is the first link in the text. */
data class Shared(val title: String, val url: String?, val titleIsGuess: Boolean)

object ShareText {
    private val URL = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /**
     * Title: the subject the app sends, else the words around the link, else
     * the link's site and path (marked a guess, so the field starts selected).
     */
    fun read(subject: String?, text: String?): Shared {
        val body = text.orEmpty().trim()
        val url = URL.find(body)?.value?.trimEnd('.', ',', ')', ';', '!', '?')
        val around = (if (url != null) body.replace(url, " ") else body)
            .replace(Regex("\\s+"), " ")
            .trim(' ', '-', '–', '—', ':', '|', '·')
        val subj = subject.orEmpty().trim()
        return when {
            subj.isNotEmpty() && subj != url -> Shared(subj.take(MAX_TITLE), url, titleIsGuess = false)
            around.isNotEmpty() -> Shared(around.take(MAX_TITLE), url, titleIsGuess = false)
            url != null -> Shared(siteAndPath(url), url, titleIsGuess = true)
            else -> Shared("", null, titleIsGuess = false)
        }
    }

    /** "example.com/20-page-rule" from "https://www.example.com/20-page-rule/?utm=x". */
    fun siteAndPath(url: String): String {
        val noScheme = url.substringAfter("://", url).removePrefix("www.")
        return noScheme.substringBefore('?').substringBefore('#').trimEnd('/').take(MAX_TITLE)
    }

    const val MAX_TITLE = 120
}

enum class ShareWhen(val label: String) {
    TODAY("Today"),
    TONIGHT("Tonight"),
    TOMORROW("Tomorrow"),
    WEEKEND("This weekend"),
    SOMEDAY("Someday"),
}

/** Where a task lands: [day] null = Someday; [minute] null = all day. */
data class ShareDue(val day: LocalDate?, val minute: Int?)

object ShareWhens {
    private val DAY = DateTimeFormatter.ofPattern("EEE MMM d", Locale.getDefault())
    private val WEEKEND_DAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())

    /**
     * Tonight: the first moment from 7 pm on (Dinner, 8:30 pm, by default),
     * else 8 pm. Already past it: the next half hour, never after 11:30 pm.
     */
    fun tonightMinute(moments: List<MomentEntity>, now: LocalDateTime): Int {
        val planned = moments.map { it.minuteOfDay }.filter { it in EVENING_FROM until 22 * 60 }.minOrNull() ?: 20 * 60
        val nowMinute = now.hour * 60 + now.minute
        if (planned > nowMinute) return planned
        val nextHalf = (nowMinute / 30 + 1) * 30
        return nextHalf.coerceAtMost(23 * 60 + 30)
    }

    /** This weekend: today on a Saturday or Sunday, else the coming Saturday. */
    fun weekend(today: LocalDate): LocalDate = when (today.dayOfWeek) {
        DayOfWeek.SATURDAY, DayOfWeek.SUNDAY -> today
        else -> today.plusDays((DayOfWeek.SATURDAY.value - today.dayOfWeek.value).toLong())
    }

    fun due(choice: ShareWhen, moments: List<MomentEntity>, now: LocalDateTime): ShareDue {
        val today = now.toLocalDate()
        return when (choice) {
            ShareWhen.TODAY -> ShareDue(today, null)
            ShareWhen.TONIGHT -> ShareDue(today, tonightMinute(moments, now))
            ShareWhen.TOMORROW -> ShareDue(today.plusDays(1), null)
            ShareWhen.WEEKEND -> ShareDue(weekend(today), null)
            ShareWhen.SOMEDAY -> ShareDue(null, null)
        }
    }

    /** The line under the chips. */
    fun line(choice: ShareWhen, moments: List<MomentEntity>, now: LocalDateTime, is24Hour: Boolean): String {
        val d = due(choice, moments, now)
        return when (choice) {
            ShareWhen.TODAY -> "Today, ${DAY.format(d.day)} · shows up in Today’s list"
            ShareWhen.TONIGHT -> "Tonight, ${DAY.format(d.day)} at ${clockWords(d.minute ?: 0, is24Hour)} · lands in the evening section"
            ShareWhen.TOMORROW -> "Tomorrow, ${DAY.format(d.day)} · no time set"
            ShareWhen.WEEKEND -> "${WEEKEND_DAY.format(d.day)} · no time set"
            ShareWhen.SOMEDAY -> "No date. It waits in Someday until you plan it."
        }
    }

    /** The done state's line before the title: "Tonight", "Someday". */
    fun short(choice: ShareWhen): String = choice.label

    private const val EVENING_FROM = 19 * 60
}

object SharePractices {
    const val SHOWN = 5

    /** The practice you last saved for first, then the rest in their own order. */
    fun ordered(habits: List<HabitEntity>, recentIds: List<Long>): List<HabitEntity> {
        val live = habits.filter { !it.deleted && it.pausedAt == null }
        val recent = recentIds.mapNotNull { id -> live.firstOrNull { it.id == id } }.take(1)
        return recent + live.filter { h -> recent.none { it.id == h.id } }
    }

    /** Three to a row as drawn; two when a name wouldn't fit a third of the sheet. */
    fun columns(shown: List<HabitEntity>, roomDp: Float = 400f): Int =
        if (roomDp >= 380f && shown.all { it.title.length <= 9 }) 3 else 2

    fun isTimed(h: HabitEntity): Boolean = h.trackingMode == TrackingMode.MINUTES.ordinal

    fun note(h: HabitEntity): String = if (isTimed(h)) {
        "Opens next time you start ${h.title}. It is not a task, so there is nothing to check off."
    } else {
        "Waits on ${h.title}’s page until you’re done with it. It is not a task, so there is nothing to check off."
    }

    fun doneLine(h: HabitEntity): String = if (isTimed(h)) {
        "Opens with your next ${h.title} session"
    } else {
        "Waits on ${h.title}’s page"
    }

    /** Share-sheet label: "Save for Read"; a long name shows on its own. */
    fun shortcutLabel(title: String): String = if (title.length <= 10) "Save for $title" else title
}
