package com.chiraglabs.meru.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.chiraglabs.meru.MainActivity
import com.chiraglabs.meru.R
import com.chiraglabs.meru.meru.DotState
import com.chiraglabs.meru.meru.MeruActions
import com.chiraglabs.meru.meru.MeruBead
import com.chiraglabs.meru.meru.MeruButton
import com.chiraglabs.meru.meru.MeruEngine
import com.chiraglabs.meru.meru.MeruPrefs
import com.chiraglabs.meru.meru.MeruSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

/**
 * "Meru · Today" on the home screen (audit canvas, board "Home-screen widget ·
 * Meru Today"; widgets canvas, board 1 "The Today widget scrolls"). Wide, the
 * header stays put and what's now, every row of the day and a quiet end scroll
 * under it, so nothing is cut off. Small, it shows Now alone (or the day's count
 * once nothing is due). It shows the day the bead and the card show, works with
 * the bead off, and every button is the card's own action through [MeruActions].
 *
 * Plain RemoteViews, not Glance: a tap repaints the widget at once inside its
 * broadcast, from the day it last drew ([WidgetDayStore]) with the tap applied
 * ([WidgetDay.after]), before anything is saved, even when Android had to start
 * the app for it. Reading the day again follows and puts the truth back.
 */
object DayWidget {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()

    /** A tap that does nothing: on a mark just kept, so a second tap can't do it twice. */
    internal const val ACTION_STILL = "com.chiraglabs.meru.widget.STILL"

    /** A tap on a row of the list, not on its button: opens Meru. */
    internal const val ACTION_OPEN = "com.chiraglabs.meru.widget.OPEN"

    // The list's kinds of item. Their count never changes, so the launcher can reuse its views.
    private const val ITEM_NOW = 1
    private const val ITEM_ROW = 2
    private const val ITEM_END = 3
    private const val ITEM_KINDS = 3

    private val DOTS = intArrayOf(
        R.id.w_d0, R.id.w_d1, R.id.w_d2, R.id.w_d3, R.id.w_d4, R.id.w_d5, R.id.w_d6,
        R.id.w_d7, R.id.w_d8, R.id.w_d9, R.id.w_d10, R.id.w_d11, R.id.w_d12, R.id.w_d13,
    )

    suspend fun load(app: Context): WidgetDay {
        val loaded = MeruSource.load(app)
        val frame = MeruEngine.dayCard(loaded.inputs, MeruPrefs(app).memory())
        return WidgetDay.from(frame, dark = MeruBead.appDark(app))
    }

    private fun ids(app: Context): IntArray = runCatching {
        AppWidgetManager.getInstance(app).getAppWidgetIds(ComponentName(app, DayWidgetReceiver::class.java))
    }.getOrDefault(IntArray(0))

    /** Reads the day again and redraws every placed widget. Costs nothing when none is placed. */
    suspend fun refresh(context: Context) {
        val app = context.applicationContext
        val ids = ids(app)
        if (ids.isEmpty()) return
        lock.withLock {
            runCatching {
                val d = load(app)
                WidgetDayStore.write(app, d)
                draw(app, ids, d)
            }
        }
    }

    /** [refresh] from anywhere; a widget must never crash the app. */
    fun refreshAsync(context: Context, done: () -> Unit = {}) {
        val app = context.applicationContext
        scope.launch {
            try {
                refresh(app)
            } finally {
                done()
            }
        }
    }

