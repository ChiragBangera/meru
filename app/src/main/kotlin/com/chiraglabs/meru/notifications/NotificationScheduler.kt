package com.chiraglabs.meru.notifications

import androidx.room.withTransaction
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.Schedule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId
import java.time.ZonedDateTime

private val Context.overdueNotifyStore by preferencesDataStore(name = "task_overdue_notify")

/**
 * Schedules one exact alarm per habit reminder for today. Runs at app start,
 * on habit changes, after reboot, and daily via a midnight rollover alarm.
 *
 * All database work runs on a background dispatcher (never the caller's
 * thread — rescheduleAll is invoked from main-thread UI paths), and a
 * mutex serializes reconciliations so the latest state always wins over an
 * older one.
 */
class NotificationScheduler(private val context: Context) {

    private val db: AppDatabase get() = AppDatabase.get(context)
    private val alarmManager =
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()

    /**
     * Step and pacing alarms the last run armed, so the next run cancels
     * exactly those instead of probing all 200 slots of every habit (each
     * probe is a call into the system). Written under [mutex].
     */
    private val armedStore = context.getSharedPreferences("armed_alarms", Context.MODE_PRIVATE)
    private val armedNow = mutableSetOf<Int>()
    private var exactAllowed = true

    companion object {
        /**
         * Request-code allocator.
         *
         * Every family of [PendingIntent]s and notification IDs owns a disjoint
         * 100M band, and within a band the code is
         * `band + (id % 1_000_000) * 100 + index`, leaving 100 indexed slots
         * per id. Collisions are impossible even when habit/task ids wrap a
         * smaller modulus, and step/pacing indexes up to [ID_SLOTS] are
         * distinct. The band layout is covered by unit tests.
         */
        private const val ID_SLOTS = 100
        private const val SLOT_MODULUS = 1_000_000

        // AlarmManager broadcasts to ReminderReceiver.
        private const val BAND_HABIT_ALARM = 100_000_000
        private const val BAND_HABIT_STEP_ALARM = 200_000_000
        private const val BAND_HABIT_PACING_ALARM = 300_000_000
        private const val BAND_TASK_ALARM = 400_000_000
        const val ROLLOVER_REQUEST_CODE = 4_000
        const val MORNING_REQUEST_CODE = 4_001
        const val DIGEST_REQUEST_CODE = 4_002
        const val EVENING_REQUEST_CODE = 4_003
        const val LOOK_BACK_REQUEST_CODE = 4_004

        // Timer countdown (service PendingIntent).
        private const val BAND_TIMER_ALARM = 500_000_000

        // Notification IDs / content PIs. (600M-1.2B held the old quick-action
        // bands; left empty so no code can land on an id still in the shade.)
        private const val BAND_NOTIF_HABIT = 1_300_000_000
        private const val BAND_NOTIF_HABIT_STEP = 1_400_000_000
        private const val BAND_NOTIF_HABIT_PACING = 1_500_000_000
        private const val BAND_NOTIF_TASK = 1_600_000_000
        private const val BAND_SNOOZE = 1_700_000_000

        /** How many sub-task/pacing slots the scheduler arms and cancels. */
        const val STEP_SLOTS = ID_SLOTS

        private fun slot(id: Long): Int = (id % SLOT_MODULUS).toInt()

        private fun indexed(band: Int, id: Long, index: Int): Int =
            band + slot(id) * ID_SLOTS + index.coerceIn(0, ID_SLOTS - 1)

        fun alarmRequestCode(
            habitId: Long,
            stepIndex: Int? = null,
            distributedIndex: Int? = null,
        ): Int = when {
            distributedIndex != null -> indexed(BAND_HABIT_PACING_ALARM, habitId, distributedIndex)
            stepIndex != null -> indexed(BAND_HABIT_STEP_ALARM, habitId, stepIndex)
            else -> BAND_HABIT_ALARM + slot(habitId)
        }

        fun taskAlarmRequestCode(taskId: Long): Int = BAND_TASK_ALARM + slot(taskId)

        fun timerAlarmRequestCode(habitId: Long): Int = BAND_TIMER_ALARM + slot(habitId)

        fun habitNotificationId(
            habitId: Long,
            stepIndex: Int? = null,
            distributedIndex: Int? = null,
        ): Int = when {
            distributedIndex != null -> indexed(BAND_NOTIF_HABIT_PACING, habitId, distributedIndex)
            stepIndex != null -> indexed(BAND_NOTIF_HABIT_STEP, habitId, stepIndex)
            else -> BAND_NOTIF_HABIT + slot(habitId)
        }

        /** Whether [notificationId] is one of [habitId]'s cards: its own, a step's or a pacing dose's. */
        fun isHabitNotification(habitId: Long, notificationId: Int): Boolean {
            if (notificationId == BAND_NOTIF_HABIT + slot(habitId)) return true
            val base = slot(habitId) * ID_SLOTS
            return notificationId - BAND_NOTIF_HABIT_STEP - base in 0 until ID_SLOTS ||
                notificationId - BAND_NOTIF_HABIT_PACING - base in 0 until ID_SLOTS
        }

        fun taskNotificationId(taskId: Long): Int = BAND_NOTIF_TASK + slot(taskId)

        /** One snooze per habit at a time ("In 15 min" works once). */
        fun snoozeRequestCode(habitId: Long): Int = BAND_SNOOZE + slot(habitId)

        /** Morning check-in at 8:00, or when the night ends if that's later. */
        const val MORNING_MINUTE = 8 * 60
        /** The overdue digest at 7:00, or when the night ends if that's later. */
        const val DIGEST_MINUTE = 7 * 60

        private const val KEY_ARMED = "step_and_pacing_codes"
        private const val KEY_MERU_CLEARED = "meru_cleared_old_path"
        private val KEY_OVERDUE_NOTIFIED = stringSetPreferencesKey("overdue_notified_task_ids")
        private val KEY_OVERDUE_HABITS = stringSetPreferencesKey("overdue_notified_habit_keys")
        private val KEY_MORNING_DAY = androidx.datastore.preferences.core.longPreferencesKey("morning_checkin_day")
        private val KEY_DIGEST_DAY = androidx.datastore.preferences.core.longPreferencesKey("overdue_digest_day")
        private val KEY_EVENING_DAY = androidx.datastore.preferences.core.longPreferencesKey("evening_plan_day")
        private val KEY_LOOK_BACK_DAY = androidx.datastore.preferences.core.longPreferencesKey("look_back_day")
    }

