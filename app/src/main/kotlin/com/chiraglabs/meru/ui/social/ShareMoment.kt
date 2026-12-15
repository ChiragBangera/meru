package com.chiraglabs.meru.ui.social

import com.chiraglabs.meru.data.DayState
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitScore
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.ui.components.formatDuration
import java.util.Locale

// ── Share card (board ShareCard): one practice moment as an image ──────
// Every number comes from the habit's PlanScore, so the card says what the
// habit page says.

enum class ShareLayout(val label: String) { STATS("Stats"), RING("Ring"), MINIMAL("Minimal"), STICKER("Sticker") }

enum class ShareBack(val label: String) { PHOTO("Photo"), PAPER("Paper"), INK("Ink") }

data class ShareMoment(
    val title: String,
    /** Stats kicker: "MEDITATE · DAY 52". */
    val kicker: String,
    /** Stats numeral: total time, the running count, or the kept days. */
    val big: String,
    /** "2-day streak · strength 87 · 92% on plan". */
    val line: String,
    /** The last 16 days, oldest first: 0 nothing, 1 some, 2 most, 3 kept. */
    val strip: List<Int>,
    /** 0..100, for the ring. */
    val strength: Int,
    /** Days kept (part days count): the mala's beads. */
    val keptDays: Int,
    /** Minimal: "52 days\nof sitting." */
    val headline: String,
    /** Sticker numeral and its line: "52 days", "16 h 40 m · on plan 92%". */
    val stickerBig: String,
    val stickerLine: String,
) {
    companion object {
        const val STRIP_DAYS = 16
        const val TAGLINE = "The effort is the reward."

        fun of(
            habit: HabitEntity,
            score: HabitScore?,
            totalMinutes: Double,
            lifetime: Double,
            today: Long,
        ): ShareMoment {
            val days = score?.days.orEmpty()
            val kept = days.count { it.state == DayState.KEPT || it.state == DayState.PART }
            val strength = score?.let { Math.round(it.strength * 100).toInt() } ?: 0
            val onPlan = score?.onPlanRate?.let { Math.round(it * 100).toInt() }
            val isTime = habit.trackingMode == TrackingMode.MINUTES.ordinal
            val isCount = habit.trackingMode == TrackingMode.COUNT.ordinal
            val daysWord = daysWord(kept)

            val big = when {
                isTime -> formatDuration(totalMinutes)
                isCount -> "${Schedule.formatAmount(lifetime)} ${countUnit(habit, lifetime)}".trim()
                else -> daysWord
            }
            val streak = score?.streak ?: 0
            val line = listOfNotNull(
                if (habit.isAccumulating) "Running total" else "$streak-day streak",
                "strength $strength",
                onPlan?.let { "$it% on plan" },
            ).joinToString(" · ")

            val byDay = days.associateBy { it.day }
            val strip = (STRIP_DAYS - 1 downTo 0).map { back ->
                // Half a day in, so a DST change can't land on the wrong date.
                val d = byDay[Schedule.startOfDayMillis(today - back * DAY + DAY / 2)]
                when {
                    d == null -> 0
                    d.state == DayState.KEPT -> 3
                    d.share >= 0.5 -> 2
                    d.share > 0.0 || d.amount > 0.0 -> 1
                    else -> 0
                }
            }

            val sitting = isSitting(habit)
            val headline = "$daysWord\nof ${if (sitting) "sitting" else habit.title}."
            val stickerBig = if (isCount && !isTime) big else daysWord
            val stickerLine = listOfNotNull(
                if (isTime) formatDuration(totalMinutes) else if (isCount) daysWord else "$streak-day streak",
                onPlan?.let { "on plan $it%" },
            ).joinToString(" · ")

            return ShareMoment(
                title = habit.title,
                kicker = "${habit.title.uppercase(Locale.getDefault())} · DAY $kept",
                big = big,
                line = line,
                strip = strip,
                strength = strength.coerceIn(0, 100),
                keptDays = kept,
                headline = headline,
                stickerBig = stickerBig,
                stickerLine = stickerLine,
            )
        }

        private const val DAY = 86_400_000L

        private fun daysWord(n: Int) = if (n == 1) "1 day" else "$n days"

        private fun countUnit(habit: HabitEntity, amount: Double): String {
            val u = (habit.unitLabel ?: habit.unit).ifBlank { "times" }
            return if (amount == 1.0 && u.endsWith("s")) u.dropLast(1) else u
        }

        /** Meditation is "sitting", as the habit page's verbs say "sat". */
        private fun isSitting(habit: HabitEntity) =
            habit.icon.contains("medit", ignoreCase = true) || habit.title.contains("medit", ignoreCase = true)
    }
}
