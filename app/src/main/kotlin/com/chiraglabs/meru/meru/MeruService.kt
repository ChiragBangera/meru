package com.chiraglabs.meru.meru

import android.app.ActivityManager
import android.app.Notification
import android.app.Service
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.chiraglabs.meru.MainActivity
import com.chiraglabs.meru.timer.TimerStateHolder
import com.chiraglabs.meru.ui.meru.BeadCommand
import com.chiraglabs.meru.ui.meru.CardWindow
import com.chiraglabs.meru.ui.meru.BeadLook
import com.chiraglabs.meru.ui.meru.BeadScreen
import com.chiraglabs.meru.ui.meru.BeadSize
import com.chiraglabs.meru.ui.meru.BeadWindow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.ref.WeakReference
import kotlin.math.ceil

/**
 * Keeps the bead up (Meru 0.3 plan, Build board: "A service keeps the bead
 * up"). A special-use foreground service whose notification is the Meru card
 * itself, so there is still one card in the shade. Slice 0 found Android 15
 * starts it from the background only once the bead's first frame is on screen,
 * and that without it Android freezes the app while the screen is off.
 *
 * It only holds the process: MeruEngine still decides, Meru.refresh still
 * posts the card, MeruBead puts the frame on screen.
 */
class MeruService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = WeakReference(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            ServiceCompat.startForeground(
                this, MeruNotifier.CARD_ID, MeruNotifier.current(this),
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
            )
            running = true
            MeruTrace.log(this, "service foreground" + if (intent == null) " (restarted by Android)" else "")
        } catch (e: Exception) {
            // Refused (no bead on screen yet): the bead's next frame asks again.
            MeruTrace.log(this, "service startForeground refused: ${e.javaClass.simpleName}")
            running = false
            stopSelf()
            return START_NOT_STICKY
        }
        // Restarted after Android stopped it: bring the bead back, or let go if it can't show.
        if (intent == null) Meru.refreshAsync(this)
        return START_STICKY
    }

    override fun onDestroy() {
        MeruTrace.log(this, "service destroyed")
        running = false
        instance = null
        super.onDestroy()
    }

    /** Lets go; the card stays in the shade as an ordinary notification unless [keepCard] is false. */
    private fun end(keepCard: Boolean) {
        ServiceCompat.stopForeground(this, if (keepCard) ServiceCompat.STOP_FOREGROUND_DETACH else ServiceCompat.STOP_FOREGROUND_REMOVE)
        running = false
        stopSelf()
    }

    companion object {
        @Volatile var running = false
            private set
        private var instance: WeakReference<MeruService>? = null

        /** Asks Android to start it; false when refused (try again after the bead's next frame). */
        fun start(context: Context): Boolean {
            if (running) return true
            return try {
                ContextCompat.startForegroundService(context, Intent(context, MeruService::class.java))
                true
            } catch (_: Exception) {
                // ForegroundServiceStartNotAllowedException (12+) or IllegalStateException (8 to 11).
                false
            }
        }

        fun stop(context: Context, keepCard: Boolean) {
            val s = instance?.get()
            if (s != null) s.end(keepCard)
            else if (running) context.stopService(Intent(context, MeruService::class.java))
        }
    }
}

/**
 * Puts the engine's bead frame on screen, or puts the bead away: when it can
 * show, what hides it, and the service that keeps it up. When it can't show
 * (Display over other apps off, Android Go, Over other apps off), MeruInputs.bead
 * is false and Meru is 0.2's card and peeks exactly.
 */
object MeruBead {

    private val main = Handler(Looper.getMainLooper())

    /** A window Android refused counts as no permission for a minute, so the next decision peeks instead. */
    @Volatile private var refusedUntil = 0L
    @Volatile private var insideToo = false
    private var last: BeadScreen? = null
    private var callbacks = false
    private var heldPill: Any? = null

    /** Android Go phones keep the card only (Build board: "When the bead can't show"). */
    fun supported(context: Context): Boolean =
        !(context.getSystemService(ActivityManager::class.java)?.isLowRamDevice ?: false)

    fun allowed(context: Context): Boolean = Settings.canDrawOverlays(context)

    /** The bead can show: Over other apps on, Android allows it, not an Android Go phone. */
    fun canShow(context: Context): Boolean =
        MeruPrefs.beadOnNow(context) && supported(context) && allowed(context) && System.currentTimeMillis() > refusedUntil

