package com.chiraglabs.meru.plan

import com.chiraglabs.meru.calendar.Access
import com.chiraglabs.meru.calendar.Asleep
import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.calendar.CalendarRead
import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.calendar.Sleep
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** The planning page's rows and bar: what's there, what's suggested, and what each says. */
class PlanLinesTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val tuesday = LocalDate.of(2026, 12, 22)
    private val wednesday = tuesday.plusDays(1)
    private fun millis(d: LocalDate, minute: Int = 0) = d.atStartOfDay(zone).toInstant().toEpochMilli() + minute * 60_000L
    private val moments = listOf(MomentEntity(id = 1, name = "Waking up", minuteOfDay = 390), MomentEntity(id = 7, name = "Bedtime", minuteOfDay = 1350))
    private val hours = Hours(DayOfWeek.entries.take(5).toSet(), start = 570, end = 1110, after = 30, until = 1410, before = 30)
    private val source = CalendarSource(1, "a|Personal", "a", "Personal", 0, canEdit = true, syncOn = true)

    private fun habit(id: Long, title: String, minutes: Double? = 45.0, at: Int? = null) = HabitEntity(
        id = id, title = title, createdAt = millis(tuesday.minusDays(60)), planKind = (if (at == null) PlanKind.ANYTIME else PlanKind.CLOCK).ordinal, planMinute = at,
        trackingMode = (if (minutes == null) TrackingMode.DONE else TrackingMode.MINUTES).ordinal, target = minutes ?: 1.0,
    )

    private fun event(id: Long, title: String, from: Int, to: Int, on: LocalDate = tuesday, free: Boolean = false, allDay: Boolean = false, busyOnly: Boolean = false) =
        if (allDay) CalEvent(id, on.toEpochDay() * 86_400_000L, on.plusDays(1).toEpochDay() * 86_400_000L, true, title, "", null, free, source, busyOnly)
        else CalEvent(id, millis(on, from), millis(on, to), false, title, "", null, free, source, busyOnly)

    private fun task(id: Long, title: String, due: LocalDate? = tuesday, at: Int? = null, minutes: Int? = 45) =
        TaskEntity(id = id, title = title, dueAt = due?.let { millis(it, at ?: 0) }, allDay = due != null && at == null, durationMinutes = minutes)

    private fun seen(
        date: LocalDate = tuesday, now: Int = 1110, habits: List<HabitEntity> = emptyList(), tasks: List<TaskEntity> = emptyList(), events: List<CalEvent> = emptyList(),
        done: List<CompletionEntity> = emptyList(), sessions: List<EffortSessionEntity> = emptyList(), read: CalendarRead = CalendarRead(Access.ON, events), planning: Planning = Planning(hours),
    ): DaySeen {
        val book = PlanBook(moments, habits.map { planVersionOf(it, it.createdAt) }, emptyList(), emptyList(), habits, zone)
        val scores = habits.associate { h -> h.id to PlanScore.score(h, book, done.filter { it.habitId == h.id }, sessions.filter { it.habitId == h.id }, millis(tuesday)) }
        val at = tuesday.atTime(now / 60, now % 60)
        val facts = PlanThings.of(date, at, habits, scores, book, moments, tasks, read, planning, null, zone)
        return DaySeen(at, facts, planning, read, habits.associateBy { it.id }, tasks.associateBy { it.id }, book, moments, scores)
    }

    private fun DaySeen.draft() = PlanDraft.make(facts.day, facts.things)
    private fun words(lines: List<PlanLine>) = lines.map { l ->
        when (l) {
            is PlanLine.Kept -> "${l.title} ${l.from}-${l.to}"
            is PlanLine.Event -> "[${l.title}] ${l.sub} ${l.from}"
            is PlanLine.There -> "${l.title}, ${l.sub} ${l.from}"
            is PlanLine.Draft -> "~${l.title}, ${l.sub} ${l.placed.from}"
        }
    }

    @Test fun `the evening, from the top`() {
        val s = seen(
            habits = listOf(habit(1, "Guitar practice")), tasks = listOf(task(1, "Cook dinner", at = 1140), task(2, "Pack", due = wednesday, minutes = 30)),
            events = listOf(event(5, "Busy", 1245, 1290), event(6, "Stand-up", 600, 615)),
        )
        assertEquals(
            listOf("Kept free after work 1110-1140", "Cook dinner, Task · 45 min 1140", "~Guitar practice · 45 min, The first gap that fits 1185", "[Busy] Personal · 45 min 1245", "~Pack, 30 min · due tomorrow 1290", "Kept free before bed 1380-1410"),
            words(PlanLines.of(s, s.draft(), false, zone)),
        )
        // Without a draft the day itself is there.
        assertEquals(listOf("Kept free after work 1110-1140", "Cook dinner, Task · 45 min 1140", "[Busy] Personal · 45 min 1245", "Kept free before bed 1380-1410"), words(PlanLines.of(s, null, false, zone)))
    }

    @Test fun `before they've answered, only what's there`() {
        val s = seen(tasks = listOf(task(1, "Call", at = 1200, minutes = null)), planning = Planning())
        assertEquals(listOf("Call, Task 1200"), words(PlanLines.of(s, null, false, zone)))
    }

    @Test fun `all-day and free events are shown, and only what takes up time is on the bar`() {
        val s = seen(events = listOf(event(1, "Holiday", 0, 0, free = true, allDay = true), event(2, "Maybe", 1200, 1230, free = true), event(3, "Call", 1260, 1290)))
        val lines = PlanLines.of(s, s.draft(), false, zone).filterIsInstance<PlanLine.Event>()
        assertEquals(listOf("[Holiday] Personal -1", "[Maybe] Personal · 30 min 1200", "[Call] Personal · 30 min 1260"), words(lines))
        assertEquals(listOf(false, false, true), lines.map { it.busy })
    }

    @Test fun `a day with habits says where they come from and what a plan set`() {
        val s = seen(date = wednesday, habits = listOf(habit(1, "Meditate", 20.0, at = 390), habit(2, "Digital sunset", null, at = 1290)))
        assertEquals(
            listOf("Meditate · 20 min, Every day 390", "Work 570-1110", "Kept free after work 1110-1140", "Digital sunset, Every day 1290", "Kept free before bed 1380-1410"),
            words(PlanLines.of(s, s.draft(), false, zone)),
        )
        val moved = s.draft().move("h:1", 420)
        assertEquals("~Meditate · 20 min, You put it here 420", words(PlanLines.of(s, moved, false, zone)).first())
        assertEquals(390, (PlanLines.of(s, moved, false, zone).first() as PlanLine.Draft).placed.was)
    }

    @Test fun `a meeting over a usual time offers another, never one that has passed`() {
        val s = seen(habits = listOf(habit(1, "Sunset", null, at = 1200)), events = listOf(event(1, "Call", 1140, 1230)))
        fun hit(s: DaySeen, settled: Set<Pair<String, Int>> = emptySet()) = (PlanLines.of(s, s.draft(), false, zone, settled = settled).first { it is PlanLine.There } as PlanLine.There).hit
        assertEquals(1230, hit(s)!!.start)
        assertNull(hit(s, setOf("h:1" to 1200)))
        val early = seen(habits = listOf(habit(1, "Sunset", null, at = 1130)), events = listOf(event(1, "Call", 1125, 1230)))
        assertEquals(1230, hit(early)!!.start)
        val unsure = seen(habits = listOf(habit(1, "Sunset", null, at = 1200)), read = CalendarRead(Access.ON, listOf(event(1, "Call", 1140, 1230)), missing = listOf("Work")))
        assertNull(hit(unsure)!!.start)
    }

    @Test fun `keeps starting later is offered until they answer or move it`() {
        val h = habit(1, "Read", 20.0, at = 1140)
        val past = (1L..6L).map { tuesday.minusDays(it) }
        val done = past.map { CompletionEntity(habitId = 1, day = millis(it), value = 20.0) }
        val sessions = past.map { EffortSessionEntity(habitId = 1, habitTitle = "Read", habitIcon = "", day = millis(it), startedAt = millis(it, 1275), endedAt = millis(it, 1295), minutes = 20.0) }
        val s = seen(date = wednesday, habits = listOf(h), done = done, sessions = sessions)
        fun late(kept: Set<String> = emptySet()) = PlanLines.of(s, s.draft(), false, zone, kept = kept).filterIsInstance<PlanLine.There>().single().late
        assertNotNull(late())
        assertNull(late(setOf("h:1")))
        assertTrue(PlanLines.of(s, s.draft().move("h:1", 1275), false, zone).none { it is PlanLine.There })
    }

    @Test fun `the bar has four times on it, on the half hour`() {
        assertEquals(PlanBar(1110, 1410, listOf(1110, 1200, 1290, 1410)), PlanBar.of(seen()))
        assertEquals(PlanBar(1110, 1410, listOf(1110, 1200, 1290, 1410)), PlanBar.of(seen(now = 1130)))
        assertEquals(PlanBar(360, 1410, listOf(360, 720, 1080, 1410)), PlanBar.of(seen(date = wednesday)))
        val late = PlanBar.of(seen(now = 1400))
        assertEquals(listOf(late.from, late.to), late.labels)
    }

    @Test fun `titles and names of days`() {
        assertEquals("Plan the rest of today", PlanWords.title(tuesday, tuesday))
        assertEquals("Plan Wednesday", PlanWords.title(wednesday, tuesday))
        assertEquals("Plan 6 January", PlanWords.title(LocalDate.of(2027, 1, 6), tuesday))
        assertEquals("THIS EVENING", PlanWords.label(tuesday, tuesday.atTime(18, 30)))
        assertEquals("TODAY", PlanWords.label(tuesday, tuesday.atTime(10, 0)))
        assertEquals("WEDNESDAY", PlanWords.label(wednesday, tuesday.atTime(21, 10)))
    }

    @Test fun `what isn't counted is said`() {
        assertNull(PlanWords.uncounted(CalendarRead(Access.ON)))
        assertEquals("Personal isn’t counted.", PlanWords.uncounted(CalendarRead(Access.ON, missing = listOf("Personal"))))
        assertEquals("Personal and Work aren’t counted.", PlanWords.uncounted(CalendarRead(Access.ON, missing = listOf("Personal", "Work"))))
        assertEquals("Your calendars aren’t counted.", PlanWords.uncounted(CalendarRead(Access.OFF)))
        assertEquals("Personal may be out of date.", PlanWords.uncounted(CalendarRead(Access.ON, blind = true, asleep = listOf(Asleep("k", "Personal", Sleep.OFF, true)))))
    }

    @Test fun `nothing to plan says only what is true`() {
        val empty = seen()
        assertEquals("Nothing is waiting for a time" to "No late tasks, nothing due this week and no habits left for today. Add something, or enjoy the evening.", PlanWords.nothing(empty.draft(), empty.now))
        val timed = seen(habits = listOf(habit(2, "Sunset", null, at = 1290)))
        assertEquals("Nothing is waiting for a time" to "No late tasks, nothing due this week, and every habit left for today has its time. Add something, or enjoy the evening.", PlanWords.nothing(timed.draft(), timed.now))
        val left = seen(tasks = listOf(task(2, "Pack", due = wednesday, minutes = 30)))
        assertEquals("Nothing is planned", PlanWords.nothing(left.draft().leave("t:2"), left.now).first)
    }

    @Test fun `what can be added is what isn't on the page`() {
        val s = seen(tasks = listOf(task(1, "Someday", due = null), task(2, "Pack", due = wednesday, minutes = 30), task(3, "Bank", due = wednesday, minutes = null)), habits = listOf(habit(1, "Water", null)))
        val d = s.draft()
        assertEquals(listOf("t:1", "h:1").toSet(), d.more.map { it.key }.toSet())
        assertEquals(setOf("t:1", "h:1", "t:2"), d.leave("t:2").more.map { it.key }.toSet())
        assertTrue(d.add("t:1").more.none { it.key == "t:1" })
    }
}