    /**
     * Reconciles today's alarms on a background dispatcher. [onFinished] (when
     * provided, e.g. by BroadcastReceiver callers using goAsync) runs exactly
     * once after the reconciliation settles — success or failure.
     */
    fun rescheduleAll(onFinished: (() -> Unit)? = null) {
        scope.launch {
            try {
                mutex.withLock { scheduleToday() }
            } catch (_: Exception) {
                // Local scheduling must never crash the app.
            } finally {
                onFinished?.invoke()
            }
        }
    }

    // commit(), not apply(): this runs off the main thread, and the armed
    // record must be on disk before a later process reads it.
    @android.annotation.SuppressLint("ApplySharedPref")
    private suspend fun scheduleToday() {
        // Meru on: one card and one alarm replace every reminder (Meru 0.2, slice 5).
        if (com.chiraglabs.meru.meru.MeruPrefs(context).isOn()) {
            meruToday()
            return
        }
        armedNow.clear()
        exactAllowed = alarmManager.canScheduleExactAlarms()
        val now = System.currentTimeMillis()
        val today = Schedule.startOfDayMillis(now)
        // A pause that ends today brings its habit back before reminders are armed.
        db.withTransaction { com.chiraglabs.meru.data.Pause.resumeDue(db.habitDao(), db.planDao(), now) }
        val allHabits = db.habitDao().observeAllIncludingDeleted().first()
        val allTasks = db.taskDao().observeAll().first()
        val completions = db.habitDao().observeAllCompletions().first()

        cancelAll(allHabits.map { it.id }, allTasks.map { it.id })
        scheduleRollover()
        val moments = db.planDao().observeMoments().first()
        val wake = HabitNotifier.wakeMinute(moments)
        val morningAt = today + maxOf(MORNING_MINUTE, wake) * 60_000L
        val digestAt = today + maxOf(DIGEST_MINUTE, wake) * 60_000L
        if (morningAt > now) armDaily(ReminderReceiver.ACTION_MORNING, MORNING_REQUEST_CODE, morningAt)
        if (digestAt > now) armDaily(ReminderReceiver.ACTION_DIGEST, DIGEST_REQUEST_CODE, digestAt)
        val eveningAt = today + NotifPrefs(context).eveningMinute.first() * 60_000L
        // Moved earlier than now in Settings: the old (later) alarm mustn't still ring tonight.
        if (eveningAt > now) armDaily(ReminderReceiver.ACTION_EVENING, EVENING_REQUEST_CODE, eveningAt) else cancelDaily(ReminderReceiver.ACTION_EVENING, EVENING_REQUEST_CODE)
        // Sunday look-back at 6 pm; Sundays only, so other days arm nothing.
        val sunday = java.time.Instant.ofEpochMilli(today).atZone(java.time.ZoneId.systemDefault()).dayOfWeek == java.time.DayOfWeek.SUNDAY
        val lookBackAt = today + LOOK_BACK_MINUTE * 60_000L
        if (sunday && lookBackAt > now) armDaily(ReminderReceiver.ACTION_LOOK_BACK, LOOK_BACK_REQUEST_CODE, lookBackAt)

        val notifManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
        for (task in allTasks) {
            if (task.done && !HabitNotifier.showingUndo(taskNotificationId(task.id))) {
                notifManager?.cancel(taskNotificationId(task.id))
            }
        }
        // Only cards actually in the shade: one read instead of 201 cancels per habit.
        val showing = runCatching { notifManager?.activeNotifications?.map { it.id } }.getOrNull().orEmpty()
        if (showing.isNotEmpty()) {
            for (habit in allHabits) {
                if (habit.deleted || habit.pausedAt != null || !ReminderPolicy.shouldPostAtFireTime(habit, completions, today)) {
                    // A card showing Undo stays until its 10 s are up.
                    for (id in showing) {
                        if (isHabitNotification(habit.id, id) && !HabitNotifier.showingUndo(id)) notifManager?.cancel(id)
                    }
                }
            }
        }

        val activeHabits = allHabits.filter { !it.deleted && it.pausedAt == null }
        // A habit moved for today only (Calendar) takes its nudge along.
        val book = com.chiraglabs.meru.data.PlanBook(
            moments,
            db.planDao().getPlanVersions(),
            db.planDao().getPlanOverrides(),
            emptyList(),
            allHabits,
        )
        val shifts = activeHabits.mapNotNull { h ->
            val moved = book.overrideFor(h.id, today) ?: return@mapNotNull null
            val planned = book.plannedWindowFor(h, today) ?: return@mapNotNull null
            h.id to (moved.minute - planned.startMinute)
        }.toMap()
        try {
            for (alarm in ReminderPolicy.alarmsForToday(activeHabits, completions, today, now, shifts)) {
                val habit = activeHabits.firstOrNull { it.id == alarm.habitId } ?: continue
                scheduleAlarm(habit, alarm)
            }
        } finally {
            // The last run's are all cancelled by now, so this is exactly what's armed, even after a failure.
            armedStore.edit().putStringSet(KEY_ARMED, armedNow.map { it.toString() }.toSet()).commit()
        }

        val activeTasks = allTasks.filter { !it.done }
        for (taskAlarm in ReminderPolicy.taskAlarmsForToday(activeTasks, now)) {
            val task = activeTasks.firstOrNull { it.id == taskAlarm.taskId } ?: continue
            scheduleTaskAlarm(task, taskAlarm.fireAt)
        }
        // Overdue catch-up: tasks whose deadline passed without an armed
        // alarm (created overdue, restored from backup, missed while the app
        // was dead) notify exactly once instead of staying silent forever.
        notifyOverdueTasks(allTasks, now, today)
        // Same for habit reminders: today's reminder time already passed but
        // no notification was ever posted (app dead, restored backup, habit
        // backfilled). One catch-up per habit and per sub-task per day.
        notifyOverdueHabits(activeHabits, completions, today, now, shifts)
        // Missed the morning and digest times while the app was dead: post them once now.
        if (now >= morningAt) postMorningOnce(today)
        if (now >= digestAt) postDigestOnce(allTasks, today)
        // Sunday evening and the 6 pm alarm never came (app closed): once, before midnight.
        if (sunday && now >= lookBackAt) postLookBackOnce(today)
    }

