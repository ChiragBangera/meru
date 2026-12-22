package com.chiraglabs.meru.plan

import com.chiraglabs.meru.calendar.Access
import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.calendar.CalendarRead
import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.EffortSessionEntity
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.PlanScore
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.planVersionOf
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** Made-up days for the planning page's tests: a Tuesday evening in December, and the Wednesday after it. */
abstract class SeenDay {
    protected val zone = ZoneId.of("Asia/Kolkata")
    protected val tuesday = LocalDate.of(2026, 12, 22)
    protected val wednesday = tuesday.plusDays(1)
    protected fun millis(d: LocalDate, minute: Int = 0) = d.atStartOfDay(zone).toInstant().toEpochMilli() + minute * 60_000L
    protected val moments = listOf(MomentEntity(id = 1, name = "Waking up", minuteOfDay = 390), MomentEntity(id = 7, name = "Bedtime", minuteOfDay = 1350))
    protected val hours = Hours(DayOfWeek.entries.take(5).toSet(), start = 570, end = 1110, after = 30, until = 1410, before = 30)
    protected val source = CalendarSource(1, "a|Personal", "a", "Personal", 0, canEdit = true, syncOn = true)

    protected fun habit(id: Long, title: String, minutes: Double? = 45.0, at: Int? = null) = HabitEntity(
        id = id, title = title, createdAt = millis(tuesday.minusDays(60)), planKind = (if (at == null) PlanKind.ANYTIME else PlanKind.CLOCK).ordinal, planMinute = at,
        trackingMode = (if (minutes == null) TrackingMode.DONE else TrackingMode.MINUTES).ordinal, target = minutes ?: 1.0,
    )

    protected fun event(id: Long, title: String, from: Int, to: Int, on: LocalDate = tuesday, free: Boolean = false, allDay: Boolean = false, busyOnly: Boolean = false) =
        if (allDay) CalEvent(id, on.toEpochDay() * 86_400_000L, on.plusDays(1).toEpochDay() * 86_400_000L, true, title, "", null, free, source, busyOnly)
        else CalEvent(id, millis(on, from), millis(on, to), false, title, "", null, free, source, busyOnly)

    protected fun task(id: Long, title: String, due: LocalDate? = tuesday, at: Int? = null, minutes: Int? = 45) =
        TaskEntity(id = id, title = title, dueAt = due?.let { millis(it, at ?: 0) }, allDay = due != null && at == null, durationMinutes = minutes)

    protected fun seen(
        date: LocalDate = tuesday, now: Int = 1110, habits: List<HabitEntity> = emptyList(), tasks: List<TaskEntity> = emptyList(), events: List<CalEvent> = emptyList(),
        done: List<CompletionEntity> = emptyList(), sessions: List<EffortSessionEntity> = emptyList(), read: CalendarRead = CalendarRead(Access.ON, events), planning: Planning = Planning(hours),
    ): DaySeen {
        val book = PlanBook(moments, habits.map { planVersionOf(it, it.createdAt) }, emptyList(), emptyList(), habits, zone)
        val scores = habits.associate { h -> h.id to PlanScore.score(h, book, done.filter { it.habitId == h.id }, sessions.filter { it.habitId == h.id }, millis(tuesday)) }
        val at = tuesday.atTime(now / 60, now % 60)
        val facts = PlanThings.of(date, at, habits, scores, book, moments, tasks, read, planning, null, zone)
        return DaySeen(at, facts, planning, read, habits.associateBy { it.id }, tasks.associateBy { it.id }, book, moments, scores)
    }
}