    /**
     * After each decision, off the main thread: shows [frame]'s bead or puts it
     * away. The first time, waits (2 s at most) for the bead's first frame and
     * starts the service, so a receiver that called this keeps the process up
     * until the service holds it.
     */
    suspend fun post(context: Context, loaded: MeruSource.Loaded, frame: MeruFrame) {
        val app = context.applicationContext
        MeruSignals.listen(app, wanted = MeruPrefs.beadOnNow(app) && supported(app))
        val bead = frame.bead
        if (bead == null) {
            // Meru is being turned off: its own steps slide the bead away in a moment; a refresh meanwhile mustn't snatch it.
            if (Meru.turningOff) return
            if (BeadWindow.showing || MeruService.running) MeruTrace.log(app, "put away: can't show (pref ${MeruPrefs.beadOnNow(app)}, allowed ${allowed(app)})")
            // Switched off in Settings: it slides into its edge rather than vanish.
            putAway(app, keepCard = true, slide = !MeruPrefs.beadOnNow(app))
            return
        }
        val prefs = MeruPrefs(app)
        val reduce = Settings.Global.getFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        val screen = BeadScreen(
            frame = bead,
            look = look(loaded, bead),
            dark = appDark(app),
            size = if (prefs.size.first() == MeruPrefs.SIZE_LARGE) BeadSize.LARGE else BeadSize.STANDARD,
            still = reduce,
            height = MeruPrefs.heightNow(app),
            label = "Meru · ${frame.card.title}",
            edge = MeruPrefs.edgeNow(app),
        )
        insideToo = prefs.insideToo.first()
        val shown = CompletableDeferred<Unit>()
        val ok = withContext(Dispatchers.Main) {
            watchConfig(app)
            BeadWindow.setHidden(hiddenNow(app))
            last = screen
            BeadWindow.show(app, screen, command = { command(app, it) }, shown = { startService(app); shown.complete(Unit) })
                .also { if (it && !MeruService.running && !BeadWindow.isHidden) BeadWindow.poke() }
        }
        MeruTrace.change(app, "frame ${bead.sky}/${bead.light}/${bead.pose} pill=${bead.pill?.kind} tail=${bead.tail.size} owed=${bead.owed}${if (bead.shy) " shy" else ""} card=${frame.card.state} peek=${frame.peek != null} ok=$ok")
        lastDay = loaded to frame.memory
        // Day 01: the morning summary is the day card, opened once on its own with the morning bloom
        // (which waits for the first unlock), over whatever app is in front.
        if (bead.opensCard && ok && MeruSignals.screenOn(app)) withContext(Dispatchers.Main) {
            if (!BeadWindow.isHidden && !CardWindow.showing) {
                MeruTrace.log(app, "morning: the card opens itself")
                openCard(app, emptyList())
            }
        }
        // The day card follows the day while it's open.
        withContext(Dispatchers.Main) {
            if (CardWindow.showing) CardWindow.update(
                MeruEngine.dayCard(loaded.inputs, frame.memory, CardWindow.keys, habitsOnly = true),
                MeruEngine.tasksPage(loaded.inputs, taskLead(CardWindow.keys)),
                screen,
            )
        }
        if (!ok) {
            MeruTrace.log(app, "window refused")
            refusedUntil = System.currentTimeMillis() + 60_000L
            putAway(app, keepCard = true)
            Meru.refreshAsync(app)
            return
        }
        holdPill(app, bead)
        tickTimer(app, bead)
        if (MeruService.running) return
        // Often allowed at once (the app in front, just after boot or an exact alarm);
        // otherwise once the bead's first frame is on screen.
        val started = MeruService.start(app)
        MeruTrace.log(app, "service start at once: ${if (started) "allowed" else "refused"} (hidden ${BeadWindow.isHidden})")
        if (started || BeadWindow.isHidden) return
        val seen = withTimeoutOrNull(2_000L) { shown.await() } != null
        MeruTrace.log(app, "first frame ${if (seen) "seen" else "not seen in 2 s"}; service ${MeruService.running}")
    }

    /**
     * No bead: the windows go and the service lets go. The card stays unless Meru itself is off.
     * [slide]: you turned it off, so it slides into its edge first instead of vanishing.
     */
    suspend fun putAway(context: Context, keepCard: Boolean, slide: Boolean = false) {
        val app = context.applicationContext
        withContext(Dispatchers.Main) {
            main.removeCallbacks(pillDone)
            main.removeCallbacks(timerTick)
            heldPill = null
            last = null
            CardWindow.close("bead put away")
            if (slide) BeadWindow.leave() else BeadWindow.remove()
        }
        MeruService.stop(app, keepCard)
    }