    /**
     * With Meru on, nothing here posts or arms a reminder. The first run after
     * Meru is turned on clears every old alarm and card; the midnight rollover
     * stays for its daily duties (a pause ending, re-arming after midnight).
     */
    @android.annotation.SuppressLint("ApplySharedPref")
    private suspend fun meruToday() {
        exactAllowed = alarmManager.canScheduleExactAlarms()
        val now = System.currentTimeMillis()
        db.withTransaction { com.chiraglabs.meru.data.Pause.resumeDue(db.habitDao(), db.planDao(), now) }
        if (!armedStore.getBoolean(KEY_MERU_CLEARED, false)) {
            val allHabits = db.habitDao().observeAllIncludingDeleted().first()
            val allTasks = db.taskDao().observeAll().first()
            cancelAll(allHabits.map { it.id }, allTasks.map { it.id })
            for ((action, code) in listOf(
                ReminderReceiver.ACTION_MORNING to MORNING_REQUEST_CODE,
                ReminderReceiver.ACTION_DIGEST to DIGEST_REQUEST_CODE,
                ReminderReceiver.ACTION_EVENING to EVENING_REQUEST_CODE,
                ReminderReceiver.ACTION_LOOK_BACK to LOOK_BACK_REQUEST_CODE,
            )) cancelDaily(action, code)
            clearOldCards()
            armedStore.edit().putStringSet(KEY_ARMED, emptySet()).putBoolean(KEY_MERU_CLEARED, true).commit()
        }
        scheduleRollover()
        com.chiraglabs.meru.meru.Meru.update(context)
    }

