package com.chiraglabs.meru

import android.app.Application
import androidx.work.Configuration
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.notifications.NotificationScheduler
import com.chiraglabs.meru.settings.SettingsStore
import com.chiraglabs.meru.timer.DailyGoalStore
import com.chiraglabs.meru.timer.SessionTimerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.withIndex
import kotlinx.coroutines.launch

class MeruApp : Application(), Configuration.Provider {

    /** Lives as long as the process: start-up jobs and the tables screens share. */
    internal val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database: AppDatabase by lazy { AppDatabase.get(this) }
    val repository: Repository by lazy { Repository(database, appScope) }
    val settings: SettingsStore by lazy { SettingsStore(this) }
    val dailyGoalStore: DailyGoalStore by lazy { DailyGoalStore(this) }
    val notifications: NotificationScheduler by lazy { NotificationScheduler(this) }
    val googleCalendar: com.chiraglabs.meru.calendar.GoogleCalendar by lazy {
        com.chiraglabs.meru.calendar.GoogleCalendar(this, com.chiraglabs.meru.calendar.CalendarChoices(noBackupFilesDir.resolve("google_calendars.json")) { com.chiraglabs.meru.voice.VoiceCalendar.noneShown(this) })
    }
    val planHours: com.chiraglabs.meru.plan.PlanHours by lazy { com.chiraglabs.meru.plan.PlanHours(noBackupFilesDir.resolve("plan.json")) }
    val planDesk: com.chiraglabs.meru.plan.PlanDesk by lazy {
        com.chiraglabs.meru.plan.PlanDesk(repository, googleCalendar, planHours, running = {
            com.chiraglabs.meru.timer.TimerStateHolder.state.value?.let { t ->
                com.chiraglabs.meru.plan.Running(t.habitId, t.habitTitle, t.limitSeconds?.let { ((it * 1000L - t.elapsed()).coerceAtLeast(0) / 60_000L).toInt() })
            }
        })
    }
    /** Following a new calendar, from a link to a yes. Its steps outlast a rotation, but not Meru being closed. */
    val follow: com.chiraglabs.meru.ui.calendar.Follow by lazy {
        val look = com.chiraglabs.meru.calendar.FeedLook()
        com.chiraglabs.meru.ui.calendar.Follow(googleCalendar, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), open = look::open)
    }
    /** Dates voice found, to look at before they are added once. */
    val datesDesk by lazy { com.chiraglabs.meru.live.DatesDesk() }
    val datesAnswer by lazy {
        com.chiraglabs.meru.ui.calendar.DatesAnswer(datesDesk, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) { com.chiraglabs.meru.live.Voice.of(this).addDates() }
    }
    val calendarEditor: com.chiraglabs.meru.calendar.CalendarEditor by lazy { com.chiraglabs.meru.calendar.CalendarEditor(this, googleCalendar) }
    val eventReminders: com.chiraglabs.meru.calendar.EventReminders by lazy {
        com.chiraglabs.meru.calendar.EventReminders(noBackupFilesDir.resolve("event_reminders.json"))
    }
    val eventRinger: com.chiraglabs.meru.notifications.EventRinger by lazy {
        com.chiraglabs.meru.notifications.EventRinger(this, googleCalendar, eventReminders) { r, calendar, news ->
            com.chiraglabs.meru.notifications.HabitNotifier.event(this, r.event, calendar, news)
        }
    }
    val appUpdateHelper: com.chiraglabs.meru.update.InAppUpdateHelper by lazy {
        com.chiraglabs.meru.update.InAppUpdateHelper(this)
    }

    /** WorkManager starts on first use (automatic backup), not with every process. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    /** The phone's dark mode changed: a widget on the System appearance follows. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        com.chiraglabs.meru.widget.DayWidget.refreshAsync(this)
        com.chiraglabs.meru.widget.TaskWidget.refreshAsync(this)
        com.chiraglabs.meru.widget.TasksWidget.refreshAsync(this)
        com.chiraglabs.meru.widget.HabitsWidget.refreshAsync(this)
        com.chiraglabs.meru.widget.CalendarWidget.refreshAsync(this)
    }

    // Runs for every process start, alarms and boot included, so it does only
    // what those need: notification channels and today's alarms. The Play
    // update check waits for the app to be on screen (MainActivity.onResume).
    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    override fun onCreate() {
        super.onCreate()
        // Voice inside Meru: it opens Meru itself, and reaches this Meru's data directly (no voice door, no update of its own).
        com.chiraglabs.meru.live.LiveHost.open = VoiceEntry::intent
        com.chiraglabs.meru.live.LiveHost.findMeru = { com.chiraglabs.meru.voice.LocalMeru(this) to "Connected to Meru." }
        com.chiraglabs.meru.notifications.NotifChannels.ensure(this)
        notifications.rescheduleAll()

        val scope = appScope

        // Before Meru's own calendar can ask for the same permission, note whether Live already had it.
        scope.launch {
            com.chiraglabs.meru.voice.VoiceCalendar.settle(this@MeruApp)
            // Closed with the chooser still open, before anything was picked.
            if (googleCalendar.choices.state.value.calendars.isEmpty()) com.chiraglabs.meru.voice.VoiceCalendar.noneShown(this@MeruApp)
        }

        // A process kill mid-session can orphan Do-Not-Disturb; restore the
        // saved filter before anything else touches notification policy.
        scope.launch { SessionTimerService.recoverOrphanedDnd(this@MeruApp) }

        // Room v18 moved the weekly intention into weekly_focus; carry over
        // the one still in settings, once.
        scope.launch {
            val legacy = settings.legacyWeeklyIntention.first()
            if (legacy.isNotEmpty() && repository.adoptLegacyWeeklyIntention(legacy)) {
                settings.clearLegacyWeeklyIntention()
            }
        }

        scope.launch { repository.sanitizeEffortSessions() }

        // Fresh reminders: any habit, completion (app UI, notification quick
        // actions, timer) or task change re-arms today's alarms. Watches the
        // tables' invalidations, so nothing is read until a reschedule runs.
        scope.launch {
            database.invalidationTracker
                .createFlow("habits", "habit_completions", "tasks", "plan_overrides", emitInitialState = false)
                .debounce(1000)
                .collect { notifications.rescheduleAll() }
        }

        // The home-screen widget: any change to the day redraws it. Reads nothing
        // while no widget is placed.
        scope.launch {
            kotlinx.coroutines.delay(1_500)
            merge(
                database.invalidationTracker
                    .createFlow(
                        "habits", "habit_completions", "tasks", "count_events", "plan_overrides",
                        "rest_days", "moments", "habit_plan_versions", emitInitialState = true,
                    ).map { },
                com.chiraglabs.meru.timer.TimerStateHolder.state.map { it?.habitId }.distinctUntilChanged().drop(1).map { },
            ).debounce(500).collect {
                com.chiraglabs.meru.widget.DayWidget.refresh(this@MeruApp)
                com.chiraglabs.meru.widget.HabitsWidget.refresh(this@MeruApp)
                com.chiraglabs.meru.widget.CalendarWidget.refresh(this@MeruApp)
            }
        }

        // Android closed Meru in the middle of a call: the call's widget still shows a red button. It draws what
        // is so, a call that a tap has just started included.
        scope.launch {
            kotlinx.coroutines.delay(3_000)
            runCatching { com.chiraglabs.meru.live.LiveWidget.refresh(this@MeruApp) }
        }

        // Every widget, and the launcher's previews of them, in Meru's Appearance.
        scope.launch {
            kotlinx.coroutines.delay(1_500)
            combine(settings.darkModeOption, settings.darkScheduleOn, settings.darkScheduleOff, ::Triple).distinctUntilChanged().withIndex()
                // Meru just started: the widgets are drawn by the lines around this one anyway.
                .collectLatest { com.chiraglabs.meru.widget.WidgetTheme.changed(this@MeruApp, redraw = it.index > 0) }
        }

        // The Calendar widget shows Google's events too: other calendars picked, or a change in one, redraws it.
        scope.launch {
            googleCalendar.choices.state
                .flatMapLatest { if (it.calendars.isEmpty()) flowOf(Unit) else googleCalendar.changes.onStart { emit(Unit) } }
                .drop(1)
                .collect { com.chiraglabs.meru.widget.CalendarWidget.refresh(this@MeruApp) }
        }

        // Reminders for events Meru can only see: one set or taken away, a calendar hidden, or a change in
        // one looks at them all again, now and when Meru isn't running.
        scope.launch {
            merge(
                eventReminders.state.map { },
                googleCalendar.choices.state.map { it.calendars }.distinctUntilChanged().flatMapLatest { if (it.isEmpty()) flowOf(Unit) else googleCalendar.changes.onStart { emit(Unit) } },
            ).debounce(300).collect {
                runCatching { eventRinger.check() }
                com.chiraglabs.meru.widget.CalendarWatch.keep(this@MeruApp)
            }
        }

        // Task and Tasks widgets: any change to a task redraws them. A second's wait
        // lets a ticked item sit struck through where it was before it moves (boards 2, 4).
        scope.launch {
            kotlinx.coroutines.delay(1_500)
            merge(
                database.invalidationTracker.createFlow("tasks", emitInitialState = true).map { },
            ).debounce(1_000).collect {
                com.chiraglabs.meru.widget.TaskWidget.refresh(this@MeruApp)
                com.chiraglabs.meru.widget.TasksWidget.refresh(this@MeruApp)
            }
        }

        // Automatic backup: keep the nightly job in step with Settings › Backup.
        scope.launch { com.chiraglabs.meru.backup.AutoBackup.schedule(this@MeruApp) }

        // Share sheet targets: Add task, plus Save for the practices last
        // saved for; re-published when a practice is renamed or archived.
        scope.launch {
            repository.watched.habits
                .map { list -> list.map { Triple(it.id, it.title, it.colorKey to it.icon) } }
                .distinctUntilChanged()
                .collect { com.chiraglabs.meru.share.ShareShortcuts.refresh(this@MeruApp) }
        }

        // Task accomplishment retention: opt-in trim (0 = keep forever).
        // Runs on every emission of the setting — covering app start AND live
        // changes — so a day-granular sweep needs no background jobs.
        scope.launch {
            settings.trimCompletionHistoryDays.collect { days ->
                repository.trimTaskCompletionHistory(days)
            }
        }
    }
}
