package com.chiraglabs.meru.meru

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Meru's loop: read the day, decide, post the card, arm one alarm for the
 * next look (Engine board: "One function decides. One card shows it. One
 * alarm wakes it."). Runs one at a time, so the newest state always wins.
 */
object Meru {

    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The one alarm's request code, beside the scheduler's daily ones (4_000 to 4_004). */
    const val ALARM_CODE = 4_010
    const val ACTION_WAKE = "com.chiraglabs.meru.meru.WAKE"

    /**
     * Decides and posts. [change] edits Meru's memory first (Later, Not
     * today, Tuck), under the same lock, so a refresh can't lose it.
     */
    suspend fun refresh(context: Context, change: ((MeruMemory) -> MeruMemory)? = null): Long? = mutex.withLock {
        val app = context.applicationContext
        val prefs = MeruPrefs(app)
        // "All notifications" off in Settings: no Meru card either (Gap check).
        if (!prefs.isOn() || !com.chiraglabs.meru.notifications.NotifPrefs(app).master.first()) {
            // The service holds the card: let it go first, or the card can't be taken away.
            // A turn-off still under way slides the bead away itself in a moment.
            if (!turningOff) MeruBead.putAway(app, keepCard = false)
            MeruSignals.listen(app, wanted = false)
            // Nothing reads the app in front while Meru is off.
            MeruPauses.stop()
            stopDeadline()
            MeruNotifier.cancel(app)
            cancelAlarm(app)
            com.chiraglabs.meru.ui.meru.MeruTile.changed(app)
            return@withLock null
        }
        if (change != null) prefs.updateMemory(change)
        // The tile shows tucked or out; a tuck can also end by its alarm, with no change here.
        com.chiraglabs.meru.ui.meru.MeruTile.changed(app)
        if (change != null) MeruNotifier.releaseHold()
        if (MeruNotifier.holding()) {
            // An Undo card is showing: come back when its 10 s are up.
            armReal(app, MeruNotifier.holdUntil + 500, exact = true)
            // 0.3: the bead and the day card show what you just did at once (the gold, the chain,
            // the struck-through row); only the shade's Undo card waits.
            if (MeruBead.canShow(app)) {
                val loaded = withFront(app, prefs, MeruSource.load(app))
                val frame = MeruEngine.decide(loaded.inputs, prefs.memory())
                prefs.setMemory(frame.memory)
                runCatching { MeruBead.post(app, loaded, frame) }
            }
            return@withLock null
        }
        val loaded = withFront(app, prefs, MeruSource.load(app))
        val frame = MeruEngine.decide(loaded.inputs, prefs.memory())
        prefs.setMemory(frame.memory)
        afterDecide(app, prefs, loaded, frame)
        MeruNotifier.post(app, loaded, frame)
        // 0.3: the bead shows the same decision, or goes away when it can't show.
        runCatching { MeruBead.post(app, loaded, frame) }
        val offset = loaded.inputs.now - System.currentTimeMillis()
        if (frame.peek != null) {
            // The peek settles back to the shade's buttons, quietly, a few seconds on.
            // The caller waits that long and looks again; the alarm is only a backup.
            armReal(app, minOf(frame.nextWakeAt - offset, System.currentTimeMillis() + MeruNotifier.SETTLE_MS + 30_000L), exact = true)
            MeruNotifier.SETTLE_MS
        } else {
            armReal(app, frame.nextWakeAt - offset, exact = frame.exact)
            null
        }
    }

    /**
     * 0.4: while a bloom waits for a pause, watch for you leaving the app in
     * front (Usage access); the first time one waits without it, the card asks once.
     */
    private suspend fun afterDecide(app: Context, prefs: MeruPrefs, loaded: MeruSource.Loaded, frame: MeruFrame) {
        val waiting = loaded.inputs.bead && frame.memory.waitingSince > 0L
        // Meru's clock may run ahead in the dev app: the watch and the deadline run on the wall clock.
        val offset = loaded.inputs.now - System.currentTimeMillis()
        val sinceWall = if (waiting) frame.memory.waitingSince - offset else 0L
        MeruPauses.watch(app, sinceWall, frontNow = loaded.front)
        armDeadline(app, if (waiting) sinceWall + MeruEngine.PAUSE_WAIT_MINUTES * 60_000L else 0L)
        if (waiting && !MeruPauses.granted(app)) {
            // Screens04 board 4 names what waited, even once it's kept or no longer leads.
            val name = frame.waitingKeys.firstNotNullOfOrNull { k -> loaded.inputs.items.firstOrNull { it.key == k }?.title }
            prefs.setUsageAskDue(name)
        }
    }

    /**
     * 0.4: the app in front is read only when something would bloom now, or one
     * already waits (Main board: "Meru checks only while it is holding a bloom").
     * Otherwise it is not read at all, and nothing tucks for it.
     */
    private suspend fun withFront(app: Context, prefs: MeruPrefs, loaded: MeruSource.Loaded): MeruSource.Loaded {
        val i = loaded.inputs
        if (!i.bead || AppInFront.shown.value || !MeruPauses.granted(app)) return loaded
        if (!MeruEngine.wouldBloom(i, prefs.memory())) return loaded
        val f = MeruPauses.readNow(app, MeruPauses.tuckList(app, prefs.tuckApps.first()))
        return loaded.copy(inputs = i.copy(atRest = f.atRest, tuckApp = f.tuckApp), front = f.pkg)
    }

    // ── The pause deadline, in process ───────────────────────────────

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var deadlineRun: Runnable? = null

    /**
     * Beside the exact alarm (or setAndAllowWhileIdle without exact alarms): while
     * Meru's service keeps the process up, the 10 minutes hold to the second.
     */
    private fun armDeadline(app: Context, atWall: Long) {
        main.post {
            deadlineRun?.let { main.removeCallbacks(it) }
            deadlineRun = null
            // Already past (a hold for the screen, a call, a tuck or DND outlived the 10 minutes):
            // this refresh is the one the deadline asked for; arming again would loop every 250 ms.
            if (atWall <= System.currentTimeMillis()) return@post
            val r = Runnable { deadlineRun = null; refreshAsync(app) }
            deadlineRun = r
            main.postDelayed(r, (atWall - System.currentTimeMillis()).coerceAtLeast(0L) + 250L)
        }
    }

    private fun stopDeadline() {
        main.post {
            deadlineRun?.let { main.removeCallbacks(it) }
            deadlineRun = null
        }
    }

    /**
     * Hands every reminder to Meru, or gives them back. On: the old alarms and
     * cards clear and the card appears. Off: the card goes, today's reminders
     * come back, and what already passed counts as sent.
     */
    suspend fun setOn(context: Context, on: Boolean) {
        val app = context.applicationContext
        val scheduler = (app as com.chiraglabs.meru.MeruApp).notifications
        MeruPrefs(app).setOn(on)
        if (on) {
            // Turned back on while the last off was still putting it away: that stops first,
            // so none of its steps undo the Meru that is starting now.
            offJob?.let { it.cancel(); it.join() }
            offJob = null
            scheduler.forgetMeruCleared()
            MeruNotifier.forgetLastPosted(app)
            scheduler.rescheduleAll()
        } else {
            // Returns once the switch is written; the page can leave at once while
            // the bead slides away and the reminders come back (that took 0.3 s+).
            offJob?.cancel()
            offJob = scope.launch { turnOff(app, scheduler) }
        }
    }

    /** The off steps still running in the background, if any. */
    @Volatile
    private var offJob: kotlinx.coroutines.Job? = null

    /** True while a turn-off is still putting Meru away (its bead slide hasn't started yet). */
    val turningOff: Boolean get() = offJob?.isActive == true

    /**
     * The page leaving takes this long (its pop: a 220 ms fade back in): the bead's
     * 180 ms slide waits for it, so the two don't share frames (it ran at 60 Hz).
     */
    internal const val OFF_SLIDE_AFTER_MS = 240L

    /**
     * Meru off, step by step. Each step on its own, so one failing doesn't leave the
     * card or the alarm beside the reminders coming back; and each only while Meru
     * is still off, so a quick turn back on is never undone.
     */
    private suspend fun turnOff(app: Context, scheduler: com.chiraglabs.meru.notifications.NotificationScheduler) {
        kotlinx.coroutines.delay(OFF_SLIDE_AFTER_MS)
        for (step in offSteps(app, scheduler)) {
            if (MeruPrefs.isOnNow(app)) return
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            runCatching { step() }
        }
    }

    private fun offSteps(app: Context, scheduler: com.chiraglabs.meru.notifications.NotificationScheduler): List<suspend () -> Unit> = listOf(
        { MeruBead.putAway(app, keepCard = false, slide = true) },
        { MeruSignals.listen(app, wanted = false) },
        { MeruPauses.stop(); stopDeadline() },
        { MeruNotifier.cancel(app) },
        { cancelAlarm(app) },
        { scheduler.markPassedAsSent() },
        { scheduler.rescheduleAll() },
    )

    /**
     * Refreshes, and if that peeked, has the card settle a few seconds on.
     * The wait runs in WorkManager, never inside a broadcast: a notification
     * button's broadcast has only 10 s before Android calls it stuck.
     */
    suspend fun update(context: Context, change: ((MeruMemory) -> MeruMemory)? = null) {
        val settle = refresh(context, change) ?: return
        MeruFollowUp.after(context, settle)
    }

    /** "Send a test peek": the card shows itself now, silently, then settles as usual. */
    suspend fun testPeek(context: Context) = mutex.withLock {
        val app = context.applicationContext
        val prefs = MeruPrefs(app)
        if (!prefs.isOn() || !com.chiraglabs.meru.notifications.NotifPrefs(app).master.first()) return@withLock
        val loaded = MeruSource.load(app)
        val frame = MeruEngine.decide(loaded.inputs, prefs.memory())
        MeruNotifier.peekNow(app, loaded, frame.card)
        MeruFollowUp.after(app, MeruNotifier.SETTLE_MS)
    }

    fun refreshAsync(context: Context, done: (() -> Unit)? = null) {
        scope.launch {
            try {
                update(context)
            } catch (_: Exception) {
                // Meru must never crash the app.
            } finally {
                done?.invoke()
            }
        }
    }

    /** After an action's Undo card: look again once it's gone (WorkManager, with the alarm as a backup). */
    fun afterUndo(context: Context) {
        armReal(context.applicationContext, MeruNotifier.holdUntil + 500, exact = true)
        MeruFollowUp.after(context, MeruNotifier.UNDO_MS + 300)
    }

    private fun pending(context: Context, flags: Int): PendingIntent? = PendingIntent.getBroadcast(
        context, ALARM_CODE,
        Intent(context, MeruAlarmReceiver::class.java).setAction(ACTION_WAKE),
        flags or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Firm items and settling use an exact alarm when allowed; everything else a 5-minute window. */
    private fun armReal(context: Context, at: Long, exact: Boolean) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = pending(context, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        val canExact = am.canScheduleExactAlarms()
        val when_ = at.coerceAtLeast(System.currentTimeMillis() + 1_000L)
        try {
            when {
                exact && canExact -> am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when_, pi)
                exact -> am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when_, pi)
                else -> am.setWindow(AlarmManager.RTC_WAKEUP, when_, MeruEngine.INEXACT_WINDOW_MS, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when_, pi)
        }
    }

    fun cancelAlarm(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        pending(context, PendingIntent.FLAG_NO_CREATE)?.let { am.cancel(it) }
    }
}

/** Meru's one alarm. */
class MeruAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Meru.ACTION_WAKE) return
        val pending = goAsync()
        Meru.refreshAsync(context) { pending.finish() }
    }
}

/** A look a few seconds on: after a peek, to settle the card, and after an Undo card's 10 s. */
object MeruFollowUp {
    private const val WORK = "meru_follow_up"

    fun after(context: Context, delayMs: Long) {
        val request = androidx.work.OneTimeWorkRequestBuilder<MeruFollowUpWorker>()
            .setInitialDelay(delayMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            .build()
        androidx.work.WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(WORK, androidx.work.ExistingWorkPolicy.REPLACE, request)
    }
}

class MeruFollowUpWorker(context: Context, params: androidx.work.WorkerParameters) : androidx.work.CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { Meru.update(applicationContext) }
        return Result.success()
    }
}