    /**
     * Settings › Home-screen widget: asks the launcher to place one. A launcher
     * that can't says how to add it by hand.
     */
    fun pin(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val asked = runCatching {
            manager.isRequestPinAppWidgetSupported &&
                manager.requestPinAppWidget(ComponentName(context, DayWidgetReceiver::class.java), null, null)
        }.getOrDefault(false)
        if (!asked) {
            android.widget.Toast.makeText(
                context, "Hold an empty spot on your home screen, then Widgets › Meru", android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }

    // ---- Drawing ----

    private fun draw(app: Context, ids: IntArray, d: WidgetDay) {
        val manager = AppWidgetManager.getInstance(app)
        for (id in ids) manager.updateAppWidget(id, views(app, manager.getAppWidgetOptions(id), id, d))
    }

    private fun views(app: Context, options: Bundle, id: Int, d: WidgetDay): RemoteViews {
        // Portrait: the narrowest width.
        val w = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320).toFloat()
        return if (WidgetShape.small(w)) small(app, id, d) else wide(app, d)
    }

    private fun open(app: Context): PendingIntent = PendingIntent.getActivity(
        app, 0, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun still(app: Context): PendingIntent = PendingIntent.getBroadcast(
        app, 0, Intent(app, DayWidgetReceiver::class.java).setAction(ACTION_STILL),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Opens Meru for a tap on a row of the list (the list can only send broadcasts). */
    internal fun openApp(context: Context) {
        runCatching { context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun mala(rv: RemoteViews, d: WidgetDay, p: WidgetPaint) {
        DOTS.forEachIndexed { i, view ->
            val dot = d.dots.getOrNull(i)
            rv.show(view, dot != null)
            if (dot == null) return@forEachIndexed
            val filled = dot.state == DotState.KEPT || dot.state == DotState.NOW
            rv.setImageViewResource(
                view,
                when {
                    dot.task && filled -> R.drawable.widget_dot_square
                    dot.task -> R.drawable.widget_dot_square_ring
                    filled -> R.drawable.widget_dot
                    else -> R.drawable.widget_dot_ring
                },
            )
            rv.tint(
                view,
                when (dot.state) {
                    DotState.KEPT -> p.kept
                    DotState.NOW -> p.nowFill
                    else -> p.ink3
                },
            )
        }
    }

    /** What leads, in either layout: its words and its one button (kept: green, no second tap). */
    private fun nowWords(rv: RemoteViews, n: WidgetNow, p: WidgetPaint) {
        rv.words(R.id.w_now_label, n.label, if (n.isNow) p.nowText else p.ink2)
        rv.words(R.id.w_now_name, n.name, p.ink)
        rv.words(R.id.w_now_sub, n.sub, p.ink2)
        rv.pill(
            R.id.w_go, R.id.w_go_bg, R.id.w_go_text, n.buttonLabel,
            fill = if (n.kept) p.kept else if (n.isNow) p.nowFill else p.sunken,
            ink = if (n.kept) p.onKept else if (n.isNow) p.onNow else p.ink,
        )
        rv.setContentDescription(R.id.w_go, if (n.kept) "${n.name}, ${n.buttonLabel.lowercase()}" else n.button?.say ?: "${n.buttonLabel} ${n.name}")
    }

    private fun wide(app: Context, d: WidgetDay): RemoteViews {
        val p = WidgetPaint(d.dark)
        val rv = RemoteViews(app.packageName, R.layout.widget_day)
        val open = open(app)
        rv.tint(R.id.w_bg, p.card)
        // Anywhere that isn't a button or the list opens Meru.
        rv.setOnClickPendingIntent(R.id.w_bg, open)
        rv.words(R.id.w_title, d.title, p.ink)
        rv.words(R.id.w_stamp, d.stamp, p.ink2)
        mala(rv, d, p)

        rv.show(R.id.w_empty, d.empty)
        rv.show(R.id.w_fill, d.empty)
        rv.show(R.id.w_open, d.empty)
        rv.show(R.id.w_line, !d.empty)
        rv.show(R.id.w_list, !d.empty)
        if (d.empty) {
            rv.words(R.id.w_empty, "Add a habit or a task and it shows here, ready to start.", p.ink2)
            rv.pill(R.id.w_open, R.id.w_open_bg, R.id.w_open_text, "Open Meru", p.sunken, p.ink)
            rv.setOnClickPendingIntent(R.id.w_open, open)
            return rv
        }
        rv.setInt(R.id.w_line, "setBackgroundColor", p.line)
        rv.setPendingIntentTemplate(R.id.w_list, template(app))
        rv.setRemoteAdapter(R.id.w_list, items(app, d, p))
        return rv
    }

    /** The list: what's now, every row, then the quiet end. Stable ids keep the scroll where it is on a redraw. */
    private fun items(app: Context, d: WidgetDay, p: WidgetPaint): RemoteViews.RemoteCollectionItems {
        val list = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(ITEM_KINDS)
        val used = HashSet<Long>()
        fun add(kind: Int, key: String, view: RemoteViews) {
            var itemId = (key.hashCode().toLong() shl 2) or kind.toLong()
            while (!used.add(itemId)) itemId += 4
            list.addItem(itemId, view)
        }
        d.now?.let { add(ITEM_NOW, it.key, nowItem(app, it, p)) }
        d.rows.forEach { add(ITEM_ROW, it.key, rowItem(app, it, p)) }
        add(ITEM_END, "end", endItem(app, d, p))
        return list.build()
    }

    private fun nowItem(app: Context, n: WidgetNow, p: WidgetPaint): RemoteViews {
        val rv = RemoteViews(app.packageName, R.layout.widget_day_now)
        nowWords(rv, n, p)
        rv.setOnClickFillInIntent(R.id.w_now, fillIn(ACTION_OPEN))
        rv.setOnClickFillInIntent(
            R.id.w_go,
            when {
                n.kept -> fillIn(ACTION_STILL)
                n.button != null -> MeruActions.intent(app, n.button)
                else -> fillIn(ACTION_OPEN)
            },
        )
        return rv
    }

    private fun rowItem(app: Context, r: WidgetRow, p: WidgetPaint): RemoteViews {
        val rv = RemoteViews(app.packageName, R.layout.widget_day_row)
        rv.words(R.id.w_time, r.time, if (r.overdue) p.overdue else p.ink2)
        rv.setViewVisibility(R.id.w_time, View.VISIBLE)
        // The time column grows with the font size, so "9:30 pm" fits and the rows stay in line.
        rv.setViewLayoutWidth(R.id.w_time, 56f, TypedValue.COMPLEX_UNIT_SP)
        rv.words(R.id.w_name, r.name, p.ink)
        rv.words(R.id.w_sub, r.sub, p.ink2)
        rv.setOnClickFillInIntent(R.id.w_row, fillIn(ACTION_OPEN))
        val b = r.button
        val ticks = r.mark == WidgetMark.CHECK || r.mark == WidgetMark.SQUARE
        val pill = b != null && !r.kept && (r.mark == WidgetMark.PLUS || r.mark == WidgetMark.START)
        val tick = ticks && (b != null || r.kept)
        rv.show(R.id.w_pill, pill)
        rv.show(R.id.w_tick, tick)
        if (pill) {
            rv.pill(R.id.w_pill, R.id.w_pill_bg, R.id.w_pill_text, r.label, p.sunken, p.ink)
            rv.setContentDescription(R.id.w_pill, r.say)
            rv.setOnClickFillInIntent(R.id.w_pill, MeruActions.intent(app, b!!))
        }
        if (tick) {
            val square = r.mark == WidgetMark.SQUARE
            rv.setImageViewResource(
                R.id.w_mark,
                when {
                    r.kept && square -> R.drawable.widget_square
                    r.kept -> R.drawable.widget_disc
                    square -> R.drawable.widget_square_ring
                    else -> R.drawable.widget_ring
                },
            )
            rv.tint(R.id.w_mark, if (r.kept) p.kept else p.ink3)
            rv.setContentDescription(R.id.w_tick, if (r.kept) "${r.name}, done" else r.say)
            rv.setOnClickFillInIntent(R.id.w_tick, if (r.kept || b == null) fillIn(ACTION_STILL) else MeruActions.intent(app, b))
        }
        return rv
    }

    private fun endItem(app: Context, d: WidgetDay, p: WidgetPaint): RemoteViews {
        val rv = RemoteViews(app.packageName, R.layout.widget_day_end)
        rv.setTextViewText(R.id.w_end, d.end)
        rv.setTextColor(R.id.w_end, p.ink2)
        rv.setOnClickFillInIntent(R.id.w_end, fillIn(ACTION_OPEN))
        return rv
    }

    private fun small(app: Context, id: Int, d: WidgetDay): RemoteViews {
        val p = WidgetPaint(d.dark)
        val rv = RemoteViews(app.packageName, R.layout.widget_day_small)
        val open = open(app)
        rv.tint(R.id.w_bg, p.card)
        rv.setOnClickPendingIntent(R.id.w_bg, open)
        val n = d.now
        val count = !d.empty && (n == null || d.evening)
        rv.show(R.id.w_mala, count)
        rv.show(R.id.w_go, !count)
        rv.setTextViewTextSize(R.id.w_now_name, TypedValue.COMPLEX_UNIT_SP, if (count) 22f else 18f)
        when {
            d.empty -> {
                rv.words(R.id.w_now_label, "", p.ink2)
                rv.words(R.id.w_now_name, d.title, p.ink)
                rv.words(R.id.w_now_sub, "Add a habit or a task in Meru.", p.ink2)
                rv.words(R.id.w_stamp, "", p.ink2)
                rv.pill(R.id.w_go, R.id.w_go_bg, R.id.w_go_text, "Open Meru", p.sunken, p.ink)
                rv.setOnClickPendingIntent(R.id.w_go, open)
            }
            count -> {
                val allKept = d.total > 0 && d.kept == d.total
                rv.words(R.id.w_now_label, if (d.evening && !allKept) "THIS EVENING" else "TODAY", p.ink2)
                rv.words(R.id.w_now_name, if (allKept) "All ${d.total} kept" else "${d.kept} of ${d.total} kept", p.ink)
                rv.words(R.id.w_now_sub, if (d.left > 0) "${d.left} left open" else "Nothing left today.", p.ink2)
                rv.words(R.id.w_stamp, "", p.ink2)
                mala(rv, d, p)
            }
            else -> {
                nowWords(rv, n!!, p)
                rv.setOnClickPendingIntent(
                    R.id.w_go,
                    when {
                        n.kept -> still(app)
                        n.button != null -> tap(app, id, n.button)
                        else -> open
                    },
                )
                rv.words(R.id.w_stamp, "${d.left} LEFT · ${d.kept} KEPT", p.ink2)
            }
        }
        return rv
    }

    // ---- Taps ----

    /**
     * The list's one PendingIntent: every button and row in it fills this in with
     * its own action ([MeruActions.intent], [ACTION_OPEN], [ACTION_STILL]).
     */
    private fun template(app: Context): PendingIntent = PendingIntent.getBroadcast(
        app, 0,
        // A tap on the home screen is the user waiting: delivered ahead of background broadcasts.
        Intent(app, DayWidgetReceiver::class.java).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
        // Mutable: each button fills in its own action.
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    private fun fillIn(action: String) = Intent(action)

    /** The small widget's button: the card's own action, like the list's. */
    private fun tap(app: Context, id: Int, b: MeruButton): PendingIntent {
        val i = MeruActions.intent(app, b)
        // One per widget, so two widgets never share (and overwrite) a button.
        i.data = i.data!!.buildUpon().appendPath(id.toString()).build()
        return PendingIntent.getBroadcast(app, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /**
     * A widget button was tapped: repaint every widget now, from the day it last
     * drew with the tap applied. Runs inside the broadcast, before the action is
     * saved; [refresh] follows from the action and puts the whole truth back.
     */
    fun tapped(context: Context, intent: Intent) {
        val (action, key, amount) = MeruActions.widgetTap(intent) ?: return
        val app = context.applicationContext
        runCatching {
            val d = WidgetDayStore.read(app) ?: return
            val next = d.after(action, key, amount)
            if (next == d) return
            draw(app, ids(app), next)
            // Kept after the paint: a second tap builds on this one.
            WidgetDayStore.write(app, next)
        }
    }
}

/**
 * Keeps the launcher from rebuilding the widget, which would throw away how far
 * its list is scrolled. WorkManager switches one of its own receivers on while
 * any work is waiting and off once none is, and every switch makes the launcher
 * rebuild every widget the app has; Meru's few-second follow-ups did that on
 * nearly every tap. One request that never comes due, kept while a widget is
 * placed, leaves that receiver on. (Glance does the same.)
 */
internal object WidgetKeepAlive {
    private const val WORK = "widget_keep_alive"

    fun on(context: Context) = runCatching {
        val request = OneTimeWorkRequestBuilder<WidgetKeepAliveWorker>().setInitialDelay(3650, TimeUnit.DAYS).build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, request)
    }

    fun off(context: Context) = runCatching { WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK) }

    /** On while any Meru widget (Today, Task, Tasks, Habits, Calendar) is on the home screen; off once none is. */
    fun sync(context: Context) {
        val app = context.applicationContext
        val any = runCatching {
            val m = AppWidgetManager.getInstance(app)
            m.getAppWidgetIds(ComponentName(app, DayWidgetReceiver::class.java)).isNotEmpty() ||
                m.getAppWidgetIds(ComponentName(app, TaskWidgetReceiver::class.java)).isNotEmpty() ||
                m.getAppWidgetIds(ComponentName(app, TasksWidgetReceiver::class.java)).isNotEmpty() ||
                m.getAppWidgetIds(ComponentName(app, HabitsWidgetReceiver::class.java)).isNotEmpty() ||
                m.getAppWidgetIds(ComponentName(app, CalendarWidgetReceiver::class.java)).isNotEmpty()
        }.getOrDefault(true)
        if (any) on(app) else off(app)
    }
}

class WidgetKeepAliveWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    /** Never meant to run; if it ever does, the next one waits its turn. */
    override fun doWork(): Result {
        WidgetKeepAlive.on(applicationContext)
        return Result.success()
    }
}

class DayWidgetReceiver : AppWidgetProvider() {

    /** The first Meru widget was placed. */
    override fun onEnabled(context: Context) {
        WidgetKeepAlive.sync(context)
    }

    /** The last one was removed. */
    override fun onDisabled(context: Context) {
        WidgetKeepAlive.sync(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when {
            intent.action == DayWidget.ACTION_STILL -> Unit
            intent.action == DayWidget.ACTION_OPEN -> DayWidget.openApp(context)
            MeruActions.widgetTap(intent) != null -> {
                val pending = goAsync()
                // The widget shows the tap at once; saving it and reading the day again follow.
                DayWidget.tapped(context, intent)
                MeruActions.handleAsync(context, intent) { pending.finish() }
            }
            else -> super.onReceive(context, intent)
        }
    }

    /** Android's own half-hourly tick, a first placing, a restart, an app update: read the day and draw. */
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        // A widget placed before the keep-alive existed gets it here.
        WidgetKeepAlive.sync(context)
        val pending = goAsync()
        DayWidget.refreshAsync(context) { pending.finish() }
    }

    /** Resized: the shape follows the size. */
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        val pending = goAsync()
        DayWidget.refreshAsync(context) { pending.finish() }
    }
}
