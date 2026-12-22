package com.chiraglabs.meru

import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.chiraglabs.meru.ui.MeruApp

/** The calendar link of a “subscribe” tap on a site. Not the same one again when Meru comes back from Recents. */
internal fun feedLinkOf(i: android.content.Intent?): String? = i
    ?.takeIf { it.action == android.content.Intent.ACTION_VIEW && it.flags and android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0 }
    ?.data?.takeIf { it.scheme?.lowercase() in setOf("webcal", "webcals") }?.toString()?.take(4_000)

class MainActivity : ComponentActivity() {

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            (application as MeruApp).notifications.rescheduleAll()
        }

    private var openHabitIdState by mutableLongStateOf(-1L)
    private var openHabitTitleState by mutableStateOf<String?>(null)
    private var openHabitIconState by mutableStateOf<String?>(null)
    private var openTabState by mutableStateOf<String?>(null)
    private var openBackfillDayState by mutableStateOf<Long?>(null)
    private var openPlanDayState by mutableStateOf<Long?>(null)
    /** Meru's quick add, handed over: Tasks opens its task editor with what was typed. */
    private var newTaskState by mutableStateOf<com.chiraglabs.meru.ui.tasks.QuickState?>(null)
    /** A widget's task, opened in its editor on the Tasks tab. */
    private var openTaskState by mutableStateOf<Long?>(null)
    /** The Calendar widget's day, opened on the Calendar tab. */
    private var openCalendarDayState by mutableStateOf<Long?>(null)
    private var openCalendarItemState by mutableStateOf<String?>(null)
    /** The voice widget or its notification asked to talk. */
    private var talkState by mutableStateOf(false)
    /** Bumped on every incoming intent so consumers can re-run even when the
     *  extras are identical to the previous tap (same-habit reminder again). */
    private var intentEpochState by mutableLongStateOf(0L)

    /** Fills the link in and opens nothing: that's for the person to tap. */
    private fun takeFeedLink(i: android.content.Intent) {
        feedLinkOf(i)?.let { (application as MeruApp).follow.tapped(it) }
        if (i.action == android.content.Intent.ACTION_VIEW) i.data = null
    }

    private fun syncIntentExtras(i: android.content.Intent?) {
        openHabitIdState = i?.getLongExtra(EXTRA_HABIT_ID, -1L) ?: -1L
        openHabitTitleState = i?.getStringExtra(EXTRA_HABIT_TITLE)
        openHabitIconState = i?.getStringExtra(EXTRA_HABIT_ICON)
        openTabState = i?.getStringExtra(EXTRA_OPEN_TAB)
        openBackfillDayState = i?.getLongExtra(EXTRA_BACKFILL_DAY, -1L)?.takeIf { it > 0L }
        openPlanDayState = i?.getLongExtra(EXTRA_PLAN_DAY, -1L)?.takeIf { it > 0L }
        newTaskState = newTaskOf(i)
        openTaskState = i?.getLongExtra(EXTRA_OPEN_TASK, -1L)?.takeIf { it > 0L }
        openCalendarDayState = i?.getLongExtra(EXTRA_CALENDAR_DAY, -1L)?.takeIf { it > 0L }
        openCalendarItemState = i?.getStringExtra(EXTRA_CALENDAR_ITEM)
        // Once only: a rotation re-reads the intent and must not open the editor again.
        i?.removeExtra(EXTRA_NEW_TASK_TEXT)
        i?.removeExtra(EXTRA_OPEN_TASK)
        i?.removeExtra(EXTRA_CALENDAR_DAY)
        i?.removeExtra(EXTRA_CALENDAR_ITEM)
        talkState = VoiceEntry.asksToTalk(i)
        if (talkState) i?.action = null
        // Debug builds only: post any notification now, for checking the shade without waiting for its time.
        if (BuildConfig.DEBUG && i != null) {
            val ctx = applicationContext
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                if (i.hasExtra("debug_nudge")) {
                    com.chiraglabs.meru.notifications.HabitNotifier.nudge(
                        ctx, i.getLongExtra("debug_nudge", -1L),
                        i.getIntExtra("debug_step", -1).takeIf { it >= 0 },
                        i.getIntExtra("debug_dist", -1).takeIf { it >= 0 },
                        silent = true,
                    )
                }
                if (i.hasExtra("debug_morning")) com.chiraglabs.meru.notifications.HabitNotifier.morningCheckIn(ctx)
                if (i.hasExtra("debug_evening")) com.chiraglabs.meru.notifications.HabitNotifier.eveningPlan(ctx)
                if (i.hasExtra("debug_lookback")) com.chiraglabs.meru.notifications.HabitNotifier.lookBack(ctx)
                if (i.hasExtra("debug_share_sheet")) {
                    // Android's real share sheet with a test link, to see the app's direct targets.
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(android.content.Intent.EXTRA_SUBJECT, "The 20-page rule")
                        .putExtra(android.content.Intent.EXTRA_TEXT, "https://example.com/20-page-rule")
                    startActivity(android.content.Intent.createChooser(send, null))
                }
                if (i.hasExtra("debug_digest")) {
                    val today = com.chiraglabs.meru.data.Schedule.startOfDayMillis(System.currentTimeMillis())
                    val late = com.chiraglabs.meru.data.AppDatabase.get(ctx).taskDao().observeAll().first()
                        .filter { t -> com.chiraglabs.meru.notifications.ReminderPolicy.taskFireAt(t)?.let { it < today } == true }
                    com.chiraglabs.meru.notifications.HabitNotifier.overdueDigest(ctx, late)
                }
                if (i.hasExtra("debug_task")) {
                    com.chiraglabs.meru.data.AppDatabase.get(ctx).taskDao().getById(i.getLongExtra("debug_task", -1L))
                        ?.let { com.chiraglabs.meru.notifications.HabitNotifier.taskDue(ctx, it) }
                }
            }
            if (i.hasExtra("debug_short_timer")) {
                val id = i.getLongExtra("debug_short_timer", -1L)
                com.chiraglabs.meru.timer.SessionTimerService.start(ctx, id, i.getStringExtra("debug_title") ?: "Test", "meditation", i.getIntExtra("debug_seconds", 10))
            }
        }
        // The voice card's states on a pretend day: no key, no connection, nothing saved.
        if (BuildConfig.DEBUG && i?.hasExtra("debug_voice") == true) com.chiraglabs.meru.live.Voice.of(this).preview()
        if (BuildConfig.DEBUG && i?.hasExtra("debug_update") == true) {
            (application as? MeruApp)?.appUpdateHelper?.simulateUpdateAvailableForTesting()
        }
        intentEpochState++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Start reading settings now, in parallel with building the UI that waits on them.
        lifecycleScope.launch { (application as MeruApp).settings.preload() }
        enableEdgeToEdge()
        // Ask on a fresh launch only, not again on every rotation or theme change,
        // and never before onboarding: its Reminders step asks in context.
        if (savedInstanceState == null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            lifecycleScope.launch {
                if ((application as MeruApp).settings.onboarded.first() == true) {
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
        // Rebuilt on the same intent: that link was asked about already.
        if (savedInstanceState == null) takeFeedLink(intent)
        syncIntentExtras(intent)
        // Rebuilt after Android closed Meru in the background: the old tap isn't a new one.
        if (savedInstanceState != null) talkState = false
        setContent {
            // MeruApp applies its own settings-driven MeruTheme — a wrapper
            // here would be a second, conflicting source of theme truth.
            MeruApp(
                openHabitId = openHabitIdState.takeIf { it > 0L },
                openHabitTitle = openHabitTitleState,
                openHabitIcon = openHabitIconState,
                openTab = openTabState,
                openBackfillDay = openBackfillDayState,
                openPlanDay = openPlanDayState,
                newTask = newTaskState,
                onNewTaskShown = { newTaskState = null },
                openTask = openTaskState,
                onOpenTaskShown = { openTaskState = null },
                openCalendarDay = openCalendarDayState,
                onOpenCalendarDayShown = { openCalendarDayState = null; openCalendarItemState = null },
                openCalendarItem = openCalendarItemState,
                talk = talkState,
                onTalkShown = { talkState = false },
                intentEpoch = intentEpochState,
                forceOnboarding = BuildConfig.DEBUG && intent?.hasExtra("debug_onboarding") == true,
                forceWhatsNew = BuildConfig.DEBUG && intent?.hasExtra("debug_whats_new") == true,
            )
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeFeedLink(intent)
        syncIntentExtras(intent)
    }

    /** The phone stays awake while you talk. Also how the voice session knows which screen shows it. */
    private val keepAwake: (Boolean) -> Unit = { on ->
        val flag = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (on) window.addFlags(flag) else window.clearFlags(flag)
    }

    override fun onStart() {
        super.onStart()
        com.chiraglabs.meru.live.Voice.of(this).shownOn(keepAwake)
    }

    override fun onStop() {
        val voice = com.chiraglabs.meru.live.Voice.of(this)
        val showing = voice.leftBy(keepAwake)
        // Leaving Meru ends a session it started. Not one from the widget, and not when the
        // screen only went dark against your ear or Meru is being redrawn.
        val atEar = voice.sound == "earpiece" && !getSystemService(android.os.PowerManager::class.java).isInteractive
        if (showing && voice.on && !voice.fromWidget && !atEar && !isChangingConfigurations) voice.end()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // After the frame being drawn now, so a cold start never waits on Play.
        window.decorView.post { (application as? MeruApp)?.appUpdateHelper?.checkForUpdate() }
    }

    // Play's in-app update still reports back here (startUpdateFlowForResult).
    @Suppress("DEPRECATION")
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == com.chiraglabs.meru.update.InAppUpdateHelper.UPDATE_REQUEST_CODE) {
            // Re-sync after the Play update flow: the user may have cancelled,
            // or a flexible download may now be complete and awaiting restart.
            (application as? MeruApp)?.appUpdateHelper?.checkForUpdate()
        }
    }

    companion object {
        const val EXTRA_HABIT_ID = "open_habit_id"
        const val EXTRA_HABIT_TITLE = "open_habit_title"
        const val EXTRA_HABIT_ICON = "open_habit_icon"
        const val EXTRA_OPEN_TAB = "open_tab"
        const val EXTRA_BACKFILL_DAY = "open_backfill_day"
        const val EXTRA_PLAN_DAY = "open_plan_day"
        const val EXTRA_NEW_TASK_TEXT = "new_task_text"
        /** With [EXTRA_OPEN_TAB] "tasks": that task's editor opens (a widget's row or title). */
        const val EXTRA_OPEN_TASK = "open_task"
        /** With [EXTRA_OPEN_TAB] "calendar": Calendar opens on that day (start of day, millis). */
        const val EXTRA_CALENDAR_DAY = "open_calendar_day"
        /** With it: the widget row to open there (its key), or CalendarWidget.ADD or ACCESS. */
        const val EXTRA_CALENDAR_ITEM = "open_calendar_item"
        private const val EXTRA_NEW_TASK_KEEP = "new_task_keep"
        private const val EXTRA_NEW_TASK_PICKED = "new_task_picked"
        private const val EXTRA_NEW_TASK_DAY = "new_task_day"
        private const val EXTRA_NEW_TASK_MINUTE = "new_task_minute"
        private const val EXTRA_NEW_TASK_REMIND = "new_task_remind"
        private const val EXTRA_NEW_TASK_HIGH = "new_task_high"

        /** Meru's "Notes, checklist and more in Meru": what was typed, for the task editor. */
        fun putNewTask(i: android.content.Intent, q: com.chiraglabs.meru.ui.tasks.QuickState): android.content.Intent = i
            .putExtra(EXTRA_NEW_TASK_TEXT, q.text)
            .putExtra(EXTRA_NEW_TASK_KEEP, q.keep)
            .putExtra(EXTRA_NEW_TASK_PICKED, q.picked != null)
            .putExtra(EXTRA_NEW_TASK_DAY, q.picked?.day?.toEpochDay() ?: Long.MIN_VALUE)
            .putExtra(EXTRA_NEW_TASK_MINUTE, q.picked?.minute ?: -1)
            .putExtra(EXTRA_NEW_TASK_REMIND, when (q.remind) { null -> -1; true -> 1; false -> 0 })
            .putExtra(EXTRA_NEW_TASK_HIGH, q.high)

        private fun newTaskOf(i: android.content.Intent?): com.chiraglabs.meru.ui.tasks.QuickState? {
            val text = i?.getStringExtra(EXTRA_NEW_TASK_TEXT) ?: return null
            val picked = if (!i.getBooleanExtra(EXTRA_NEW_TASK_PICKED, false)) null else com.chiraglabs.meru.ui.tasks.TaskDraft(
                day = i.getLongExtra(EXTRA_NEW_TASK_DAY, Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE }?.let(java.time.LocalDate::ofEpochDay),
                minute = i.getIntExtra(EXTRA_NEW_TASK_MINUTE, -1).takeIf { it >= 0 },
            )
            return com.chiraglabs.meru.ui.tasks.QuickState(
                text = text,
                keep = i.getBooleanExtra(EXTRA_NEW_TASK_KEEP, false),
                picked = picked,
                remind = when (i.getIntExtra(EXTRA_NEW_TASK_REMIND, -1)) { 1 -> true; 0 -> false; else -> null },
                high = i.getBooleanExtra(EXTRA_NEW_TASK_HIGH, false),
            )
        }
    }
}
