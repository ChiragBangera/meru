package com.chiraglabs.meru.meru

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.Process

/*
 * Meru 0.4 decisions 2 and 3 (plan canvas, Main board): the pauses a bloom
 * waits for, and the apps the bead tucks for.
 *
 * Pauses without any permission: the unlock, a call ending, something kept.
 * With Usage access (optional, asked once): the home screen and leaving an
 * app. Meru reads which app is in front only while a bloom waits (or is about
 * to show), every few seconds, for 10 minutes at most.
 * It never sees what is on the screen, what you type, or notifications.
 */
object MeruPauses {

    /** The last pause, on Meru's clock. In memory only: after a restart a bloom waits 10 minutes at most. */
    @Volatile
    var lastPauseAt: Long = 0L
        private set

    fun note(context: Context, why: String) {
        lastPauseAt = MeruClock.now(context)
        MeruTrace.log(context.applicationContext, "pause: $why")
    }

    /** Settings › Usage access allows the app. */
    fun granted(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Android's Usage access page, on the app where the phone allows it. */
    fun settingsIntent(context: Context): Intent {
        val direct = Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS, android.net.Uri.parse("package:${context.packageName}"))
        val ok = direct.resolveActivity(context.packageManager) != null
        return (if (ok) direct else Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** The last app seen in front, and when (wall clock): what [front] falls back on when the events run out. */
    @Volatile private var lastKnown: String? = null

    /**
     * The app in front now, from the last few hours' events; null when unknown or not allowed.
     * After hours in one app (a long video, a game) its foreground event is older than the
     * query: the last app seen in front stands in, then a day's events.
     */
    fun front(context: Context): String? {
        if (!granted(context)) return null
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val now = System.currentTimeMillis()
        fun scan(fromMs: Long): Pair<Boolean, String?>? {
            val events = runCatching { usm.queryEvents(now - fromMs, now) }.getOrNull() ?: return null
            val e = UsageEvents.Event()
            var front: String? = null
            var any = false
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                @Suppress("DEPRECATION")
                when (e.eventType) {
                    UsageEvents.Event.MOVE_TO_FOREGROUND -> { front = e.packageName; any = true }
                    UsageEvents.Event.MOVE_TO_BACKGROUND -> { if (front == e.packageName) front = null; any = true }
                }
            }
            return any to front
        }
        val recent = scan(3 * 60 * 60_000L) ?: return lastKnown
        val (seen, pkg) = if (recent.first) recent else (lastKnown?.let { true to it } ?: scan(24 * 60 * 60_000L) ?: (false to null))
        if (seen && pkg != null) lastKnown = pkg
        return pkg
    }

    private var launchers: Set<String>? = null

    /** The home screen's package (and any other launcher). */
    fun launchers(context: Context): Set<String> = launchers ?: context.packageManager
        .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
        .map { it.activityInfo.packageName }.toSet().also { launchers = it }

    /** What Meru knows of the app in front, for the engine's inputs. */
    data class Front(val atRest: Boolean, val tuckApp: Boolean, val pkg: String?)

    /**
     * For MeruSource.load: never reads the app in front (Main board: "Meru checks
     * only while it is holding a bloom"). Meru.refresh reads it with [readNow]
     * only when something would bloom ([MeruEngine.wouldBloom]).
     */
    fun read(context: Context, @Suppress("UNUSED_PARAMETER") tuckList: Set<String>): Front {
        val app = context.applicationContext
        if (AppInFront.shown.value) return Front(atRest = true, tuckApp = false, pkg = app.packageName)
        // Unknown: not a pause (a bloom computed from this waits, and Meru.refresh reads before it holds).
        return Front(atRest = false, tuckApp = false, pkg = null)
    }

    /** Reads the app in front now (Usage access): only while a bloom waits or would show. */
    fun readNow(context: Context, tuckList: Set<String>): Front {
        val app = context.applicationContext
        if (AppInFront.shown.value) return Front(atRest = true, tuckApp = false, pkg = app.packageName)
        if (!granted(app)) return Front(atRest = false, tuckApp = false, pkg = null)
        val pkg = front(app)
        return front(app, pkg, tuckList)
    }

    /** What [pkg] in front means. Unknown is not a pause: home is only home when seen. */
    internal fun front(app: Context, pkg: String?, tuckList: Set<String>): Front =
        frontOf(pkg, app.packageName, launchers(app), tuckList)

    internal fun frontOf(pkg: String?, self: String, launchers: Set<String>, tuckList: Set<String>): Front {
        val rest = pkg != null && (pkg == self || pkg in launchers || pkg == "com.android.systemui")
        return Front(atRest = rest, tuckApp = pkg != null && pkg in tuckList, pkg = pkg)
    }

    // ── Watching for you leaving an app ──────────────────────────────

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var lastFront: String? = null
    private var tick: Runnable? = null

    /** When the current wait's 10 minutes end (wall clock); every watch() call moves it to the current wait. */
    @Volatile private var deadline = 0L

    /** How often while a bloom waits. */
    private const val FAST_MS = 4_000L
    const val WATCH_MS = 10 * 60_000L

    /** Whether to keep reading the app in front: a bloom waits, Usage access is on, inside the wait's 10 minutes. */
    internal fun shouldWatch(waiting: Boolean, granted: Boolean, nowWall: Long, deadlineWall: Long): Boolean =
        waiting && granted && nowWall < deadlineWall

    /**
     * After every decision: watch while a bloom waits ([waitingSinceWall] > 0, wall
     * clock) and Usage access is on, for 10 minutes from when it came due at most
     * (a listed app in front included: after that the unlock, a call ending or
     * something kept still count). A change of app in front is a pause, and Meru
     * decides again at once.
     */
    fun watch(context: Context, waitingSinceWall: Long, frontNow: String?) {
        val app = context.applicationContext
        main.post {
            val until = if (waitingSinceWall > 0L) waitingSinceWall + WATCH_MS else 0L
            deadline = until
            if (!shouldWatch(waitingSinceWall > 0L, granted(app), System.currentTimeMillis(), until)) {
                stopNow()
                return@post
            }
            if (tick == null) {
                lastFront = frontNow
                MeruTrace.log(app, "watching the app in front: ${frontNow ?: "unknown"}")
                val r = object : Runnable {
                    override fun run() {
                        if (tick !== this) return
                        if (System.currentTimeMillis() >= deadline) {
                            // Ten minutes: the bloom shows anyway, so decide again now.
                            stopNow()
                            Meru.refreshAsync(app)
                            return
                        }
                        Thread {
                            val now = front(app)
                            main.post {
                                if (tick !== this) return@post
                                if (now != lastFront) {
                                    lastFront = now
                                    note(app, "now in front: ${now ?: "unknown"}")
                                    Meru.refreshAsync(app)
                                }
                                main.postDelayed(this, FAST_MS)
                            }
                        }.start()
                    }
                }
                tick = r
                main.postDelayed(r, FAST_MS)
            }
        }
    }

    /** Stops reading the app in front (Meru off, All notifications off, nothing waits). */
    fun stop() {
        main.post { stopNow() }
    }

    private fun stopNow() {
        tick?.let { main.removeCallbacks(it) }
        tick = null
    }

    // ── Tuck in these apps ───────────────────────────────────────────

    /** One app you can open from the home screen. */
    data class AppEntry(val pkg: String, val label: String, val videoOrGame: Boolean)

    /** Apps with a launcher icon, A to Z, the app left out. */
    fun launchable(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val acts = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        return acts.map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != context.packageName }
            .map { ai -> AppEntry(ai.packageName, pm.getApplicationLabel(ai).toString(), isVideoOrGame(ai)) }
            .sortedBy { it.label.lowercase() }
    }

    /** The category the app gives itself on Play (decision 3). */
    @Suppress("DEPRECATION")
    fun isVideoOrGame(ai: ApplicationInfo): Boolean =
        ai.category == ApplicationInfo.CATEGORY_VIDEO || ai.category == ApplicationInfo.CATEGORY_GAME ||
            (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0

    private var defaults: Set<String>? = null
    private var defaultsAt = 0L

    /** The list as set, or, untouched, every video and game app (looked up at most every six hours). */
    fun tuckList(context: Context, set: Set<String>?): Set<String> {
        if (set != null) return set
        val now = System.currentTimeMillis()
        defaults?.takeIf { now - defaultsAt < 6 * 60 * 60_000L }?.let { return it }
        val pm = context.packageManager
        val d = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.applicationInfo }.filter(::isVideoOrGame).map { it.packageName }.toSet()
        defaults = d
        defaultsAt = now
        return d
    }
}
