package com.chiraglabs.meru.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.chiraglabs.meru.MainActivity
import com.chiraglabs.meru.R
import com.chiraglabs.meru.calendar.News
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.CountEventSource
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.calculateDistributedTimes
import com.chiraglabs.meru.data.calculatePaceDoses
import com.chiraglabs.meru.data.decodeDistributedReminders
import com.chiraglabs.meru.data.decodeSteps
import com.chiraglabs.meru.data.pacedDoses
import com.chiraglabs.meru.timer.SessionTimerService
import com.chiraglabs.meru.ui.habits.singularUnit
import com.chiraglabs.meru.widget.CalendarWidget
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

/**
 * Posts every habit, check-in and task card, and handles their actions
 * (NotifShade / NotifLock / NotifCatalog boards, revised on the
 * Notifications review board). Each card is re-checked against the
 * database when it posts, so a kept, paused or resting habit stays silent.
 * After an action the same card updates in place with Undo.
 */
object HabitNotifier {

    const val UNDO_MS = 10_000L
    const val SNOOZE_MINUTES = 15
    const val MORNING_ID = 1_900_000_001
    const val DIGEST_ID = 1_900_000_002
    const val EVENING_ID = 1_900_000_003
    const val LOOK_BACK_ID = 1_900_000_004
    const val BACKUP_ID = 1_900_000_005
    private const val TEST_ID = 99_001

    /** Cards showing Undo, by id, until when: the rescheduler leaves these alone. */
    private val undoUntil = java.util.concurrent.ConcurrentHashMap<Int, Long>()

    fun showingUndo(id: Int, now: Long = System.currentTimeMillis()): Boolean = (undoUntil[id] ?: 0L) > now
    private const val SAFFRON = 0xFFE8891A.toInt()

    // Actions (QuickLogReceiver forwards to [handle]).
    const val ACT_DONE = "com.chiraglabs.meru.n.DONE"
    const val ACT_LOG_TIME = "com.chiraglabs.meru.n.LOG_TIME"
    const val ACT_COUNT = "com.chiraglabs.meru.n.COUNT"
    const val ACT_START = "com.chiraglabs.meru.n.START"
    const val ACT_SNOOZE = "com.chiraglabs.meru.n.SNOOZE"
    const val ACT_UNDO = "com.chiraglabs.meru.n.UNDO"
    const val ACT_CHECKIN_YES = "com.chiraglabs.meru.n.CHECKIN_YES"
    const val ACT_CHECKIN_NO = "com.chiraglabs.meru.n.CHECKIN_NO"
    const val ACT_TASK_DONE = "com.chiraglabs.meru.n.TASK_DONE"
    const val ACT_TASK_MOVE = "com.chiraglabs.meru.n.TASK_MOVE"

    private const val X_HABIT = "habit"
    private const val X_HABITS = "habits"
    private const val X_STEP = "step"
    private const val X_DIST = "dist"
    private const val X_AMOUNT = "amount"
    private const val X_NOTIF = "notif"
    private const val X_UNDO = "undo"
    private const val X_DAY = "day"
    private const val X_TASKS = "tasks"
    private const val X_TOMORROW = "tomorrow"
    private const val X_OLD_DUE = "oldDue"
    private const val X_OLD_ALLDAY = "oldAllDay"
    private const val X_OLD_DUES = "oldDues"
    private const val X_OLD_ALLDAYS = "oldAllDays"

    private enum class Undo { CHECK, STEP, COUNT, TOTAL, TIME, CHECKIN, TASK_DONE, TASK_MOVE }

    // ── Facts for one post ───────────────────────────────────────────────

    private class Day(
        val db: AppDatabase,
        val repo: Repository,
        val habits: List<HabitEntity>,
        val moments: List<MomentEntity>,
        val book: PlanBook,
        val completions: List<CompletionEntity>,
        val today: Long,
        val nowMinute: Int,
        val is24: Boolean,
    ) {
        fun doneToday(id: Long): Double = completions.filter { it.habitId == id && it.day == today }.sumOf { it.value }
        /** The window's end while it's still ahead; once it has passed, a nudge just says "today". */
        fun windowEnd(h: HabitEntity): Int? = book.windowFor(h, today)?.endMinute?.takeIf { it >= nowMinute }
        fun onPlanNow(h: HabitEntity): Boolean {
            val w = book.windowFor(h, today) ?: return true
            return nowMinute in w.startMinute..(w.endMinute)
        }
    }

    private suspend fun load(context: Context): Day {
        val db = AppDatabase.get(context)
        val repo = Repository(db)
        val now = System.currentTimeMillis()
        return Day(
            db = db,
            repo = repo,
            habits = db.habitDao().observeAllIncludingDeleted().first(),
            moments = repo.moments.first(),
            book = repo.planBook.first(),
            completions = db.habitDao().observeAllCompletions().first(),
            today = Schedule.startOfDayMillis(now),
            nowMinute = LocalTime.now().let { it.hour * 60 + it.minute },
            is24 = android.text.format.DateFormat.is24HourFormat(context),
        )
    }