    /** Every reminder card in the shade goes; the running timer, Time's up, backup problems and Meru's card stay. */
    private fun clearOldCards() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return
        val keep = setOf(
            com.chiraglabs.meru.timer.SessionTimerService.FOCUS_NOTIFICATION_ID,
            com.chiraglabs.meru.timer.SessionTimerService.COMPLETION_NOTIFICATION_ID,
            HabitNotifier.BACKUP_ID,
            com.chiraglabs.meru.meru.MeruNotifier.CARD_ID,
        )
        val showing = runCatching { nm.activeNotifications.map { it.id } }.getOrNull().orEmpty()
        for (id in showing) if (id !in keep) nm.cancel(id)
    }

    /** Meru was turned on: the next run clears the old path again. */
    @android.annotation.SuppressLint("ApplySharedPref")
    fun forgetMeruCleared() {
        armedStore.edit().putBoolean(KEY_MERU_CLEARED, false).commit()
    }

    /**
     * Meru turned off mid-day: today's alarms come back, but what already
     * passed counts as sent, so there's no burst of catch-ups (Gap check).
     */
    suspend fun markPassedAsSent() = mutex.withLock {
        val now = System.currentTimeMillis()
        val today = Schedule.startOfDayMillis(now)
        val allHabits = db.habitDao().observeAllIncludingDeleted().first().filter { !it.deleted && it.pausedAt == null }
        val allTasks = db.taskDao().observeAll().first()
        val completions = db.habitDao().observeAllCompletions().first()
        val habitKeys = ReminderPolicy.overdueHabitCatchUps(allHabits, completions, today, now).map { it.key }.toSet()
        val taskKeys = allTasks.filter { t -> ReminderPolicy.taskFireAt(t)?.let { it in today..now } == true }.map { it.id.toString() }.toSet()
        val moments = db.planDao().observeMoments().first()
        val wake = HabitNotifier.wakeMinute(moments)
        val minute = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
        context.overdueNotifyStore.edit {
            it[KEY_OVERDUE_HABITS] = habitKeys
            it[KEY_OVERDUE_NOTIFIED] = taskKeys
            if (minute >= maxOf(MORNING_MINUTE, wake)) it[KEY_MORNING_DAY] = today
            if (minute >= maxOf(DIGEST_MINUTE, wake)) it[KEY_DIGEST_DAY] = today
            if (minute >= NotifPrefs(context).eveningMinute.first()) it[KEY_EVENING_DAY] = today
            if (minute >= LOOK_BACK_MINUTE) it[KEY_LOOK_BACK_DAY] = today
        }
    }

    /** From the Sunday 6 pm alarm. */
    fun postLookBack(onFinished: () -> Unit) {
        scope.launch {
            try {
                mutex.withLock { postLookBackOnce(Schedule.startOfDayMillis(System.currentTimeMillis())) }
            } catch (_: Exception) {
            } finally {
                onFinished()
            }
        }
    }

    private suspend fun postLookBackOnce(today: Long) {
        if (context.overdueNotifyStore.data.first()[KEY_LOOK_BACK_DAY] == today) return
        context.overdueNotifyStore.edit { it[KEY_LOOK_BACK_DAY] = today }
        HabitNotifier.lookBack(context)
    }

    /** From the 8:00 alarm. */
    fun postMorning(onFinished: () -> Unit) {
        scope.launch {
            try {
                mutex.withLock { postMorningOnce(Schedule.startOfDayMillis(System.currentTimeMillis())) }
            } catch (_: Exception) {
            } finally {
                onFinished()
            }
        }
    }

    /** From the evening plan alarm (9 pm unless moved in Settings). */
    fun postEvening(onFinished: () -> Unit) {
        scope.launch {
            try {
                mutex.withLock {
                    val today = Schedule.startOfDayMillis(System.currentTimeMillis())
                    if (context.overdueNotifyStore.data.first()[KEY_EVENING_DAY] != today) {
                        context.overdueNotifyStore.edit { it[KEY_EVENING_DAY] = today }
                        HabitNotifier.eveningPlan(context)
                    }
                }
            } catch (_: Exception) {
            } finally {
                onFinished()
            }
        }
    }

    /** From the 7:00 alarm. */
    fun postDigest(onFinished: () -> Unit) {
        scope.launch {
            try {
                mutex.withLock {
                    postDigestOnce(db.taskDao().observeAll().first(), Schedule.startOfDayMillis(System.currentTimeMillis()))
                }
            } catch (_: Exception) {
            } finally {
                onFinished()
            }
        }
    }

    private suspend fun postMorningOnce(today: Long) {
        if (context.overdueNotifyStore.data.first()[KEY_MORNING_DAY] == today) return
        context.overdueNotifyStore.edit { it[KEY_MORNING_DAY] = today }
        HabitNotifier.morningCheckIn(context)
    }

    private suspend fun postDigestOnce(allTasks: List<com.chiraglabs.meru.data.TaskEntity>, today: Long) {
        if (context.overdueNotifyStore.data.first()[KEY_DIGEST_DAY] == today) return
        context.overdueNotifyStore.edit { it[KEY_DIGEST_DAY] = today }
        val late = allTasks.filter { t -> ReminderPolicy.taskFireAt(t)?.let { it < today } == true }
            .sortedBy { it.dueAt ?: Long.MAX_VALUE }
        HabitNotifier.overdueDigest(context, late)
    }

    private fun cancelDaily(action: String, code: Int) {
        val pi = PendingIntent.getBroadcast(
            context,
            code,
            Intent(context, ReminderReceiver::class.java).setAction(action),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarmManager.cancel(pi)
    }

    private fun armDaily(action: String, code: Int, at: Long) {
        val pi = PendingIntent.getBroadcast(
            context,
            code,
            Intent(context, ReminderReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (exactAllowed) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    /** A deadline earlier today that passed while the app was dead. Older ones go in the 7:00 digest. */
    private suspend fun notifyOverdueTasks(allTasks: List<com.chiraglabs.meru.data.TaskEntity>, now: Long, today: Long) {
        val already: Set<String> =
            context.overdueNotifyStore.data.map { it[KEY_OVERDUE_NOTIFIED] ?: emptySet<String>() }.first()
        val notified = already.toMutableSet()
        val stillOverdue = mutableSetOf<String>()
        var changed = false
        for (task in allTasks) {
            val fireAt = ReminderPolicy.taskFireAt(task) ?: continue
            if (fireAt > now || fireAt < today) continue
            val key = task.id.toString()
            stillOverdue += key
            if (key !in already) {
                runCatching { HabitNotifier.taskDue(context, task) }
                notified += key
                changed = true
            }
        }
        // Prune tasks that no longer qualify (done, deleted, reminder off,
        // moved back to the future) so a future overdue transition renotifies.
        if (notified.retainAll(stillOverdue)) changed = true
        if (changed) {
            context.overdueNotifyStore.edit { it[KEY_OVERDUE_NOTIFIED] = notified }
        }
    }

    /**
     * Notifies for reminder times that already passed today without a posted
     * notification (app dead at the time, fresh restore, habit created with a
     * past reminder). Keys are pruned once the habit/step is no longer
     * overdue, so completing and re-opening re-notifies at most once per day.
     */
    private suspend fun notifyOverdueHabits(
        habits: List<com.chiraglabs.meru.data.HabitEntity>,
        completions: List<com.chiraglabs.meru.data.CompletionEntity>,
        today: Long,
        now: Long,
        shifts: Map<Long, Int>,
    ) {
        val already: Set<String> =
            context.overdueNotifyStore.data.map { it[KEY_OVERDUE_HABITS] ?: emptySet<String>() }.first()
        val overdue = ReminderPolicy.overdueHabitCatchUps(habits, completions, today, now, shifts)
        val notified = already.toMutableSet()
        var changed = false
        for (spec in overdue) {
            if (spec.key in already) continue
            runCatching { HabitNotifier.nudge(context, spec.habit.id, spec.stepIndex, null, catchUp = true) }
            notified += spec.key
            changed = true
        }
        if (notified.retainAll(overdue.map { it.key }.toSet())) changed = true
        if (changed) {
            context.overdueNotifyStore.edit { it[KEY_OVERDUE_HABITS] = notified }
        }
    }

    /** Re-arm everything at the next midnight so daily reminders keep firing. */
    private fun scheduleRollover() {
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction(ReminderReceiver.ACTION_ROLLOVER)
        val pi = PendingIntent.getBroadcast(
            context,
            ROLLOVER_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (exactAllowed) {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                nextMidnightMillis(),
                pi,
            )
        } else {
            alarmManager.setWindow(
                AlarmManager.RTC_WAKEUP,
                nextMidnightMillis(),
                60_000,
                pi,
            )
        }
    }

    private fun scheduleAlarm(habit: com.chiraglabs.meru.data.HabitEntity, alarm: HabitAlarmSpec) {
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction(ReminderReceiver.ACTION_REMINDER)
            .putExtra(ReminderReceiver.EXTRA_HABIT_ID, habit.id)
            .putExtra(ReminderReceiver.EXTRA_STEP_INDEX, alarm.stepIndex ?: -1)
            .putExtra(ReminderReceiver.EXTRA_DISTRIBUTED_INDEX, alarm.distributedIndex ?: -1)
        val code = alarmRequestCode(habit.id, alarm.stepIndex, alarm.distributedIndex)
        val pi = PendingIntent.getBroadcast(
            context,
            code,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (alarm.stepIndex != null || alarm.distributedIndex != null) armedNow += code
        if (exactAllowed) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, alarm.fireAt, pi)
        } else {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                alarm.fireAt,
                pi,
            )
        }
        if (com.chiraglabs.meru.BuildConfig.DEBUG) {
            android.util.Log.d(
                "NotificationScheduler",
                "Armed alarm for habitId=${habit.id} at epoch=${alarm.fireAt}",
            )
        }
    }

    private fun scheduleTaskAlarm(task: com.chiraglabs.meru.data.TaskEntity, fireAt: Long) {
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction(ReminderReceiver.ACTION_TASK_REMINDER)
            .putExtra(ReminderReceiver.EXTRA_TASK_ID, task.id)
        val pi = PendingIntent.getBroadcast(
            context,
            taskAlarmRequestCode(task.id),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (exactAllowed) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pi)
        } else {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                fireAt,
                pi,
            )
        }
    }

    private fun cancelAll(habitIds: List<Long>, taskIds: List<Long> = emptyList()) {
        val rollover = Intent(context, ReminderReceiver::class.java)
            .setAction(ReminderReceiver.ACTION_ROLLOVER)
        PendingIntent.getBroadcast(
            context,
            ROLLOVER_REQUEST_CODE,
            rollover,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )?.let { alarmManager.cancel(it) }

        for (habitId in habitIds) {
            val intent = Intent(context, ReminderReceiver::class.java)
                .setAction(ReminderReceiver.ACTION_REMINDER)
            PendingIntent.getBroadcast(
                context,
                alarmRequestCode(habitId, null, null),
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )?.let { alarmManager.cancel(it) }

        }

        // Step and pacing alarms: exactly the ones the last run armed. The
        // first run after an update (nothing recorded yet) sweeps every slot
        // once, so alarms armed by an older version can't linger.
        val reminder = Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_REMINDER)
        val armed = armedStore.getStringSet(KEY_ARMED, null)
        val codes = armed?.mapNotNull { it.toIntOrNull() }
            ?: habitIds.flatMap { id -> (0 until STEP_SLOTS).flatMap { i -> listOf(alarmRequestCode(id, i, null), alarmRequestCode(id, null, i)) } }
        for (code in codes) {
            PendingIntent.getBroadcast(
                context,
                code,
                reminder,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )?.let { alarmManager.cancel(it) }
        }

        for (taskId in taskIds) {
            val intent = Intent(context, ReminderReceiver::class.java)
                .setAction(ReminderReceiver.ACTION_TASK_REMINDER)
            PendingIntent.getBroadcast(
                context,
                taskAlarmRequestCode(taskId),
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )?.let { alarmManager.cancel(it) }
        }
    }

    /** Next local midnight as epoch millis. */
    fun nextMidnightMillis(): Long {
        val zone = ZoneId.systemDefault()
        val next = ZonedDateTime.now(zone).toLocalDate().plusDays(1).atStartOfDay(zone)
        return next.toInstant().toEpochMilli()
    }
}
