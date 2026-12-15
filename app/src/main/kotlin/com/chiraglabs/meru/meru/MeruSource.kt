package com.chiraglabs.meru.meru

import android.content.Context
import androidx.compose.ui.graphics.toArgb
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.ui.habits.ANYTIME_NUDGE_MINUTE
import com.chiraglabs.meru.data.DayRows
import com.chiraglabs.meru.data.DayState
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.MOMENT_NUDGE_MINUTES
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.CountEventEntity
import com.chiraglabs.meru.data.EffortSessionEntity
import com.chiraglabs.meru.data.TaskRepeat
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.calculateDistributedTimes
import com.chiraglabs.meru.data.calculatePaceDoses
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.data.decodeDistributedReminders
import com.chiraglabs.meru.data.getHabitPaceStep
import com.chiraglabs.meru.data.pacedDoses
import com.chiraglabs.meru.notifications.NotifPrefs
import com.chiraglabs.meru.notifications.NotifWords
import com.chiraglabs.meru.timer.DailyGoalStore
import com.chiraglabs.meru.timer.TimerStateHolder
import com.chiraglabs.meru.ui.habits.DialKind
import com.chiraglabs.meru.ui.theme.HabitAccentPalette
import com.chiraglabs.meru.ui.habits.HabitGroups
import com.chiraglabs.meru.ui.habits.HabitPlanInfo
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * Reads the same day Today draws and turns it into Meru's inputs: the habits
 * Today would show, tasks due today, the overdue ones, last night's open
 * check-ins, moments, settings and the running timer.
 */
object MeruSource {

    /** The inputs, plus each habit's hue on a dark shade for the dark mala. */
    data class Loaded(
        val inputs: MeruInputs,
        val darkHues: Map<String, Int>,
        val habitIds: Map<String, Long>,
        val taskIds: Map<String, Long>,
        /** Each habit's icon name, for the bead's pill. */
        val icons: Map<String, String> = emptyMap(),
        /** 0.4: the app in front when it was read (Usage access), for watching you leave it. */
        val front: String? = null,
        /** Every live habit's plan and scores, by id: the Habits widget's last seven days. */
        val plans: Map<Long, com.chiraglabs.meru.ui.habits.HabitPlanInfo> = emptyMap(),
        /** Every live habit, by id. */
        val habits: Map<Long, HabitEntity> = emptyMap(),
    )

    private val COACH_DECIDED = setOf(com.chiraglabs.meru.data.DayState.KEPT, com.chiraglabs.meru.data.DayState.PART, com.chiraglabs.meru.data.DayState.MISSED)

    fun habitKey(id: Long) = "h:$id"
    fun taskKey(id: Long) = "t:$id"
    fun checkInKey(id: Long) = "ci:$id"
    fun idOf(key: String): Long? = key.substringAfter(':').toLongOrNull()