    fun anchorOf(h: HabitEntity, moments: List<MomentEntity>, habits: List<HabitEntity>): Anchor? = when (h.planKind) {
        PlanKind.MOMENT.ordinal -> moments.firstOrNull { it.id == h.momentId }?.let {
            if ((h.planMinute ?: 0) < 0) Anchor.Before(it.name) else Anchor.After(it.name)
        }
        PlanKind.AFTER_HABIT.ordinal -> habits.firstOrNull { it.id == h.afterHabitId }?.let { Anchor.After(it.title) }
        else -> null
    }

    /** Your day's first and last moments bound the night (Waking up, Bedtime). */
    suspend fun quietNow(context: Context, moments: List<MomentEntity>, minute: Int): Boolean {
        if (!NotifPrefs(context).isQuiet()) return false
        val sorted = moments.sortedBy { it.minuteOfDay }
        if (sorted.size < 2) return false
        return ReminderPolicy.inQuiet(minute, sorted.first().minuteOfDay, sorted.last().minuteOfDay)
    }

    /** The minute the night ends, for things held back until morning. */
    fun wakeMinute(moments: List<MomentEntity>): Int = moments.minOfOrNull { it.minuteOfDay } ?: (7 * 60)

    // ── Habit nudges ─────────────────────────────────────────────────────

    /**
     * A habit's nudge. [snoozed] drops "In 15 min" (snooze works once);
     * [silent] reposts without sound (after Undo); [catchUp] marks a nudge
     * posted late because the app wasn't alive at its time.
     */
    suspend fun nudge(
        context: Context,
        habitId: Long,
        stepIndex: Int?,
        distributedIndex: Int?,
        snoozed: Boolean = false,
        silent: Boolean = false,
        catchUp: Boolean = false,
    ) {
        val d = load(context)
        val h = d.habits.firstOrNull { it.id == habitId } ?: return
        if (!ReminderPolicy.shouldPostAtFireTime(h, d.completions, d.today, stepIndex)) return
        if (d.book.isRestDay(h.id, d.today)) return
        val kind = when {
            stepIndex != null -> NotifKind.STEP
            distributedIndex != null -> NotifKind.PACING
            else -> NotifKind.HABIT
        }
        if (!NotifPrefs(context).isOn(kind)) return
        val quiet = quietNow(context, d.moments, d.nowMinute)
        if (quiet && (kind != NotifKind.HABIT || catchUp)) return
        val done = d.doneToday(h.id)
        // A paced count nudges only when behind its pace.
        val doses = pacedDoses(h)
        if (!silent && distributedIndex != null && doses.isNotEmpty()) {
            val due = doses.take(distributedIndex + 1).sumOf { it.second }
            if (done >= due) return
        }
        val id = NotificationScheduler.habitNotificationId(h.id, stepIndex, distributedIndex)
        // Planned again for later today: over the card from before, this one would come without a sound.
        if (kind == NotifKind.HABIT && !catchUp && !silent && d.book.overrideFor(h.id, d.today) != null) NotificationManagerCompat.from(context).cancel(id)
        val card = nudgeCard(context, d, h, id, stepIndex, distributedIndex, done, snoozed, justLogged = false)
        post(context, kind, id, card, silent = silent || quiet)
    }

    private class Card(
        val words: CardWords,
        val actions: List<Pair<String, PendingIntent>>,
        val progress: Pair<Int, Int>? = null,
        val sub: String? = null,
        val content: PendingIntent? = null,
        val timeoutMs: Long? = null,
        /** Someone else's words: hidden on a locked phone that hides private things, and never in a log. */
        val personal: Boolean = false,
    )

    private fun unitOf(h: HabitEntity): String = (if (h.isAccumulating) h.unitLabel ?: h.unit else h.unit).trim()

    private fun plusLabel(n: Int, unit: String): String = when {
        unit.isEmpty() || unit == "times" -> "+$n"
        n == 1 -> "+1 ${singularUnit(unit) ?: unit}"
        else -> "+$n"
    }