    /** The screen went off (hide) or was unlocked (show, and let any bloom that waited show now: rule 17). */
    fun screenChanged(context: Context, on: Boolean) {
        val app = context.applicationContext
        MeruTrace.log(app, if (on) "screen on, unlocked" else "screen off")
        if (on) MeruPauses.note(app, "unlock")
        main.post {
            if (!on) CardWindow.close("screen off")
            BeadWindow.setHidden(hiddenNow(app))
            if (on) Meru.refreshAsync(app)
        }
    }

    /** The app came to the front or left it. */
    fun appInFront(context: Context, front: Boolean) {
        val app = context.applicationContext
        if (BeadWindow.showing) MeruTrace.log(app, if (front) "the app in front" else "the app left")
        main.post { BeadWindow.setHidden(hiddenNow(app)) }
    }

    private fun hiddenNow(app: Context): Boolean =
        (AppInFront.shown.value && !insideToo) || !MeruSignals.screenOn(app)

    private fun startService(app: Context) {
        if (MeruService.running) return
        val ok = MeruService.start(app)
        MeruTrace.log(app, "service start after a frame: ${if (ok) "allowed" else "refused"}")
        if (!ok) {
            // Too early for Android: ask again after the next frame.
            main.postDelayed({ if (!MeruService.running && BeadWindow.showing) BeadWindow.poke() }, 400)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** What a gesture on the bead asked for (slice 4): the same moves as the card's buttons. */
    private fun command(app: Context, c: BeadCommand) {
        MeruTrace.log(app, "bead: " + when (c) {
            is BeadCommand.Open -> "open ${c.keys}"
            is BeadCommand.Act -> "${c.button.action} ${c.button.key}"
            is BeadCommand.Later -> "later ${c.keys}"
            is BeadCommand.Move -> "move ${c.edge} ${c.height?.let { "%.2f".format(it) } ?: ""}"
            is BeadCommand.Tuck -> if (c.tillTomorrow) "tuck till tomorrow" else "tuck 1 h"
            BeadCommand.Wake -> "wake"
        })
        when (c) {
            is BeadCommand.Open -> main.post { openCard(app, c.keys) }
            is BeadCommand.Act -> MeruActions.fromBead(app, c.button)
            is BeadCommand.Later -> MeruActions.laterFromBead(app, c.keys)
            is BeadCommand.Move -> {
                c.height?.let { MeruPrefs.setHeight(app, it) }
                MeruPrefs.setEdgeNow(app, c.edge)
                scope.launch {
                    MeruPrefs(app).setEdge(c.edge)
                    Meru.refreshAsync(app)
                }
            }
            is BeadCommand.Tuck -> MeruActions.fromBead(app, MeruButton("", if (c.tillTomorrow) MeruAction.TUCK_TOMORROW else MeruAction.TUCK))
            BeadCommand.Wake -> MeruActions.fromBead(app, MeruButton("", MeruAction.WAKE))
        }
    }

    /** The last day the bead was drawn from, so the card opens at once. */
    @Volatile private var lastDay: Pair<MeruSource.Loaded, MeruMemory>? = null

    /** The day card over the app in front (slice 5), with [keys] on top. Main thread. */
    private fun openCard(app: Context, keys: List<String>) {
        val screen = BeadWindow.screenNow
        val rest = BeadWindow.restCenterNow()
        val day = lastDay
        if (screen == null || rest == null || day == null) {
            MeruTrace.log(app, "card can't open (bead ${screen != null}, place ${rest != null}, day ${day != null}): the app instead")
            openApp(app)
            return
        }
        val card = MeruEngine.dayCard(day.first.inputs, day.second, keys, habitsOnly = true)
        val taskPage = MeruEngine.tasksPage(day.first.inputs, taskLead(keys))
        // 0.4: a change shown on the morning card isn't offered again for a week (answered: four).
        // It stays on today's card until answered: each answer takes away only its own row.
        if (card.changes.isNotEmpty()) scope.launch {
            val prefs = MeruPrefs(app)
            val i = day.first.inputs
            card.changes.forEach { c -> prefs.markCoachShown(c.key, i.now, i.nextMidnight) }
        }
        val opened = CardWindow.open(app, card, taskPage, screen, rest, keys, MeruPrefs.opensOnTasksNow(app), object : CardWindow.Host {
            override suspend fun act(b: MeruButton): android.content.Intent? {
                MeruTrace.log(app, "card: ${b.action} ${b.key ?: ""}")
                return MeruActions.fromCard(app, b)
            }
            override fun undo(undo: android.content.Intent) {
                MeruTrace.log(app, "card: undo")
                MeruActions.undoFromCard(app, undo)
            }
            override fun openApp(key: String?) = openAppOn(app, key)
            override fun openFor(action: MeruAction) {
                val i = Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                when (action) {
                    MeruAction.SHAPE_TOMORROW -> i.putExtra(MainActivity.EXTRA_PLAN_DAY, day.first.inputs.nextMidnight)
                    MeruAction.CHECKIN_GO_THROUGH -> i.putExtra(MainActivity.EXTRA_BACKFILL_DAY, day.first.inputs.today - 86_400_000L)
                    else -> Unit
                }
                runCatching { app.startActivity(i) }
            }
            override fun closed() {
                BeadWindow.setCardOpen(false)
                Meru.refreshAsync(app)
            }
            override suspend fun addTask(task: com.chiraglabs.meru.data.TaskEntity): Long? {
                MeruTrace.log(app, "card: add task")
                val repo = (app as com.chiraglabs.meru.MeruApp).repository
                // The app's own Quick add path; reminders re-arm on any task change (MeruApp).
                val id = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { repo.saveTaskWithTags(task, emptySet()) } }.getOrNull()
                if (id != null) Meru.refreshAsync(app)
                return id
            }
            override fun removeTask(id: Long) {
                MeruTrace.log(app, "card: undo add")
                scope.launch {
                    runCatching { (app as com.chiraglabs.meru.MeruApp).repository.deleteTask(id) }
                    Meru.refreshAsync(app)
                }
            }
            override fun openNewTask(quick: MeruQuick) {
                val i = Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(MainActivity.EXTRA_OPEN_TAB, "tasks")
                MainActivity.putNewTask(i, quick.state(java.time.LocalDateTime.now()))
                runCatching { app.startActivity(i) }
            }
        })
        if (opened) {
            MeruTrace.log(app, "card opened ${if (keys.isEmpty()) "" else keys}")
            BeadWindow.setCardOpen(true)
            // The bloom has been seen: it stays folded when the card closes (slice 6).
            // Fresh numbers too: what the card shows may be a minute old.
            scope.launch {
                runCatching { Meru.update(app) { MeruEngine.seen(it, MeruClock.now(app)) } }
            }
        } else {
            openApp(app)
        }
    }

    /** 5 Nov: a task that bloomed leads the Tasks page. */
    private fun taskLead(keys: List<String>): String? = keys.firstOrNull()?.takeIf { it.startsWith("t:") }

    /** Open Meru: lands on that habit, or Tasks for a task (Flows board); "tasks" for the Tasks page's footer. */
    private fun openAppOn(app: Context, key: String?) {
        val i = Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val id = key?.let(MeruSource::idOf)
        when {
            key == "tasks" -> i.putExtra(MainActivity.EXTRA_OPEN_TAB, "tasks")
            key == null || id == null -> Unit
            key.startsWith("h:") -> i.putExtra(MainActivity.EXTRA_HABIT_ID, id)
            key.startsWith("t:") -> i.putExtra(MainActivity.EXTRA_OPEN_TAB, "tasks")
        }
        runCatching { app.startActivity(i) }
    }

    /** No card can show (the bead's windows are gone): opening the day opens the app. */
    private fun openApp(app: Context) {
        runCatching {
            app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    }

    /** The phone's own dark mode: only the app's System appearance reads it. */
    private fun phoneDark(): Boolean =
        (Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /**
     * 5 Nov: Meru draws in the app's own Appearance (Settings › Appearance: Light, Dark,
     * System or Scheduled), not the phone's dark mode.
     */
    internal suspend fun appDark(app: Context): Boolean {
        val s = com.chiraglabs.meru.settings.SettingsStore(app)
        return com.chiraglabs.meru.settings.SettingsStore.isDarkNow(
            option = s.darkModeOption.first(),
            scheduleOnMinutes = s.darkScheduleOn.first(),
            scheduleOffMinutes = s.darkScheduleOff.first(),
            systemDark = phoneDark(),
        )
    }

    private var appearanceWatch: kotlinx.coroutines.Job? = null

    /**
     * Changing Appearance in the app redraws Meru at once; Scheduled turns dark and
     * light at its times, so it looks again at each minute too.
     */
    private fun watchAppearance(app: Context) {
        if (appearanceWatch != null) return
        val s = com.chiraglabs.meru.settings.SettingsStore(app)
        appearanceWatch = scope.launch {
            launch {
                kotlinx.coroutines.flow.combine(s.darkModeOption, s.darkScheduleOn, s.darkScheduleOff) { o, on, off -> Triple(o, on, off) }
                    .distinctUntilChanged()
                    .collect { if (last?.let { it.dark != appDark(app) } == true) Meru.refreshAsync(app) }
            }
            while (true) {
                kotlinx.coroutines.delay(60_000L - System.currentTimeMillis() % 60_000L + 500L)
                if (s.darkModeOption.first() != com.chiraglabs.meru.settings.DarkModeOption.SCHEDULED) continue
                if (last?.let { it.dark != appDark(app) } == true) Meru.refreshAsync(app)
            }
        }
    }

    private fun look(loaded: MeruSource.Loaded, bead: BeadFrame): BeadLook {
        val items = loaded.inputs.items
        val timer = TimerStateHolder.state.value
        val now = System.currentTimeMillis()
        val (progress, minutes) = when {
            timer == null || bead.runningKey == null -> 0f to 0
            timer.limitSeconds != null && timer.limitSeconds > 0 -> {
                val total = timer.limitSeconds * 1000L
                val done = timer.elapsed(now).coerceIn(0L, total)
                done.toFloat() / total to ceil((total - done) / 60_000.0).toInt()
            }
            else -> 0f to (timer.elapsed(now) / 60_000L).toInt()
        }
        return BeadLook(
            hues = loaded.darkHues,
            icons = loaded.icons,
            progress = items.filter { it.kind == MeruKind.COUNT && it.target > 0 }.associate { it.key to (it.amount / it.target).toFloat().coerceIn(0f, 1f) },
            timerProgress = progress,
            timerMinutes = minutes,
            lightHues = items.mapNotNull { i -> i.hue?.let { i.key to it } }.toMap(),
        )
    }

    // ── What the window holds between decisions ─────────────────────────

    private val pillDone = Runnable { Meru.refreshAsync(appRef ?: return@Runnable) }
    private var appRef: Context? = null

    /** A pill folds back after its time: look again then (slice 6 brings the fold itself). */
    private fun holdPill(app: Context, bead: BeadFrame) {
        appRef = app
        val pill = bead.pill
        val hold = pill?.holdMs
        main.post {
            val key = pill?.let { listOf(it.kind, it.keys, it.title) }
            if (key == heldPill) return@post
            heldPill = key
            main.removeCallbacks(pillDone)
            if (hold != null) main.postDelayed(pillDone, hold + 250L)
        }
    }

    private val timerTick = Runnable {
        val s = last ?: return@Runnable
        val app = appRef ?: return@Runnable
        if (s.frame.runningKey == null) return@Runnable
        Meru.refreshAsync(app)
    }

    /** A running timer's minutes count down on the bead: look again each half minute. */
    private fun tickTimer(app: Context, bead: BeadFrame) {
        appRef = app
        main.post {
            main.removeCallbacks(timerTick)
            if (bead.runningKey != null) main.postDelayed(timerTick, 30_000L)
        }
    }

    /** Turning the phone, or its dark mode changing, redraws the bead. */
    private fun watchConfig(app: Context) {
        watchAppearance(app)
        if (callbacks) return
        callbacks = true
        var scale = app.resources.configuration.let { it.densityDpi to it.fontScale }
        app.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                main.post {
                    // Display size or font size changed: the windows were measured in the old
                    // scale and stay clipped, so they are built again at the next frame.
                    val now = newConfig.densityDpi to newConfig.fontScale
                    if (now != scale) {
                        scale = now
                        MeruTrace.log(app, "display scale changed: the bead is built again")
                        if (CardWindow.showing) CardWindow.close("display scale")
                        BeadWindow.remove()
                        Meru.refreshAsync(app)
                        return@post
                    }
                    BeadWindow.relayout(app)
                    val s = last ?: return@post
                    // The app's System appearance follows the phone's dark mode.
                    scope.launch { if (s.dark != appDark(app)) Meru.refreshAsync(app) }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = Unit
        })
    }
}

/** The card as last built, for the service to hold up. */
internal fun MeruNotifier.current(context: Context): Notification = lastBuilt ?: standIn(context)
