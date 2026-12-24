package com.chiraglabs.meru.timer

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.chiraglabs.meru.R
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.EffortSessionEntity
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.notifications.NotificationScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val Context.timerStore by preferencesDataStore(name = "focus_timer")

/**
 * Foreground service that owns a running focus session. START_STICKY so the
 * timer survives process death; state is persisted to DataStore on every
 * change and restored on restart. The ticking notification carries
 * pause/resume and done actions, and when a countdown limit is reached the
 * session logs itself — the timer is the log, no double entry.
 */
class SessionTimerService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var ticker: Job? = null
    private var prevDndFilter: Int? = null
    /** Where the running habit sits in the day, for the focus card's "Before shower". */
    private var cardAnchor: com.chiraglabs.meru.notifications.Anchor? = null

    private suspend fun loadCardFacts(habitId: Long) {
        cardAnchor = runCatching {
            val habits = repo.allHabits.first()
            val h = habits.firstOrNull { it.id == habitId } ?: return@runCatching null
            com.chiraglabs.meru.notifications.HabitNotifier.anchorOf(h, habits)
        }.getOrNull()
    }

    private val repo get() = (application as MeruApp).repository

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()
        when (intent?.action) {
            ACTION_START -> scope.launch {
                if (intent.getBooleanExtra(EXTRA_CLEAR_COMPLETION, false)) {
                    getSystemService(NotificationManager::class.java).cancel(COMPLETION_ID)
                }
                startSession(intent)
            }
            ACTION_DISMISS_COMPLETION -> scope.launch {
                getSystemService(NotificationManager::class.java).cancel(COMPLETION_ID)
                restore()
                if (TimerStateHolder.state.value == null) {
                    stopForeground()
                    stopSelf()
                }
            }
            ACTION_PAUSE -> scope.launch {
                restore()
                pause()
            }
            ACTION_RESUME -> scope.launch {
                restore()
                resume()
            }
            ACTION_STOP -> scope.launch {
                restore()
                val note = intent.getStringExtra(EXTRA_NOTE) ?: ""
                finish(log = true, note = note)
            }
            ACTION_CANCEL -> scope.launch {
                restore()
                finish(log = false)
            }
            ACTION_ADJUST_LIMIT -> scope.launch {
                restore()
                adjustLimit(
                    intent.getLongExtra(EXTRA_HABIT_ID, -1L),
                    intent.getIntExtra(EXTRA_LIMIT, -1).takeIf { it > 0 },
                )
            }
            ACTION_TIMER_EXPIRED -> scope.launch {
                restore()
                val state = TimerStateHolder.state.value
                if (state != null && state.limitReached()) {
                    try { playCompletionChime() } catch (_: Exception) {}
                    finish(log = true)
                }
            }
            else -> scope.launch {
                restore()
                if (TimerStateHolder.state.value == null) {
                    stopForeground()
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
    override fun onDestroy() {
        // Fire-and-forget: onDestroy runs on the main thread and DataStore I/O
        // must never block it. If the process dies before the write lands,
        // recoverOrphanedDnd() at the next app start still restores the filter.
        kotlinx.coroutines.GlobalScope.launch(Dispatchers.IO) {
            runCatching { restoreDnd() }
        }
        scope.cancel()
        super.onDestroy()
    }

    // ---- session lifecycle ----

    private suspend fun startSession(intent: Intent) {
        val habitId = intent.getLongExtra(EXTRA_HABIT_ID, -1L)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: return
        val icon = intent.getStringExtra(EXTRA_ICON) ?: "meditation"
        // Limit in seconds so fractional goals (17m 30s) survive the ride
        // from the habit card through the service to the countdown screen.
        val limit = intent.getIntExtra(EXTRA_LIMIT, -1).takeIf { it > 0 }
        val now = System.currentTimeMillis()

        // A process kill wipes the in-memory state but the session may still
        // be persisted. Restore it FIRST so a play tap after process death
        // continues (or honestly logs) the old effort instead of silently
        // overwriting it.
        if (TimerStateHolder.state.value == null) {
            restore()
        }

        // One timer at a time. A tap on a stale play button for the SAME habit
        // must never silently discard the running session's effort — ignore it.
        val current = TimerStateHolder.state.value
        if (current != null) {
            if (current.habitId == habitId) return
            // Different habit: log the running session first so no effort is
            // ever lost to a silent replacement (e.g. a stale play tap). Keep the
            // service alive — the new session is about to run inside it.
            finish(log = true, stopService = false)
        }

        enableDndIfConfigured()
        loadCardFacts(habitId)

        val state = TimerStateHolder.TimerState(
            habitId = habitId,
            habitTitle = title,
            habitIcon = icon,
            limitSeconds = limit,
            sessionStartedAt = now,
            startedAt = now,
            elapsedBefore = 0L,
            paused = false,
        )
        TimerStateHolder.state.value = state
        persist(state)
        goForeground(state)
        state.limitSeconds?.let { sec ->
            scheduleTimerAlarm(state.habitId, now + sec * 1000L)
        }
        startTicker()
    }

    private fun scheduleTimerAlarm(habitId: Long, fireAt: Long) {
        val intent = Intent(this, SessionTimerService::class.java).setAction(ACTION_TIMER_EXPIRED)
        val pi = PendingIntent.getService(
            this,
            NotificationScheduler.timerAlarmRequestCode(habitId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pi)
        }
    }

    private fun cancelTimerAlarm(habitId: Long) {
        val intent = Intent(this, SessionTimerService::class.java).setAction(ACTION_TIMER_EXPIRED)
        val pi = PendingIntent.getService(
            this,
            NotificationScheduler.timerAlarmRequestCode(habitId),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        pi?.let {
            val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.cancel(it)
        }
    }

    private suspend fun enableDndIfConfigured() {
        try {
            val settings = com.chiraglabs.meru.settings.SettingsStore(this)
            val dndEnabled = settings.dndDuringFocus.first()
            if (dndEnabled) {
                val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (notificationManager.isNotificationPolicyAccessGranted) {
                    val current = notificationManager.currentInterruptionFilter
                    // Persist the previous filter so a process kill mid-session
                    // can never leave the user stuck in Do-Not-Disturb.
                    prevDndFilter = current
                    timerStore.edit { it[KEY_PREV_DND_FILTER] = current.toLong() }
                    notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                }
            }
        } catch (_: Exception) {}
    }

    private suspend fun restoreDnd() {
        try {
            val filter = prevDndFilter
                ?: timerStore.data.first()[KEY_PREV_DND_FILTER]?.toInt()
                ?: return
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (notificationManager.isNotificationPolicyAccessGranted) {
                notificationManager.setInterruptionFilter(filter)
            }
            prevDndFilter = null
            timerStore.edit { it.remove(KEY_PREV_DND_FILTER) }
        } catch (_: Exception) {}
    }

    private suspend fun pause() {
        val current = TimerStateHolder.state.value ?: return
        cancelTimerAlarm(current.habitId)
        val frozen = current.copy(
            elapsedBefore = current.elapsed(),
            startedAt = current.startedAt,
            paused = true,
        )
        TimerStateHolder.state.value = frozen
        persist(frozen)
        publish(frozen)
    }

    private suspend fun resume() {
        val current = TimerStateHolder.state.value ?: return
        val running = current.copy(
            elapsedBefore = current.elapsedBefore,
            startedAt = System.currentTimeMillis(),
            paused = false,
        )
        TimerStateHolder.state.value = running
        persist(running)
        publish(running)
        running.limitSeconds?.let { sec ->
            val remMs = (sec * 1000L) - running.elapsedBefore
            scheduleTimerAlarm(running.habitId, running.startedAt + remMs.coerceAtLeast(0L))
        }
        startTicker()
    }

    /**
     * Changes the countdown limit of the running session in place. Keeps
     * the elapsed time — the session is the log, so a live adjustment
     * must never discard or reset it.
     */
    private suspend fun adjustLimit(habitId: Long, limitSeconds: Int?) {
        val current = TimerStateHolder.state.value ?: return
        if (current.habitId != habitId) return
        cancelTimerAlarm(current.habitId)
        val adjusted = current.copy(limitSeconds = limitSeconds)
        TimerStateHolder.state.value = adjusted
        persist(adjusted)
        publish(adjusted)
        adjusted.limitSeconds?.let { sec ->
            val remMs = (sec * 1000L) - adjusted.elapsed()
            if (remMs > 0) {
                scheduleTimerAlarm(adjusted.habitId, System.currentTimeMillis() + remMs)
            }
        }
        // If the new limit is already reached, end like the ticker would.
        if (adjusted.limitReached()) {
            try { playCompletionChime() } catch (_: Exception) {}
            finish(log = true)
        }
    }

    private suspend fun playCompletionChime() {
        try {
            val settings = com.chiraglabs.meru.settings.SettingsStore(this)
            val option = settings.timerChimeOption.first()
            val vibrate = settings.timerChimeVibrate.first()
            TimerChimePlayer.play(this, option, vibrate = vibrate)
        } catch (_: Exception) {}
    }

    /**
     * Ends the session. [log] false discards the effort (user cancel).
     * [stopService] false when a new session replaces this one: stopSelf()
     * would otherwise destroy the service (and cancel its scope) right under
     * the session that is starting.
     */
    private suspend fun finish(log: Boolean, note: String = "", stopService: Boolean = true) {
        restoreDnd()
        val state = TimerStateHolder.state.value
        if (state == null) {
            if (stopService) {
                stopForeground()
                stopSelf()
            }
            return
        }
        cancelTimerAlarm(state.habitId)
        val endedAt = System.currentTimeMillis()
        val sessionStartedAt = state.sessionStartedAt
        val elapsedMs = state.elapsed(endedAt)

        // Log the effort BEFORE dropping foreground: the system freezes/kills
        // cached background processes, and stopForeground/stopSelf make this
        // process cacheable — writes after that point can silently disappear.
        try {
            var session: EffortSessionEntity? = null
            if (log) {
                session = repo.completeTimerSession(
                    habitId = state.habitId,
                    title = state.habitTitle,
                    icon = state.habitIcon,
                    day = repo.timerDay(state.habitId, sessionStartedAt),
                    startedAt = sessionStartedAt,
                    endedAt = endedAt,
                    elapsedMs = elapsedMs,
                    note = note,
                )
            }

            clear()
            if (session != null && state.limitReached(endedAt)) {
                try { postCompletionNotification(state, session) } catch (_: Exception) {}
            }
            if (session != null) {
                TimerStateHolder.finished.value = TimerStateHolder.Finished(
                    sessionId = session.id,
                    habitId = state.habitId,
                    habitTitle = state.habitTitle,
                    startedAt = sessionStartedAt,
                    endedAt = endedAt,
                    seconds = elapsedMs / 1000L,
                    limitSeconds = state.limitSeconds,
                    reachedGoal = state.limitReached(endedAt),
                )
                TimerStateHolder.feedback.tryEmit(
                    "+${formatMinutesSeconds((session.minutes * 60).toInt())} logged to ${state.habitTitle}" + if (session.day == Schedule.startOfDayMillis(sessionStartedAt)) "" else " for yesterday",
                )
            } else if (log) {
                TimerStateHolder.feedback.tryEmit("Session under 5 sec discarded")
            } else {
                TimerStateHolder.feedback.tryEmit("Session discarded")
            }
        } finally {
            ticker?.cancel()
            TimerStateHolder.state.value = null
            if (stopService) {
                stopForeground()
                stopSelf()
            }
        }
    }

    /** Restores a persisted running session (e.g. after process death).
     *  A session whose heartbeat has gone stale (service dead too long to be
     *  trusted) is cleared instead of resurrected, so a stale timer can never
     *  fabricate hours of retroactive effort. */
    private suspend fun restore() {
        if (TimerStateHolder.state.value != null) return
        val prefs = timerStore.data.first()
        if (prefs[KEY_ACTIVE] != true) return
        val heartbeat = prefs[KEY_HEARTBEAT] ?: 0L
        if (System.currentTimeMillis() - heartbeat > HEARTBEAT_STALE_MS && prefs[KEY_PAUSED] != true) {
            // Dead session — drop the persisted marker; effort was already
            // unloggable the moment the heartbeat went stale.
            clear()
            return
        }
        val state = TimerStateHolder.TimerState(
            habitId = prefs[KEY_HABIT_ID] ?: -1L,
            habitTitle = prefs[KEY_TITLE] ?: "Practice",
            habitIcon = prefs[KEY_ICON] ?: "meditation",
            limitSeconds = prefs[KEY_LIMIT]?.takeIf { it > 0 }?.toInt(),
            sessionStartedAt = prefs[KEY_SESSION_START] ?: 0L,
            startedAt = prefs[KEY_STARTED_AT] ?: System.currentTimeMillis(),
            elapsedBefore = prefs[KEY_ELAPSED_BEFORE] ?: 0L,
            paused = prefs[KEY_PAUSED] ?: false,
        )
        TimerStateHolder.state.value = state
        loadCardFacts(state.habitId)
        goForeground(state)
        startTicker()
        reapplyDndFromSaved()
    }

    /** Re-enters DND for a restored session using the filter saved at start,
     *  without overwriting it — so pause/resume of a revived session keeps
     *  the original restore point intact. */
    private suspend fun reapplyDndFromSaved() {
        try {
            val settings = com.chiraglabs.meru.settings.SettingsStore(this)
            val dndEnabled = settings.dndDuringFocus.first()
            if (!dndEnabled) return
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val savedFilter = timerStore.data.first()[KEY_PREV_DND_FILTER] ?: return
            if (nm.isNotificationPolicyAccessGranted &&
                nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_PRIORITY
            ) {
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                prevDndFilter = savedFilter.toInt()
            }
        } catch (_: Exception) {}
    }

    // ---- ticker ----

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            var heartbeats = 0
            while (isActive) {
                val state = TimerStateHolder.state.value ?: break
                if (state.limitReached()) {
                    // Serene chime on target reached — plays before logging with the completion notification
                    try { playCompletionChime() } catch (_: Exception) {}
                    finish(log = true)
                    break
                }
                TimerStateHolder.tick.value = System.currentTimeMillis()
                publish(state)
                // Persist a heartbeat every 15s instead of every second: the
                // in-app UI is driven by TimerStateHolder, and session recovery
                // only needs to know the service is still alive.
                if (++heartbeats % 15 == 0) {
                    timerStore.edit { it[KEY_HEARTBEAT] = System.currentTimeMillis() }
                }
                delay(1000)
            }
        }
    }

    // ---- persistence ----

    private suspend fun persist(state: TimerStateHolder.TimerState) {
        timerStore.edit {
            it[KEY_ACTIVE] = true
            it[KEY_HABIT_ID] = state.habitId
            it[KEY_TITLE] = state.habitTitle
            it[KEY_ICON] = state.habitIcon
            it[KEY_LIMIT] = state.limitSeconds?.toLong() ?: -1L
            it[KEY_SESSION_START] = state.sessionStartedAt
            it[KEY_STARTED_AT] = state.startedAt
            it[KEY_ELAPSED_BEFORE] = state.elapsedBefore
            it[KEY_PAUSED] = state.paused
            it[KEY_HEARTBEAT] = System.currentTimeMillis()
        }
    }

    private suspend fun clear() {
        timerStore.edit { it[KEY_ACTIVE] = false }
    }

    // ---- notification ----

    private fun publish(state: TimerStateHolder.TimerState) {
        notify(state, ongoing = true)
    }

    private fun goForeground(state: TimerStateHolder.TimerState) {
        ensureChannel()
        publish(state)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(state),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
    }

    /** Ensures the service is in the foreground regardless of session state. */
    private fun ensureForeground() {
        val state = TimerStateHolder.state.value
        if (state != null) {
            goForeground(state)
        } else {
            ensureChannel()
            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_timer)
                .setContentTitle("Meru")
                .setContentText("Preparing…")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build()
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        }
    }

    private fun stopForeground() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private fun notify(state: TimerStateHolder.TimerState, ongoing: Boolean) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification(state, ongoing))
    }

    /** The live focus card (NotifShade / NotifLock): time left, plan words, progress, Pause and Finish. */
    private fun buildNotification(
        state: TimerStateHolder.TimerState,
        ongoing: Boolean = true,
    ): android.app.Notification {
        val elapsedSec = state.elapsed() / 1000L
        val words = com.chiraglabs.meru.notifications.NotifWords.focus(
            name = state.habitTitle,
            elapsedSec = elapsedSec,
            limitSec = state.limitSeconds,
            paused = state.paused,
            anchor = cardAnchor,
            dndOn = prevDndFilter != null,
        )
        val b = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_timer)
            .setColor(0xFFE8891A.toInt())
            .setContentTitle(words.title)
            .setContentText(words.body)
            .setSubText("Focusing")
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, com.chiraglabs.meru.MainActivity::class.java)
                        .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        .putExtra(com.chiraglabs.meru.MainActivity.EXTRA_HABIT_ID, state.habitId)
                        .putExtra(com.chiraglabs.meru.MainActivity.EXTRA_HABIT_TITLE, state.habitTitle)
                        .putExtra(com.chiraglabs.meru.MainActivity.EXTRA_HABIT_ICON, state.habitIcon),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .addAction(0, if (state.paused) "Resume" else "Pause", actionIntent(if (state.paused) ACTION_RESUME else ACTION_PAUSE))
            .addAction(0, "Finish", actionIntent(ACTION_STOP))
        state.limitSeconds?.let { limit -> b.setProgress(limit, elapsedSec.toInt().coerceAtMost(limit), false) }
        liveUpdate(b, state, elapsedSec, ongoing)
        return b.build()
    }

    /**
     * Meru 0.4 decision 10: on Android 16 the running timer asks to be a Live
     * Update, a chip by the clock and on the lock screen. The chip counts down to
     * the goal (or up, with no goal) on Android's own chronometer, and says
     * Paused while paused. Older phones ignore all of it and keep the card as it is.
     */
    private fun liveUpdate(b: NotificationCompat.Builder, state: TimerStateHolder.TimerState, elapsedSec: Long, ongoing: Boolean) {
        if (!ongoing) return
        b.setRequestPromotedOngoing(true)
        val now = System.currentTimeMillis()
        val limit = state.limitSeconds?.takeIf { it > 0 }
        when {
            state.paused -> b.setShortCriticalText("Paused")
            limit != null && elapsedSec < limit -> b.setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true).setWhen(now + (limit - elapsedSec) * 1000L)
            limit != null -> b.setShortCriticalText("Done")
            else -> b.setShowWhen(true).setUsesChronometer(true).setWhen(now - elapsedSec * 1000L)
        }
    }

    private fun actionIntent(action: String): PendingIntent =
        PendingIntent.getService(
            this,
            action.hashCode(),
            Intent(this, SessionTimerService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun ensureCompletionChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        // Clean up legacy channel id from previous builds.
        if (nm.getNotificationChannel("focus_timer_complete") != null && nm.getNotificationChannel(CHANNEL_ID_COMPLETION) == null) {
            try { nm.deleteNotificationChannel("focus_timer_complete") } catch (_: Exception) {}
        }
        if (nm.getNotificationChannel(CHANNEL_ID_COMPLETION) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID_COMPLETION, "Timer complete", NotificationManager.IMPORTANCE_HIGH)
                    .apply {
                        description = "Timer complete"
                        setShowBadge(true)
                        enableVibration(true)
                        setSound(
                            android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION),
                            android.media.AudioAttributes.Builder()
                                .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build(),
                        )
                    },
            )
        }
    }

    /**
     * Time's up (NotifLock board): "20 min logged · on plan · strength 87",
     * with Done, +5 min (a five-minute sit more) and Again.
     */
    private suspend fun postCompletionNotification(state: TimerStateHolder.TimerState, session: EffortSessionEntity) {
        if (!com.chiraglabs.meru.notifications.NotifPrefs(this).isOn(com.chiraglabs.meru.notifications.NotifKind.TIMES_UP)) return
        com.chiraglabs.meru.notifications.NotifChannels.ensure(this)
        ensureCompletionChannel()
        val day = session.day
        var onPlan = false
        var strength: Int? = null
        runCatching {
            val habits = repo.allHabits.first()
            val habit = habits.firstOrNull { it.id == state.habitId } ?: return@runCatching
            val book = repo.planBook.first()
            val w = book.windowFor(habit, day)
            val startMinute = java.time.Instant.ofEpochMilli(state.sessionStartedAt).atZone(java.time.ZoneId.systemDefault()).toLocalTime().let { it.hour * 60 + it.minute } +
                if (Schedule.startOfDayMillis(state.sessionStartedAt) == day) 0 else 24 * 60
            onPlan = w == null || startMinute in w.startMinute..(w.endMinute)
            val score = com.chiraglabs.meru.data.PlanScore.score(habit, book, repo.completions.first(), repo.effortSessions.first(), day)
            strength = (score.strength * 100).toInt()
        }
        val words = com.chiraglabs.meru.notifications.NotifWords.timesUp(
            state.habitTitle, Math.round(session.minutes).toInt().coerceAtLeast(1), onPlan, strength,
        )
        val nm = getSystemService(NotificationManager::class.java)
        val open = PendingIntent.getActivity(
            this, 99,
            Intent(this, com.chiraglabs.meru.MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(com.chiraglabs.meru.MainActivity.EXTRA_HABIT_ID, state.habitId)
                .putExtra(com.chiraglabs.meru.MainActivity.EXTRA_HABIT_TITLE, state.habitTitle)
                .putExtra(com.chiraglabs.meru.MainActivity.EXTRA_HABIT_ICON, state.habitIcon),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fun startIntent(code: Int, limit: Int): PendingIntent = PendingIntent.getForegroundService(
            this, code,
            Intent(this, SessionTimerService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_HABIT_ID, state.habitId)
                .putExtra(EXTRA_TITLE, state.habitTitle)
                .putExtra(EXTRA_ICON, state.habitIcon)
                .putExtra(EXTRA_LIMIT, limit)
                .putExtra(EXTRA_CLEAR_COMPLETION, true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val done = PendingIntent.getService(
            this, 100,
            Intent(this, SessionTimerService::class.java).setAction(ACTION_DISMISS_COMPLETION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID_COMPLETION)
            .setSmallIcon(R.drawable.ic_timer)
            .setColor(0xFFE8891A.toInt())
            .setContentTitle(words.title)
            .setContentText(words.body)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            // The chime is the app's own (Settings › Focus): the card stays quiet.
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, "Done", done)
            .addAction(0, "+5 min", startIntent(101, 5 * 60))
            .addAction(0, "Again", startIntent(102, state.limitSeconds ?: (25 * 60)))
            .build()
        nm.notify(COMPLETION_ID, notification)
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Focus timer", NotificationManager.IMPORTANCE_LOW)
                    .apply {
                        description = "Running focus sessions"
                        setShowBadge(false)
                    },
            )
        }
    }

    companion object {
        private const val CHANNEL_ID = "focus_timer"
        private const val CHANNEL_ID_COMPLETION = "focus_completion"
        private const val NOTIFICATION_ID = 41
        /** The running session's card, which the master switch leaves alone. */
        const val FOCUS_NOTIFICATION_ID = NOTIFICATION_ID
        private const val COMPLETION_ID = 42
        // Legacy aliases (previous channel id was focus_timer_complete)
        private const val COMPLETION_CHANNEL_ID = CHANNEL_ID_COMPLETION

        /** Time's up's card (Meru's switch-over leaves it in the shade). */
        const val COMPLETION_NOTIFICATION_ID = COMPLETION_ID

        private const val ACTION_START = "com.chiraglabs.meru.timer.START"
        private const val ACTION_PAUSE = "com.chiraglabs.meru.timer.PAUSE"
        private const val ACTION_RESUME = "com.chiraglabs.meru.timer.RESUME"
        private const val ACTION_STOP = "com.chiraglabs.meru.timer.STOP"
        private const val ACTION_CANCEL = "com.chiraglabs.meru.timer.CANCEL"
        private const val ACTION_ADJUST_LIMIT = "com.chiraglabs.meru.timer.ADJUST_LIMIT"
        private const val ACTION_TIMER_EXPIRED = "com.chiraglabs.meru.timer.EXPIRED"
        private const val ACTION_DISMISS_COMPLETION = "com.chiraglabs.meru.timer.DISMISS_COMPLETION"
        private const val EXTRA_CLEAR_COMPLETION = "clear_completion"

        private const val EXTRA_HABIT_ID = "habit_id"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_ICON = "icon"
        private const val EXTRA_LIMIT = "limit"
        const val EXTRA_NOTE = "note"

        private val KEY_ACTIVE = booleanPreferencesKey("active")
        private val KEY_HABIT_ID = longPreferencesKey("habit_id")
        private val KEY_TITLE = stringPreferencesKey("title")
        private val KEY_ICON = stringPreferencesKey("icon")
        private val KEY_LIMIT = longPreferencesKey("limit")
        private val KEY_SESSION_START = longPreferencesKey("session_start")
        private val KEY_STARTED_AT = longPreferencesKey("started_at")
        private val KEY_ELAPSED_BEFORE = longPreferencesKey("elapsed_before")
        private val KEY_PAUSED = booleanPreferencesKey("paused")
        private val KEY_HEARTBEAT = longPreferencesKey("heartbeat")
        private val KEY_PREV_DND_FILTER = longPreferencesKey("prev_dnd_filter")

        /**
         * A live service writes the heartbeat every 15s; a session with no
         * heartbeat in the last 90s is treated as gone (process killed, app
         * force-stopped). Recovery relies on this so a dead session is never
         * treated as still running.
         */
        private const val HEARTBEAT_STALE_MS = 90_000L

        /**
         * Starts a focus session. [limitSeconds] is the countdown length in
         * seconds (second-level precision); null = open-ended.
         */
        fun start(context: Context, habitId: Long, title: String, icon: String, limitSeconds: Int?) {
            val intent = Intent(context, SessionTimerService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_HABIT_ID, habitId)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_ICON, icon)
                .putExtra(EXTRA_LIMIT, limitSeconds ?: -1)
            try {
                androidx.core.content.ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                // Voice can ask Meru to start a timer while Meru is in the background (Meru Live's
                // voice door, or the screen off): Android 12+ refuses a direct foreground start.
                // Starting from an alarm is the user-requested exemption; retry through one now.
                android.util.Log.i("SessionTimerService", "Starting focus session through an alarm: ${e.javaClass.simpleName}")
                startViaAlarm(context, intent)
            }
        }

        /** Start the session from an exact alarm, the one background start Android allows. */
        private fun startViaAlarm(context: Context, intent: Intent) {
            try {
                val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                if (!am.canScheduleExactAlarms()) {
                    android.util.Log.w("SessionTimerService", "Couldn't start focus session in the background: exact alarms are off")
                    return
                }
                val pi = PendingIntent.getForegroundService(
                    context, 43, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, android.os.SystemClock.elapsedRealtime() + 80, pi)
            } catch (e: Exception) {
                android.util.Log.e("SessionTimerService", "Failed to start focus session via exact alarm", e)
            }
        }

        fun pause(context: Context) = send(context, ACTION_PAUSE)
        fun resume(context: Context) = send(context, ACTION_RESUME)

        /**
         * Adjusts the running session's countdown limit in place (seconds);
         * the elapsed time is preserved. No-op when no session is running.
         */
        fun adjustLimit(context: Context, habitId: Long, title: String, icon: String, limitSeconds: Int) {
            try {
                androidx.core.content.ContextCompat.startForegroundService(
                    context,
                    Intent(context, SessionTimerService::class.java)
                        .setAction(ACTION_ADJUST_LIMIT)
                        .putExtra(EXTRA_HABIT_ID, habitId)
                        .putExtra(EXTRA_TITLE, title)
                        .putExtra(EXTRA_ICON, icon)
                        .putExtra(EXTRA_LIMIT, limitSeconds),
                )
            } catch (e: Exception) {
                android.util.Log.e("SessionTimerService", "Failed to adjust timer limit", e)
            }
        }
        fun stop(context: Context, note: String = "") {
            try {
                androidx.core.content.ContextCompat.startForegroundService(
                    context,
                    Intent(context, SessionTimerService::class.java)
                        .setAction(ACTION_STOP)
                        .putExtra(EXTRA_NOTE, note),
                )
            } catch (e: Exception) {
                android.util.Log.e("SessionTimerService", "Failed to stop timer", e)
            }
        }
        fun cancel(context: Context) = send(context, ACTION_CANCEL)

        private fun send(context: Context, action: String) {
            try {
                androidx.core.content.ContextCompat.startForegroundService(
                    context,
                    Intent(context, SessionTimerService::class.java).setAction(action),
                )
            } catch (e: Exception) {
                android.util.Log.e("SessionTimerService", "Failed to send $action to timer service", e)
            }
        }

        /**
         * Recovers a DND state orphaned by a process kill mid-session (the
         * service never got onDestroy). Called once at app start: if the
         * saved previous filter exists but no session is running, restore it.
         */
        suspend fun recoverOrphanedDnd(context: Context) {
            try {
                val prefs = context.timerStore.data.first()
                val saved = prefs[KEY_PREV_DND_FILTER] ?: return
                val heartbeat = prefs[KEY_HEARTBEAT] ?: 0L
                val isSessionAlive = prefs[KEY_ACTIVE] == true && (System.currentTimeMillis() - heartbeat <= HEARTBEAT_STALE_MS)
                // A live session (even one not yet restored into this process's
                // state) must keep its DND filter — only an orphaned filter
                // left behind by a dead session gets restored.
                if (isSessionAlive) return
                val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (notificationManager.isNotificationPolicyAccessGranted) {
                    notificationManager.setInterruptionFilter(saved.toInt())
                }
                context.timerStore.edit { it.remove(KEY_PREV_DND_FILTER) }
            } catch (_: Exception) {}
        }
    }
}