    private fun nudgeCard(
        context: Context,
        d: Day,
        h: HabitEntity,
        id: Int,
        stepIndex: Int?,
        distributedIndex: Int?,
        done: Double,
        snoozed: Boolean,
        justLogged: Boolean,
        lastAmount: Double = 0.0,
    ): Card {
        // Moved for one day, it no longer comes after anything.
        val anchor = if (d.book.overrideFor(h.id, d.today) != null) null else anchorOf(h, d.moments, d.habits)
        val base = Intent().putExtra(X_HABIT, h.id).putExtra(X_NOTIF, id)
            .putExtra(X_STEP, stepIndex ?: -1).putExtra(X_DIST, distributedIndex ?: -1)
        fun act(action: String, label: String, extra: Intent.() -> Unit = {}) =
            label to broadcast(context, action, id, label, Intent(base).apply(extra))
        val snooze = if (snoozed) emptyList() else listOf(act(ACT_SNOOZE, "In $SNOOZE_MINUTES min"))
        val open = openHabit(context, h, id)

        if (stepIndex != null) {
            val steps = decodeSteps(h.stepsJson, forDay = d.today)
            val step = steps.getOrNull(stepIndex)
            return Card(
                NotifWords.step(h.title, stepIndex, steps.size, step?.title ?: ""),
                listOf(act(ACT_DONE, "Done")),
                content = open,
            )
        }
        when (h.trackingMode) {
            TrackingMode.MINUTES.ordinal -> {
                val config = decodeDistributedReminders(h.distributedReminderJson)
                if (distributedIndex != null && config != null && config.enabled) {
                    val times = config.customTimes.distinct().sorted().ifEmpty {
                        calculateDistributedTimes(config.startMinutes, config.endMinutes, h.target.toInt(), config.intervalMinutes)
                    }
                    val share = calculatePaceDoses(h.target.toInt(), times.size).getOrElse(distributedIndex) { 10 }.coerceAtLeast(1)
                    return Card(
                        NotifWords.pacedTime(h.title, share, done, h.target),
                        listOf(
                            act(ACT_START, "Start ${share}m") { putExtra(X_AMOUNT, share.toDouble()) },
                            act(ACT_LOG_TIME, "Log ${share}m") { putExtra(X_AMOUNT, share.toDouble()) },
                        ),
                        progress = h.target.toInt() to done.toInt(),
                        sub = "Pacing",
                        content = open,
                    )
                }
                val minutes = ceil(h.target - done).toInt().coerceAtLeast(1)
                return Card(
                    NotifWords.timeNudge(h.title, anchor, minutes, d.windowEnd(h), d.is24),
                    listOf(act(ACT_START, "Start ${minutes}m") { putExtra(X_AMOUNT, minutes.toDouble()) }) +
                        snooze +
                        act(ACT_LOG_TIME, "Log ${minutes}m") { putExtra(X_AMOUNT, minutes.toDouble()) },
                    content = open,
                )
            }
            TrackingMode.COUNT.ordinal -> {
                val unit = unitOf(h)
                if (h.isAccumulating) {
                    val words = if (justLogged) {
                        CardWords("${h.title} · +${Schedule.formatAmount(lastAmount)} logged", "${Schedule.formatAmount(done)} ${unit.ifEmpty { "so far" }} today")
                    } else {
                        CardWords(NotifWords.nudgeTitle(h.title, anchor), "${Schedule.formatAmount(done)} ${unit.ifEmpty { "logged" }} so far today")
                    }
                    val acts = if (justLogged) {
                        listOf(act(ACT_UNDO, "Undo") { putExtra(X_UNDO, Undo.TOTAL.name); putExtra(X_AMOUNT, lastAmount) })
                    } else {
                        listOf(act(ACT_COUNT, plusLabel(1, unit)) { putExtra(X_AMOUNT, 1.0) }) + snooze
                    }
                    return Card(words, acts, content = open, timeoutMs = if (justLogged) UNDO_MS else null)
                }
                val doses = pacedDoses(h)
                val next = doses.firstOrNull { it.first > d.nowMinute }
                val dueByNow = doses.filter { it.first <= d.nowMinute }.sumOf { it.second }.toDouble()
                val words = NotifWords.countCard(
                    h.title, done, h.target, next?.second, next?.first, (dueByNow - done).coerceAtLeast(0.0),
                    d.windowEnd(h), justLogged, d.is24,
                )
                val met = done >= h.target
                val undo = if (justLogged) listOf(act(ACT_UNDO, "Undo") { putExtra(X_UNDO, Undo.COUNT.name); putExtra(X_AMOUNT, lastAmount) }) else emptyList()
                val left = h.target - done
                val plus = if (met) emptyList() else buildList {
                    add(act(ACT_COUNT, plusLabel(1, unit)) { putExtra(X_AMOUNT, 1.0) })
                    if (left >= 2) add(act(ACT_COUNT, "+2") { putExtra(X_AMOUNT, 2.0) })
                }
                val acts = (plus + undo + if (justLogged || doses.isNotEmpty()) emptyList() else snooze).take(3)
                return Card(
                    words, acts,
                    progress = h.target.toInt().coerceAtLeast(1) to done.toInt().coerceAtMost(h.target.toInt()),
                    sub = if (doses.isNotEmpty()) "Pacing" else null,
                    content = open,
                    timeoutMs = if (met) UNDO_MS else null,
                )
            }
            else -> return Card(
                NotifWords.checkNudge(h.title, anchor, h.why, d.windowEnd(h), d.is24),
                listOf(act(ACT_DONE, "Done")) + snooze,
                content = open,
            )
        }
    }