    suspend fun load(context: Context, now: Long = MeruClock.now(context)): Loaded {
        val repo = (context.applicationContext as MeruApp).repository
        val zone = ZoneId.systemDefault()
        val today = Schedule.startOfDayMillis(now)
        val date = Instant.ofEpochMilli(today).atZone(zone).toLocalDate()
        val tomorrow = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val yesterday = date.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val nowMinute = Instant.ofEpochMilli(now).atZone(zone).let { it.hour * 60 + it.minute }
        val is24 = android.text.format.DateFormat.is24HourFormat(context)

        val habits = repo.habits.first()
        val allHabits = repo.allHabits.first()
        val completions = repo.completions.first()
        val countEvents = repo.countEvents.first()
        val sessions = repo.effortSessions.first()
        val moments = repo.moments.first()
        val book = repo.planBook.first()
        val tasks = repo.tasks.first()
        val targets = DailyGoalStore(context).observeTargetsForDay(today).first()

        val rows = DayRows.build(today, habits, completions, countEvents, targets)
        val plans = HabitGroups.atMinute(
            HabitGroups.build(allHabits.filter { !it.deleted }, book, moments, completions, sessions, countEvents, today, now, zone),
            nowMinute,
        )

        val darkHues = HashMap<String, Int>()
        val icons = HashMap<String, String>()
        val habitIds = HashMap<String, Long>()
        val items = ArrayList<MeruItem>()
        for (row in rows) {
            val h = row.habit
            val info = plans[h.id] ?: continue
            if (!onTodaysPlan(h, info, row.doneToday)) continue
            val key = habitKey(h.id)
            habitIds[key] = h.id
            val start = info.start
            val kind = when {
                h.isAccumulating -> MeruKind.TOTAL
                h.trackingMode == TrackingMode.MINUTES.ordinal -> MeruKind.TIME
                h.trackingMode == TrackingMode.COUNT.ordinal -> MeruKind.COUNT
                else -> MeruKind.CHECK
            }
            val nudgeAt = when {
                start == null -> ANYTIME_NUDGE_MINUTE
                h.planKind == PlanKind.CLOCK.ordinal -> start
                else -> (start + MOMENT_NUDGE_MINUTES).coerceAtMost(24 * 60 - 1)
            }
            items += MeruItem(
                key = key,
                title = h.title,
                kind = kind,
                nudge = Nudge.of(h.nudge),
                nudgeAt = nudgeAt,
                windowStart = start,
                windowEnd = start?.let { it + h.windowMinutes },
                anchor = info.anchor?.let { (if (info.anchorBefore) "before " else "after ") + it }.orEmpty(),
                done = !h.isAccumulating && row.doneToday,
                amount = if (h.isAccumulating) info.todayAmount else row.todayEffort,
                target = row.effectiveTarget,
                unit = if (kind == MeruKind.TIME) "min" else (h.unitLabel ?: h.unit).trim(),
                step = getHabitPaceStep(h).toInt().coerceAtLeast(1),
                pace = paceOf(h),
                steps = row.steps.map { MeruStep(it.title, it.done) },
                after = h.afterHabitId?.takeIf { h.planKind == PlanKind.AFTER_HABIT.ordinal }?.let(::habitKey),
                hue = HabitAccentPalette.resolve(h.colorKey, h.id, darkTheme = false).main.toArgb(),
            )
            darkHues[key] = HabitAccentPalette.resolve(h.colorKey, h.id, darkTheme = true).main.toArgb()
            icons[key] = h.icon
        }

        // 0.4 decisions 5 and 6: habits you made your own stop blooming; the coach reads the last weeks.
        val prefs04 = MeruPrefs(context)
        var steppedBack = prefs04.steppedBack.first()
        val coachHabits = items.mapNotNull { it ->
            val id = habitIds[it.key] ?: return@mapNotNull null
            val h = habits.firstOrNull { x -> x.id == id } ?: return@mapNotNull null
            val info = plans[id] ?: return@mapNotNull null
            val past = info.score.days.filter { d -> d.day < today }
            CoachHabit(
                key = it.key,
                title = it.title,
                nudge = Nudge.of(h.nudge),
                strength = Math.round(info.score.strength * 100).toInt(),
                onPlan = past.filter { d -> d.state in COACH_DECIDED }.map { d -> d.onPlan },
                starts = past.mapNotNull { d ->
                    val w = d.window ?: return@mapNotNull null
                    val at = d.startedAt ?: return@mapNotNull null
                    CoachStart(book.minuteOf(at, d.day), w.startMinute, w.endMinute)
                },
                windowStart = it.windowStart,
            )
        }
        val back = MeruCoach.comesBack(coachHabits, steppedBack)
        if (back.isNotEmpty()) {
            steppedBack = steppedBack - back
            prefs04.setSteppedBack(steppedBack)
        }
        if (steppedBack.isNotEmpty()) items.replaceAll { if (it.key in steppedBack && it.nudge == Nudge.NORMAL) it.copy(nudge = Nudge.QUIET) else it }
        val coach = if (nowMinute < MeruEngine.NOON + 3 * 60) {
            val stepOn = prefs04.stepBackOn.first()
            val timesOn = prefs04.betterTimesOn.first()
            MeruCoach.changes(coachHabits, prefs04.level.first(), steppedBack, prefs04.coachNotBefore.first(), now)
                .filter { c -> (c is CoachChange.StepBack && stepOn) || (c is CoachChange.BetterTime && timesOn) }
        } else emptyList()

        val taskIds = HashMap<String, Long>()
        for (t in tasks) {
            val due = t.dueAt ?: continue
            if (due !in today until tomorrow) continue
            val key = taskKey(t.id)
            taskIds[key] = t.id
            items += MeruItem(
                key = key,
                title = t.title,
                kind = MeruKind.TASK,
                // The task's own reminder switch still decides until the Tasks screens are rebuilt (decision 8).
                nudge = if (!t.reminderEnabled) Nudge.QUIET else Nudge.of(t.nudge).coerceNormal(),
                nudgeAt = if (t.allDay) ANYTIME_NUDGE_MINUTE else minuteOf(due, zone),
                done = t.done,
                note = TaskRepeat.words(t).orEmpty(),
                allDay = t.allDay,
            )
        }

        val overdue = tasks.filter { !it.done && (it.dueAt ?: Long.MAX_VALUE) < today }
            .sortedBy { it.dueAt }
            .map { OverdueTask(taskKey(it.id), it.title, dueWords(it.dueAt!!, date, zone)) }
        overdue.forEach { taskIds[it.key] = idOf(it.key)!! }

        // 5 Nov: the card's Tasks page, every open task and today's done ones.
        val pageTasks = tasks.filter { t -> !t.done || (t.completedAt ?: t.updatedAt).let { it in today until tomorrow } }.map { t ->
            val d = t.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            val days = d?.let { java.time.temporal.ChronoUnit.DAYS.between(date, it).toInt() }
            MeruTask(
                key = taskKey(t.id),
                title = t.title,
                day = days,
                minute = t.dueAt?.takeIf { !t.allDay }?.let { minuteOf(it, zone) },
                dueWords = if (t.dueAt != null && days != null && (days < 0 || days >= 2)) laterWords(t.dueAt, days, date, zone) else "",
                note = TaskRepeat.words(t)?.replaceFirstChar { it.lowercase() }.orEmpty(),
                high = t.priority >= 2,
                done = t.done,
            )
        }

        val checkIns = unanswered(allHabits, completions, book, yesterday)
            .map { h ->
                // Day 01: "22:00 to 6:00 · logged for Monday".
                val w = book.windowFor(h, yesterday)
                CheckIn(checkInKey(h.id), h.title, w?.startMinute, w?.endMinute)
            }

        val sorted = moments.sortedBy { it.minuteOfDay }
        val wake = sorted.firstOrNull()?.minuteOfDay ?: (7 * 60)
        val bed = sorted.lastOrNull()?.minuteOfDay ?: (22 * 60 + 30)
        val notif = NotifPrefs(context)
        val prefs = MeruPrefs(context)

        // Slice 6: what you kept last, and when, on Meru's clock: the bead turns gold for it,
        // then the habit planned after it blooms (rules 19, Day 06). The dev app's clock may run ahead.
        val shift = now - System.currentTimeMillis()
        val kept = lastKept(items, habitIds, taskIds, completions, sessions, countEvents, tasks, today, now, shift)

        val timer = TimerStateHolder.state.value
        val finished = TimerStateHolder.finished.value?.takeIf { it.reachedGoal }
        val sunday = date.dayOfWeek == java.time.DayOfWeek.SUNDAY

        val inputs = MeruInputs(
            now = now,
            today = today,
            nowMinute = nowMinute,
            is24 = is24,
            level = prefs.level.first(),
            items = items,
            overdue = overdue,
            tasks = pageTasks,
            checkIns = checkIns,
            wakeMinute = wake,
            bedMinute = bed,
            quietOn = notif.quiet.first(),
            eveningMinute = notif.eveningMinute.first(),
            morningOn = prefs.morningOn.first(),
            eveningOn = prefs.eveningOn.first(),
            lookBackOn = prefs.lookBackOn.first(),
            isSunday = sunday,
            runningKey = timer?.habitId?.let(::habitKey),
            timesUp = finished?.let { TimesUp(habitKey(it.habitId), it.habitTitle, Math.round(it.seconds / 60.0).toInt().coerceAtLeast(1), it.endedAt, it.sessionId) },
            lookBack = if (sunday && nowMinute >= MeruEngine.LOOK_BACK_MINUTE - 60) lookBack(context, now, today, is24) else null,
            nightWords = nightWords(habits, tasks, book, if (nowMinute < wake) today else tomorrow, zone),
            tomorrowWords = tomorrowWords(habits, book, moments, tomorrow, is24, zone),
            freeSlotMinute = freeSlot(items, tasks, today, tomorrow, nowMinute, bed, zone),
            strength = plans.entries.associate { (id, p) -> habitKey(id) to p.strength },
            run = plans.entries.associate { (id, p) -> habitKey(id) to onPlanRun(p.score.days, today) },
            nextMidnight = tomorrow,
            bead = MeruBead.canShow(context),
            screenOn = MeruSignals.screenOn(context),
            away = MeruSignals.away(context),
            dnd = MeruSignals.dnd(context),
            weekday = date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()),
            yesterday = date.minusDays(1).dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()),
            runningPaused = timer?.paused == true,
            runningMinutes = timer?.let { t ->
                val done = t.elapsed(now)
                val limit = t.limitSeconds?.takeIf { it > 0 }?.let { it * 1000L }
                if (limit != null) Math.ceil((limit - done).coerceAtLeast(0L) / 60_000.0).toInt() else (done / 60_000L).toInt()
            } ?: 0,
            runningHasGoal = timer?.limitSeconds?.let { it > 0 } ?: true,
            runningSince = timer?.takeIf { !it.paused }?.let { it.startedAt + shift },
            kept = kept,
            coach = coach,
        )
        // 0.4: the pauses a bloom waits for, and the app in front (only with the bead, only with Usage access).
        val bead = inputs.bead
        val front = if (bead) MeruPauses.read(context, MeruPauses.tuckList(context, prefs.tuckApps.first())) else null
        val withPauses = inputs.copy(
            lastPauseAt = maxOf(MeruPauses.lastPauseAt, kept?.at ?: 0L),
            atRest = front?.atRest ?: true,
            tuckApp = front?.tuckApp ?: false,
        )
        return Loaded(withPauses, darkHues, habitIds, taskIds, icons, front?.pkg, plans = plans, habits = allHabits.filter { !it.deleted }.associateBy { it.id })
    }

    /**
     * The habit or task kept most recently today: when its last log came in
     * (a check-in, a timer session's end, the count that reached its goal, a
     * task ticked), and whether that was inside its window.
     */
    private fun lastKept(
        items: List<MeruItem>,
        habitIds: Map<String, Long>,
        taskIds: Map<String, Long>,
        completions: List<CompletionEntity>,
        sessions: List<EffortSessionEntity>,
        countEvents: List<CountEventEntity>,
        tasks: List<TaskEntity>,
        today: Long,
        now: Long,
        shift: Long,
    ): KeptMoment? {
        var best: KeptMoment? = null
        for (it in items) {
            if (!it.done) continue
            val loggedAt: Long = if (it.isTask) {
                val id = taskIds[it.key] ?: continue
                tasks.firstOrNull { t -> t.id == id }?.completedAt ?: continue
            } else {
                val id = habitIds[it.key] ?: continue
                listOfNotNull(
                    completions.filter { c -> c.habitId == id && c.day == today && !c.loggedLater }.maxOfOrNull { c -> c.createdAt },
                    sessions.filter { s -> s.habitId == id && s.day == today }.maxOfOrNull { s -> s.endedAt },
                    countEvents.filter { e -> e.habitId == id && e.day == today && e.amount > 0 }.maxOfOrNull { e -> e.createdAt },
                ).maxOrNull() ?: continue
            }
            val at = loggedAt + shift
            // Kept after Meru's now can only be the dev app's clock walked back: not the last thing you did.
            if (at < today || at > now || (best != null && at <= best.at)) continue
            val minute = ((at - today) / 60_000L).toInt()
            val onPlan = it.windowStart?.let { s -> minute in s..(it.windowEnd ?: s) } ?: true
            best = KeptMoment(it.key, at, onPlan)
        }
        return best
    }

    /** Today's rule: planned today, not resting, and a weekly habit whose week is met rests until Monday. */
    private fun onTodaysPlan(h: HabitEntity, info: HabitPlanInfo, done: Boolean): Boolean {
        if (h.isAccumulating) return true
        val state = info.today
        if (state == null || state == DayState.UNPLANNED || state == DayState.SKIPPED) return false
        val weekly = h.frequencyMode == FrequencyMode.WEEKLY.ordinal || h.frequencyMode == FrequencyMode.MONTHLY.ordinal
        return !(weekly && info.dial == DialKind.REST && !done)
    }

    private fun Nudge.coerceNormal(): Nudge = if (this == Nudge.FIRM) Nudge.NORMAL else this

    /** Doses through the day for a paced count, or minutes spread over the day for a paced time habit. */
    private fun paceOf(h: HabitEntity): List<Pair<Int, Double>> {
        if (h.trackingMode == TrackingMode.COUNT.ordinal) return pacedDoses(h).map { (m, n) -> m to n.toDouble() }
        if (h.trackingMode != TrackingMode.MINUTES.ordinal) return emptyList()
        val config = decodeDistributedReminders(h.distributedReminderJson) ?: return emptyList()
        if (!config.enabled) return emptyList()
        val target = h.target.toInt()
        val times = config.customTimes.distinct().sorted().ifEmpty {
            calculateDistributedTimes(config.startMinutes, config.endMinutes, target, config.intervalMinutes)
        }
        if (times.size <= 1) return emptyList()
        return times.zip(calculatePaceDoses(target, times.size)).map { (m, n) -> m to n.toDouble() }
    }

    private fun minuteOf(ms: Long, zone: ZoneId) = Instant.ofEpochMilli(ms).atZone(zone).let { it.hour * 60 + it.minute }

    /** "Fri" within the last week, "12 Oct" before that. */
    private fun dueWords(due: Long, today: LocalDate, zone: ZoneId): String {
        val d = Instant.ofEpochMilli(due).atZone(zone).toLocalDate()
        return if (d.isAfter(today.minusDays(7))) d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
        else "${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())}"
    }

    /** The Tasks page's time column: overdue as [dueWords]; upcoming "Thu" within the week, "12 Nov" after. */
    private fun laterWords(due: Long, days: Int, today: LocalDate, zone: ZoneId): String {
        if (days < 0) return dueWords(due, today, zone)
        val d = Instant.ofEpochMilli(due).atZone(zone).toLocalDate()
        return if (days < 7) d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
        else "${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())}"
    }

    /** Yesterday's check habits planned for the day and left unanswered (as the morning check-in). */
    private fun unanswered(habits: List<HabitEntity>, completions: List<com.chiraglabs.meru.data.CompletionEntity>, book: PlanBook, yesterday: Long): List<HabitEntity> =
        habits.filter { h ->
            !h.deleted && h.pausedAt == null &&
                h.trackingMode == TrackingMode.DONE.ordinal &&
                h.frequencyMode in setOf(FrequencyMode.DAILY.ordinal, FrequencyMode.WEEKDAYS.ordinal, FrequencyMode.INTERVAL.ordinal) &&
                Schedule.startOfDayMillis(h.createdAt) <= yesterday &&
                Schedule.isScheduledOn(h, yesterday) &&
                !book.isRestDay(h.id, yesterday) &&
                completions.none { it.habitId == h.id && it.day == yesterday && it.value > 0 }
        }

    /** Night: "Wednesday · 8 planned". */
    private fun nightWords(habits: List<HabitEntity>, tasks: List<TaskEntity>, book: PlanBook, day: Long, zone: ZoneId): String {
        val next = Instant.ofEpochMilli(day).atZone(zone).plusDays(1).toInstant().toEpochMilli()
        val n = habits.count { !it.isAccumulating && Schedule.isScheduledOn(it, day) && !book.isRestDay(it.id, day) } +
            tasks.count { t -> !t.done && t.dueAt?.let { it in day until next } == true }
        val name = Instant.ofEpochMilli(day).atZone(zone).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
        return "$name · $n planned"
    }

    /** All kept: "Wednesday starts with Meditate after coffee, 6:30". */
    private fun tomorrowWords(habits: List<HabitEntity>, book: PlanBook, moments: List<MomentEntity>, tomorrow: Long, is24: Boolean, zone: ZoneId): String {
        val name = Instant.ofEpochMilli(tomorrow).atZone(zone).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
        val first = habits.filter { Schedule.isScheduledOn(it, tomorrow) && !book.isRestDay(it.id, tomorrow) }
            .mapNotNull { h -> book.windowFor(h, tomorrow)?.let { h to it.startMinute } }
            .minByOrNull { it.second } ?: return ""
        val (h, start) = first
        val moment = moments.firstOrNull { it.id == h.momentId }?.takeIf { h.planKind == PlanKind.MOMENT.ordinal }
        val anchor = moment?.let { " " + (if ((h.planMinute ?: 0) < 0) "before " else "after ") + it.name.lowercase() }.orEmpty()
        return "$name starts with ${h.title}$anchor, ${meruClock(start, is24)}"
    }

    /** The next free half hour today: a :00 or :30 at least 30 min out, clear of habit windows and timed tasks. */
    private fun freeSlot(items: List<MeruItem>, tasks: List<TaskEntity>, today: Long, tomorrow: Long, nowMinute: Int, bed: Int, zone: ZoneId): Int? {
        val busy = items.filter { !it.done && it.windowStart != null && it.windowEnd != null }.map { it.windowStart!! until it.windowEnd!! } +
            tasks.filter { t -> !t.done && !t.allDay && t.dueAt?.let { it in today until tomorrow } == true }.map { t ->
                val m = minuteOf(t.dueAt!!, zone)
                m until m + (t.durationMinutes ?: 30)
            }
        var slot = ((nowMinute + 30 + 29) / 30) * 30
        val last = if (bed > nowMinute) bed - 30 else 24 * 60 - 30
        while (slot <= last) {
            val r = slot until slot + 30
            if (busy.none { b -> b.first < r.last + 1 && r.first < b.last + 1 }) return slot
            slot += 30
        }
        return null
    }

    private suspend fun lookBack(context: Context, now: Long, today: Long, is24: Boolean): LookBack? = runCatching {
        val repo = (context.applicationContext as MeruApp).repository
        val nextWeek = com.chiraglabs.meru.data.weekStartMillis(now + 2L * 24 * 60 * 60 * 1000)
        val built = com.chiraglabs.meru.ui.effort.EffortModel.build(
            habits = repo.allHabits.first(),
            book = repo.planBook.first(),
            completions = repo.completions.first(),
            sessions = repo.effortSessions.first(),
            moments = repo.moments.first(),
            today = today,
            nowMillis = now,
            span = com.chiraglabs.meru.ui.effort.EffortSpan.WEEK,
            focusThis = "",
            focusLast = "",
            focusNext = "",
            is24 = is24,
            countEvents = repo.countEvents.first(),
        )
        val drift = built.drift
        val words = NotifWords.lookBack(
            onPlanPercent = built.onPlan.percent,
            drifted = drift?.habit?.title,
            late = drift != null && drift.moveMinute > drift.planStart,
            focusSet = repo.weeklyFocusFor(nextWeek).first().isNotBlank(),
        )
        LookBack(words.title, words.body)
    }.getOrNull()
}