    /** Settings' "Send a test reminder": the nudge of the first habit still open today, sent now. */
    suspend fun test(context: Context) {
        val d = load(context)
        val h = d.habits.firstOrNull {
            !it.deleted && it.pausedAt == null && !d.book.isRestDay(it.id, d.today) &&
                ReminderPolicy.shouldPostAtFireTime(it, d.completions, d.today)
        }
        if (h == null) {
            post(context, NotifKind.HABIT, TEST_ID, Card(CardWords("Reminders work", "This is how a nudge arrives."), emptyList()), silent = false)
            return
        }
        val id = NotificationScheduler.habitNotificationId(h.id, null, null)
        post(context, NotifKind.HABIT, id, nudgeCard(context, d, h, id, null, null, d.doneToday(h.id), snoozed = false, justLogged = false), silent = false)
    }

    // ── Morning check-in ─────────────────────────────────────────────────

    /** Yesterday's check habits planned for the day and left unanswered. */
    private fun unanswered(d: Day, yesterday: Long): List<HabitEntity> = d.habits.filter { h ->
        !h.deleted && h.pausedAt == null &&
            h.trackingMode == TrackingMode.DONE.ordinal &&
            h.frequencyMode in setOf(FrequencyMode.DAILY.ordinal, FrequencyMode.WEEKDAYS.ordinal, FrequencyMode.INTERVAL.ordinal) &&
            Schedule.startOfDayMillis(h.createdAt) <= yesterday &&
            Schedule.isScheduledOn(h, yesterday) &&
            !d.book.isRestDay(h.id, yesterday) &&
            d.completions.none { it.habitId == h.id && it.day == yesterday && it.value > 0 }
    }

    private fun yesterdayOf(today: Long): Long {
        val zone = ZoneId.systemDefault()
        return Instant.ofEpochMilli(today).atZone(zone).toLocalDate().minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    suspend fun morningCheckIn(context: Context, silent: Boolean = false) {
        if (!NotifPrefs(context).isOn(NotifKind.MORNING)) return
        val d = load(context)
        val yesterday = yesterdayOf(d.today)
        val open = unanswered(d, yesterday)
        if (open.isEmpty()) {
            NotificationManagerCompat.from(context).cancel(MORNING_ID)
            return
        }
        val ids = open.map { it.id }.toLongArray()
        val base = Intent().putExtra(X_HABITS, ids).putExtra(X_DAY, yesterday).putExtra(X_NOTIF, MORNING_ID)
        val yes = broadcast(context, ACT_CHECKIN_YES, MORNING_ID, "yes", Intent(base))
        val actions = if (open.size == 1) {
            listOf("Yes, kept it" to yes, "No" to broadcast(context, ACT_CHECKIN_NO, MORNING_ID, "no", Intent(base)))
        } else {
            listOf("All kept" to yes, "Go through" to openBackfill(context, yesterday))
        }
        post(
            context, NotifKind.MORNING, MORNING_ID,
            Card(NotifWords.checkIn(open.map { it.title }), actions, sub = "Check-in", content = openBackfill(context, yesterday)),
            silent = silent,
        )
    }

    // ── Evening plan ─────────────────────────────────────────────────────

    /** What the evening card opens: Meru, asked to plan [day], or Calendar on it while voice isn't set up. */
    internal fun eveningOpens(context: Context, day: java.time.LocalDate, voice: Boolean): Intent =
        if (voice) com.chiraglabs.meru.VoiceEntry.plan(context, day)
        else Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_TAB, "calendar")
            .putExtra(MainActivity.EXTRA_CALENDAR_DAY, day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())

    /** At the evening time: one card about tomorrow. */
    suspend fun eveningPlan(context: Context) {
        if (!NotifPrefs(context).isOn(NotifKind.EVENING_PLAN)) return
        val zone = ZoneId.systemDefault()
        val tomorrow = java.time.LocalDate.now(zone).plusDays(1)
        val weekday = tomorrow.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())
        val voice = com.chiraglabs.meru.live.Voice.isSetUp(context)
        val open = PendingIntent.getActivity(context, EVENING_ID, eveningOpens(context, tomorrow, voice), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val d = load(context)
        post(
            context, NotifKind.EVENING_PLAN, EVENING_ID,
            Card(NotifWords.eveningPlan(weekday, voice), listOf((if (voice) "Plan" else "Open") to open), sub = "Planning", content = open),
            silent = quietNow(context, d.moments, d.nowMinute),
        )
    }

    // ── Backup ───────────────────────────────────────────────────────────

    /** Two nightly backups in a row didn't save: Fix opens Settings › Backup. */
    suspend fun backupFailed(context: Context) {
        if (!NotifPrefs(context).isOn(NotifKind.BACKUP)) return
        val open = PendingIntent.getActivity(
            context, BACKUP_ID,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_TAB, "settings/backup"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val d = load(context)
        post(context, NotifKind.BACKUP, BACKUP_ID, Card(NotifWords.backupFailed(), listOf("Fix" to open), sub = "Backup", content = open), silent = quietNow(context, d.moments, d.nowMinute))
    }

    // ── Sunday look-back ─────────────────────────────────────────────────

    /** Sunday at 6 pm: how the week went on plan, opening Effort. */
    suspend fun lookBack(context: Context) {
        if (!NotifPrefs(context).isOn(NotifKind.LOOK_BACK)) return
        val repo = (context.applicationContext as com.chiraglabs.meru.MeruApp).repository
        val now = System.currentTimeMillis()
        val today = com.chiraglabs.meru.data.Schedule.startOfDayMillis(now)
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
            is24 = android.text.format.DateFormat.is24HourFormat(context),
            countEvents = repo.countEvents.first(),
        )
        val drift = built.drift
        val words = NotifWords.lookBack(
            onPlanPercent = built.onPlan.percent,
            drifted = drift?.habit?.title,
            late = drift != null && drift.moveMinute > drift.planStart,
            focusSet = repo.weeklyFocusFor(nextWeek).first().isNotBlank(),
        )
        val open = PendingIntent.getActivity(
            context, LOOK_BACK_ID,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_TAB, "effort"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val d = load(context)
        post(
            context, NotifKind.LOOK_BACK, LOOK_BACK_ID,
            Card(words, listOf("Look back" to open), sub = "Planning", content = open),
            silent = quietNow(context, d.moments, d.nowMinute),
        )
    }

    // ── Tasks ────────────────────────────────────────────────────────────

    /** For when it's due, or for the time it's [planned] at. */
    suspend fun taskDue(context: Context, task: TaskEntity, planned: Boolean = false, catchUp: Boolean = false) {
        if (!NotifPrefs(context).isOn(NotifKind.TASK_DUE)) return
        val id = NotificationScheduler.taskNotificationId(task.id)
        val base = Intent().putExtra(X_TASKS, longArrayOf(task.id)).putExtra(X_NOTIF, id)
        val d = load(context)
        // One card a task: over the one for its other time, this one would come without a sound.
        if (!catchUp) NotificationManagerCompat.from(context).cancel(id)
        post(
            context, NotifKind.TASK_DUE, id,
            Card(
                if (planned) NotifWords.taskPlanned(task.title, task.notes) else NotifWords.taskDue(task.title, task.notes),
                // "Tomorrow" moves the due date, which a planned time never does.
                listOfNotNull(
                    "Done" to broadcast(context, ACT_TASK_DONE, id, "done", Intent(base)),
                    ("Tomorrow" to broadcast(context, ACT_TASK_MOVE, id, "tomorrow", Intent(base).putExtra(X_TOMORROW, true))).takeIf { !planned },
                ),
                sub = "Tasks",
                content = openTasks(context, id),
            ),
            silent = quietNow(context, d.moments, d.nowMinute),
        )
    }

    /** Meru's own reminder for an event in [calendar] that it can only see. */
    suspend fun event(context: Context, eventId: Long, calendar: String, news: News) {
        if (!NotifPrefs(context).isOn(NotifKind.TASK_DUE)) return
        val id = NotificationScheduler.eventNotificationId(eventId)
        val start = when (news) { is News.Starts -> news.start; is News.Started -> news.start; is News.Gone -> news.start }
        val open = PendingIntent.getActivity(
            context, id, CalendarWidget.dayIntent(context, Schedule.startOfDayMillis(start)), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val d = load(context)
        // Last week's may still be there for a weekly event: over it, this one would come without a sound.
        NotificationManagerCompat.from(context).cancel(id)
        post(
            context, NotifKind.TASK_DUE, id,
            Card(NotifWords.event(news, calendar, System.currentTimeMillis(), android.text.format.DateFormat.is24HourFormat(context), ZoneId.systemDefault()), emptyList(), content = open, personal = true),
            silent = quietNow(context, d.moments, d.nowMinute),
        )
    }

    /** One card for everything overdue from before today. */
    suspend fun overdueDigest(context: Context, tasks: List<TaskEntity>) {
        if (!NotifPrefs(context).isOn(NotifKind.OVERDUE)) return
        if (tasks.isEmpty()) {
            NotificationManagerCompat.from(context).cancel(DIGEST_ID)
            return
        }
        val ids = tasks.map { it.id }.toLongArray()
        val base = Intent().putExtra(X_TASKS, ids).putExtra(X_NOTIF, DIGEST_ID)
        val first = tasks.first()
        val due = first.dueAt?.let {
            val date = Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate()
            if (date == LocalDate.now().minusDays(1)) "yesterday"
            else date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())
        } ?: "earlier"
        val actions = if (tasks.size == 1) {
            listOf(
                "Done" to broadcast(context, ACT_TASK_DONE, DIGEST_ID, "done", Intent(base)),
                "Today" to broadcast(context, ACT_TASK_MOVE, DIGEST_ID, "today", Intent(base)),
                "Pick a day" to openTasks(context, DIGEST_ID),
            )
        } else {
            listOf(
                "All to today" to broadcast(context, ACT_TASK_MOVE, DIGEST_ID, "today", Intent(base)),
                "Open Tasks" to openTasks(context, DIGEST_ID),
            )
        }
        post(
            context, NotifKind.OVERDUE, DIGEST_ID,
            Card(NotifWords.overdue(tasks.map { it.title }, first.notes, due), actions, sub = "Tasks", content = openTasks(context, DIGEST_ID)),
            silent = false,
        )
    }

    // ── Actions ──────────────────────────────────────────────────────────

    suspend fun handle(context: Context, intent: Intent) {
        if (com.chiraglabs.meru.BuildConfig.DEBUG) android.util.Log.d("MeruNotif", "action ${intent.action} notif=${intent.getIntExtra(X_NOTIF, -1)}")
        val d = load(context)
        val notifId = intent.getIntExtra(X_NOTIF, -1)
        val nm = NotificationManagerCompat.from(context)
        val step = intent.getIntExtra(X_STEP, -1).takeIf { it >= 0 }
        val dist = intent.getIntExtra(X_DIST, -1).takeIf { it >= 0 }
        val amount = intent.getDoubleExtra(X_AMOUNT, 1.0)
        val habit = intent.getLongExtra(X_HABIT, -1L).takeIf { it > 0 }?.let { id -> d.habits.firstOrNull { it.id == id } }
        val kind = when { step != null -> NotifKind.STEP; dist != null -> NotifKind.PACING; else -> NotifKind.HABIT }

        fun undoAct(type: Undo, extra: Intent.() -> Unit = {}): Pair<String, PendingIntent> {
            val i = Intent(intent).setComponent(null).setData(null).apply { putExtra(X_UNDO, type.name); extra() }
            return "Undo" to broadcast(context, ACT_UNDO, notifId, "undo", i)
        }

        when (intent.action) {
            ACT_DONE -> {
                val h = habit ?: return
                if (step != null) {
                    d.repo.completeStep(h, step, d.today)
                    val after = d.db.habitDao().getById(h.id) ?: h
                    val steps = decodeSteps(after.stepsJson, forDay = d.today)
                    val all = steps.isNotEmpty() && steps.all { it.done || !it.appliesOn(d.today) }
                    post(context, kind, notifId, Card(NotifWords.stepDone(h.title, steps.getOrNull(step)?.title ?: "", all), listOf(undoAct(Undo.STEP)), timeoutMs = UNDO_MS), silent = true)
                } else {
                    d.repo.completeCheckIn(h, d.today)
                    post(context, kind, notifId, Card(NotifWords.kept(h.title, d.onPlanNow(h)), listOf(undoAct(Undo.CHECK)), timeoutMs = UNDO_MS), silent = true)
                }
                QuickHaptics.tick(context)
            }
            ACT_LOG_TIME -> {
                val h = habit ?: return
                d.repo.addEffort(h, d.today, amount, source = CountEventSource.NOTIFICATION)
                post(context, kind, notifId, Card(NotifWords.timeLogged(h.title, amount.roundToInt(), d.onPlanNow(h)), listOf(undoAct(Undo.TIME)), timeoutMs = UNDO_MS), silent = true)
                QuickHaptics.tick(context)
            }
            ACT_COUNT -> {
                val h = habit ?: return
                if (h.isAccumulating) {
                    d.repo.addCountEvent(habitId = h.id, amount = amount, source = CountEventSource.NOTIFICATION, day = d.today)
                } else {
                    d.repo.addEffort(h, d.today, amount, source = CountEventSource.NOTIFICATION)
                }
                val fresh = load(context)
                val card = nudgeCard(context, fresh, h, notifId, step, dist, fresh.doneToday(h.id), snoozed = true, justLogged = true, lastAmount = amount)
                post(context, kind, notifId, card, silent = true)
                QuickHaptics.tick(context)
            }
            ACT_START -> {
                val h = habit ?: return
                nm.cancel(notifId)
                SessionTimerService.start(context, h.id, h.title, h.icon, (amount * 60).roundToInt())
            }
            ACT_SNOOZE -> {
                val h = habit ?: return
                nm.cancel(notifId)
                armSnooze(context, h.id, step, dist)
            }
            ACT_UNDO -> undo(context, d, intent, habit, step, dist, notifId)
            ACT_CHECKIN_YES -> {
                val day = intent.getLongExtra(X_DAY, yesterdayOf(d.today))
                val ids = intent.getLongArrayExtra(X_HABITS) ?: return
                for (id in ids) d.habits.firstOrNull { it.id == id }?.let { d.repo.completeCheckIn(it, day) }
                post(context, NotifKind.MORNING, notifId, Card(NotifWords.checkInLogged(ids.size), listOf(undoAct(Undo.CHECKIN)), sub = "Check-in", timeoutMs = UNDO_MS), silent = true)
                QuickHaptics.tick(context)
            }
            ACT_CHECKIN_NO -> nm.cancel(notifId)
            ACT_TASK_DONE -> {
                val ids = intent.getLongArrayExtra(X_TASKS)?.toSet() ?: return
                d.repo.setDoneTasks(ids, true)
                val title = d.db.taskDao().getById(ids.first())?.title ?: ""
                post(context, NotifKind.TASK_DUE, notifId, Card(CardWords("Done: $title", "Nice. It’s off the list."), listOf(undoAct(Undo.TASK_DONE)), sub = "Tasks", timeoutMs = UNDO_MS), silent = true)
                QuickHaptics.tick(context)
            }
            ACT_TASK_MOVE -> {
                val ids = intent.getLongArrayExtra(X_TASKS) ?: return
                val tomorrow = intent.getBooleanExtra(X_TOMORROW, false)
                val first = d.db.taskDao().getById(ids.first()) ?: return
                // Each task had its own date (a whole overdue digest moves together): keep them all for Undo.
                val oldDues = LongArray(ids.size) { -1L }
                val oldAllDays = BooleanArray(ids.size)
                for ((i, id) in ids.withIndex()) {
                    val t = d.db.taskDao().getById(id) ?: continue
                    oldDues[i] = t.dueAt ?: -1L
                    oldAllDays[i] = t.allDay
                    val (due, allDay) = if (tomorrow) movedToTomorrow(t) else movedToToday()
                    d.repo.setDueDateTasks(setOf(id), due, allDay)
                }
                val words = if (tomorrow) CardWords("${first.title} · tomorrow", "Moved to tomorrow")
                else CardWords(if (ids.size == 1) "${first.title} · this evening" else "${ids.size} tasks moved to today", "Due this evening")
                post(
                    context, NotifKind.TASK_DUE, notifId,
                    Card(words, listOf(undoAct(Undo.TASK_MOVE) {
                        putExtra(X_OLD_DUES, oldDues)
                        putExtra(X_OLD_ALLDAYS, oldAllDays)
                    }), sub = "Tasks", timeoutMs = UNDO_MS),
                    silent = true,
                )
                NotificationScheduler(context).rescheduleAll()
            }
        }
    }

    private suspend fun undo(context: Context, d: Day, intent: Intent, habit: HabitEntity?, step: Int?, dist: Int?, notifId: Int) {
        val type = intent.getStringExtra(X_UNDO)?.let { runCatching { Undo.valueOf(it) }.getOrNull() } ?: return
        val amount = intent.getDoubleExtra(X_AMOUNT, 1.0)
        val nm = NotificationManagerCompat.from(context)
        when (type) {
            Undo.CHECK -> habit?.let { d.repo.removeCheckIn(it, d.today) }
            Undo.STEP -> if (habit != null && step != null) d.repo.toggleStep(habit, step, d.today)
            Undo.COUNT, Undo.TIME -> habit?.let { d.repo.removeEffort(it, d.today, amount) }
            Undo.TOTAL -> habit?.let { d.repo.logCountCorrection(it.id, -amount, day = d.today) }
            Undo.CHECKIN -> {
                val day = intent.getLongExtra(X_DAY, yesterdayOf(d.today))
                intent.getLongArrayExtra(X_HABITS)?.forEach { id -> d.habits.firstOrNull { it.id == id }?.let { d.repo.removeCheckIn(it, day) } }
                morningCheckIn(context, silent = true)
                return
            }
            Undo.TASK_DONE -> {
                intent.getLongArrayExtra(X_TASKS)?.toSet()?.let { d.repo.undoTaskCompletion(it) }
                nm.cancel(notifId)
                return
            }
            Undo.TASK_MOVE -> {
                val ids = intent.getLongArrayExtra(X_TASKS) ?: return
                restoreTaskMove(
                    ids, intent.getLongArrayExtra(X_OLD_DUES), intent.getBooleanArrayExtra(X_OLD_ALLDAYS),
                    intent.getLongExtra(X_OLD_DUE, -1L), intent.getBooleanExtra(X_OLD_ALLDAY, false),
                ).forEach { (id, due, allDay) -> d.repo.setDueDateTasks(setOf(id), due, allDay) }
                nm.cancel(notifId)
                return
            }
        }
        // The nudge comes back as it was, without sound.
        nm.cancel(notifId)
        habit?.let { nudge(context, it.id, step, dist, snoozed = true, silent = true) }
    }

    /** "Today" moves a late task to this evening: 6 pm, or the next hour once it's past 6. */
    private fun movedToToday(): Pair<Long, Boolean> {
        val zone = ZoneId.systemDefault()
        val now = java.time.ZonedDateTime.now(zone)
        val six = now.toLocalDate().atTime(18, 0).atZone(zone)
        val at = if (now.isBefore(six)) six else now.plusHours(1).withMinute(0).withSecond(0).withNano(0)
        return at.toInstant().toEpochMilli() to false
    }

    private fun movedToTomorrow(t: TaskEntity): Pair<Long, Boolean> {
        val base = t.dueAt ?: System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        return Instant.ofEpochMilli(base).atZone(zone).plusDays(1).toInstant().toEpochMilli() to t.allDay
    }

    // ── Snooze ───────────────────────────────────────────────────────────

    private fun armSnooze(context: Context, habitId: Long, step: Int?, dist: Int?) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context,
            NotificationScheduler.snoozeRequestCode(habitId),
            Intent(context, ReminderReceiver::class.java)
                .setAction(ReminderReceiver.ACTION_SNOOZED)
                .putExtra(ReminderReceiver.EXTRA_HABIT_ID, habitId)
                .putExtra(ReminderReceiver.EXTRA_STEP_INDEX, step ?: -1)
                .putExtra(ReminderReceiver.EXTRA_DISTRIBUTED_INDEX, dist ?: -1),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val at = System.currentTimeMillis() + SNOOZE_MINUTES * 60_000L
        if (am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    // ── Plumbing ─────────────────────────────────────────────────────────

    /** Intents differ by their data URI, so one card's actions never overwrite each other. */
    private fun broadcast(context: Context, action: String, notifId: Int, tag: String, extras: Intent): PendingIntent {
        val i = Intent(extras).setClass(context, QuickLogReceiver::class.java).setAction(action)
            .setData(Uri.parse("meru://n/$notifId/${action.substringAfterLast('.')}/${Uri.encode(tag)}"))
        return PendingIntent.getBroadcast(context, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun openHabit(context: Context, h: HabitEntity, notifId: Int): PendingIntent = PendingIntent.getActivity(
        context, notifId,
        Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_HABIT_ID, h.id)
            .putExtra(MainActivity.EXTRA_HABIT_TITLE, h.title)
            .putExtra(MainActivity.EXTRA_HABIT_ICON, h.icon),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun openTasks(context: Context, notifId: Int): PendingIntent = PendingIntent.getActivity(
        context, notifId,
        Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_TAB, "tasks"),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun openBackfill(context: Context, day: Long): PendingIntent = PendingIntent.getActivity(
        context, MORNING_ID,
        Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_BACKFILL_DAY, day),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun post(context: Context, kind: NotifKind, id: Int, card: Card, silent: Boolean) {
        NotifChannels.ensure(context)
        val b = NotificationCompat.Builder(context, kind.channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(SAFFRON)
            .setContentTitle(card.words.title)
            .setContentText(card.words.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(card.words.body))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(if (card.personal) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(if (kind.importance >= android.app.NotificationManager.IMPORTANCE_HIGH) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setSilent(silent)
        card.sub?.let { b.setSubText(it) }
        card.content?.let { b.setContentIntent(it) }
        card.progress?.let { (max, now) -> b.setProgress(max, now, false) }
        card.timeoutMs?.let { b.setTimeoutAfter(it) }
        if (card.actions.any { it.first == "Undo" }) undoUntil[id] = System.currentTimeMillis() + (card.timeoutMs ?: UNDO_MS) else undoUntil.remove(id)
        for ((label, pi) in card.actions) b.addAction(0, label, pi)
        if (com.chiraglabs.meru.BuildConfig.DEBUG) android.util.Log.d("MeruNotif", "post $id ${kind.name} '${if (card.personal) "" else card.words.title}' acts=${card.actions.map { it.first }}")
        try {
            NotificationManagerCompat.from(context).notify(id, b.build())
        } catch (_: SecurityException) {
            // Notifications not allowed: Settings › Notifications says so.
        }
    }
}

/**
 * Each task's date before a notification "Move" action. New cards store them per task (a whole
 * overdue digest moves together); older single-task cards fall back to the one saved date.
 */
internal fun restoreTaskMove(
    ids: LongArray,
    oldDues: LongArray?,
    oldAllDays: BooleanArray?,
    legacyDue: Long,
    legacyAllDay: Boolean,
): List<Triple<Long, Long?, Boolean>> {
    val perTask = oldDues != null && oldAllDays != null && oldDues.size == ids.size && oldAllDays.size == ids.size
    return ids.mapIndexed { i, id ->
        if (perTask) Triple(id, oldDues!![i].takeIf { it > 0 }, oldAllDays!![i])
        else Triple(id, legacyDue.takeIf { it > 0 }, legacyAllDay)
    }
}

/** The light tick after a shade action. */
object QuickHaptics {
    fun tick(context: Context) {
        try {
            val vm = context.getSystemService(android.os.VibratorManager::class.java)
            vm?.defaultVibrator?.vibrate(android.os.VibrationEffect.createPredefined(android.os.VibrationEffect.EFFECT_CLICK))
        } catch (_: Exception) {}
    }
}
