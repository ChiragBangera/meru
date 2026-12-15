package com.chiraglabs.meru.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import com.chiraglabs.meru.MainActivity
import com.chiraglabs.meru.R
import com.chiraglabs.meru.data.DayState
import com.chiraglabs.meru.data.FrequencyMode
import com.chiraglabs.meru.meru.MeruActions
import com.chiraglabs.meru.meru.MeruBead
import com.chiraglabs.meru.meru.MeruClock
import com.chiraglabs.meru.meru.MeruEngine
import com.chiraglabs.meru.meru.MeruPrefs
import com.chiraglabs.meru.meru.MeruSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * "Meru · Habits" (widgets canvas, board 2): today's habits, the last seven
 * days beside each, one tap to keep it. Every button is Meru's own action
 * ([MeruActions]); a tap paints at once from what was last drawn
 * ([HabitsCard.after]), then the day is read again.
 */
object HabitsWidget {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()

    internal const val ACTION_OPEN = "com.chiraglabs.meru.widget.HABITS_OPEN"
    internal const val ACTION_STILL = "com.chiraglabs.meru.widget.HABITS_STILL"
    private const val EXTRA_HABIT = "habit"

    private val LETTERS = intArrayOf(R.id.w_l0, R.id.w_l1, R.id.w_l2, R.id.w_l3, R.id.w_l4, R.id.w_l5, R.id.w_l6)
    private val WEEK = intArrayOf(R.id.w_w0, R.id.w_w1, R.id.w_w2, R.id.w_w3, R.id.w_w4, R.id.w_w5, R.id.w_w6)

    /** What every Habits widget last drew, for the instant paint of a tap. */
    @Volatile private var drawn: HabitsCard? = null

    internal fun ids(app: Context): IntArray = runCatching {
        AppWidgetManager.getInstance(app).getAppWidgetIds(ComponentName(app, HabitsWidgetReceiver::class.java))
    }.getOrDefault(IntArray(0))

    private suspend fun load(app: Context): HabitsCard {
        val loaded = MeruSource.load(app)
        val inputs = loaded.inputs
        val frame = MeruEngine.dayCard(inputs, MeruPrefs(app).memory())
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(MeruClock.now(app)).atZone(zone).toLocalDate()
        val days = HashMap<String, List<DayState>>()
        val weekly = HashMap<String, Pair<Int, Int>>()
        for ((key, id) in loaded.habitIds) {
            val info = loaded.plans[id] ?: continue
            days[key] = info.score.days.takeLast(7).map { it.state }
            val h = loaded.habits[id]
            if (h != null && h.frequencyMode == FrequencyMode.WEEKLY.ordinal) weekly[key] = info.keptThisWeek to h.timesPerWeek
        }
        val letters = (6 downTo 0).map { today.minusDays(it.toLong()).dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()) }
        return HabitsCard.of(
            items = inputs.items,
            days = days,
            weekly = weekly,
            letters = letters,
            weekday = today.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).uppercase(),
            nowKey = frame.now?.takeIf { it.label.startsWith("NOW") && it.key.startsWith("h:") }?.key,
            runningKey = inputs.runningKey,
            dark = runCatching { MeruBead.appDark(app) }.getOrDefault(false),
        )
    }

    /** Reads the day again and redraws every Habits widget. Costs nothing when none is placed. */
    suspend fun refresh(context: Context) {
        val app = context.applicationContext
        val ids = ids(app)
        if (ids.isEmpty()) return
        lock.withLock {
            runCatching {
                val card = load(app)
                drawn = card
                draw(app, ids, card)
            }
        }
    }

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

    /** A button: the widget shows it at once, from what it last drew; saving and reading the day follow. */
    internal fun tapped(context: Context, intent: Intent) {
        val app = context.applicationContext
        val (action, key, amount) = MeruActions.widgetTap(intent) ?: return
        val card = drawn ?: return
        val next = card.after(action, key, amount)
        drawn = next
        runCatching { draw(app, ids(app), next) }
    }

    private fun draw(app: Context, ids: IntArray, card: HabitsCard) {
        val manager = AppWidgetManager.getInstance(app)
        ids.forEach { id -> runCatching { manager.updateAppWidget(id, views(app, card)) } }
    }

    // ---- Drawing ----

    private fun views(app: Context, card: HabitsCard): RemoteViews {
        val p = WidgetPaint(card.dark)
        val rv = RemoteViews(app.packageName, R.layout.widget_habits)
        rv.tint(R.id.w_bg, p.card)
        rv.setOnClickPendingIntent(R.id.w_bg, openHabits(app))
        rv.setOnClickPendingIntent(R.id.w_head, openHabits(app))
        rv.words(R.id.w_title, card.title, p.ink)
        rv.words(R.id.w_stamp, card.stamp, p.ink2)
        rv.setInt(R.id.w_line, "setBackgroundColor", p.line)
        LETTERS.forEachIndexed { i, view ->
            rv.setTextViewText(view, card.letters.getOrElse(i) { "" })
            rv.setTextColor(view, if (i == LETTERS.lastIndex) p.ink else p.ink2)
        }
        rv.show(R.id.w_letters, !card.empty)
        if (card.empty) {
            rv.show(R.id.w_list, false)
            rv.words(R.id.w_msg, "Nothing on today. Habits you plan for today show here, ready to keep.", p.ink2)
            rv.show(R.id.w_fill, true)
            rv.pill(R.id.w_open, R.id.w_open_bg, R.id.w_open_text, "Open Meru", p.sunken, p.ink)
            rv.setOnClickPendingIntent(R.id.w_open, openHabits(app))
            return rv
        }
        rv.show(R.id.w_msg, false)
        rv.show(R.id.w_fill, false)
        rv.show(R.id.w_open, false)
        rv.show(R.id.w_list, true)
        rv.setPendingIntentTemplate(R.id.w_list, template(app))
        val list = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1)
        val used = HashSet<Long>()
        card.rows.forEach { r ->
            var itemId = r.key.hashCode().toLong()
            while (!used.add(itemId)) itemId++
            list.addItem(itemId, row(app, r, p))
        }
        rv.setRemoteAdapter(R.id.w_list, list.build())
        return rv
    }

    private fun row(app: Context, r: HabitLine, p: WidgetPaint): RemoteViews {
        val rv = RemoteViews(app.packageName, R.layout.widget_habits_row)
        rv.words(R.id.w_hname, r.name, p.ink)
        rv.words(R.id.w_hsub, r.sub, if (r.now) p.nowText else p.ink2)
        rv.setOnClickFillInIntent(R.id.w_hrow, Intent(ACTION_OPEN).putExtra(EXTRA_HABIT, MeruSource.idOf(r.key) ?: -1L))
        WEEK.forEachIndexed { i, view ->
            val d = r.week.getOrElse(i) { WeekDot.OPEN }
            rv.setImageViewResource(view, if (d == WeekDot.KEPT) R.drawable.widget_dot else R.drawable.widget_dot_ring)
            rv.tint(view, when (d) { WeekDot.KEPT -> p.kept; WeekDot.TODAY -> p.ink; WeekDot.OPEN -> p.ink3 })
        }
        rv.setContentDescription(R.id.w_week, r.weekSay)
        val b = r.button
        rv.show(R.id.w_hpill, r.act == HabitAct.PILL && b != null)
        rv.show(R.id.w_htick, r.act == HabitAct.RING || r.act == HabitAct.DONE)
        when (r.act) {
            HabitAct.PILL -> if (b != null) {
                val now = r.now && b.action == com.chiraglabs.meru.meru.MeruAction.START
                rv.pill(R.id.w_hpill, R.id.w_hpill_bg, R.id.w_hpill_text, b.label, if (now) p.nowFill else p.sunken, if (now) p.onNow else p.ink)
                rv.setContentDescription(R.id.w_hpill, b.say ?: "${b.label} ${r.name}")
                rv.setOnClickFillInIntent(R.id.w_hpill, MeruActions.intent(app, b, HabitsWidgetReceiver::class.java))
            }
            HabitAct.RING -> {
                rv.setImageViewResource(R.id.w_hmark, R.drawable.widget_ring)
                rv.tint(R.id.w_hmark, p.ink3)
                rv.show(R.id.w_hcheck, false)
                rv.setContentDescription(R.id.w_htick, b?.say ?: "Mark ${r.name} done")
                rv.setOnClickFillInIntent(R.id.w_htick, b?.let { MeruActions.intent(app, it, HabitsWidgetReceiver::class.java) } ?: Intent(ACTION_STILL))
            }
            HabitAct.DONE -> {
                rv.setImageViewResource(R.id.w_hmark, R.drawable.widget_disc)
                rv.tint(R.id.w_hmark, p.kept)
                rv.show(R.id.w_hcheck, true)
                rv.tint(R.id.w_hcheck, p.onKept)
                rv.setContentDescription(R.id.w_htick, "${r.name} kept today")
                rv.setOnClickFillInIntent(R.id.w_htick, Intent(ACTION_STILL))
            }
            HabitAct.NONE -> Unit
        }
        return rv
    }

    private fun template(app: Context): PendingIntent = PendingIntent.getBroadcast(
        app, 0,
        Intent(app, HabitsWidgetReceiver::class.java).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    private fun openHabits(app: Context): PendingIntent = PendingIntent.getActivity(
        app, 4,
        Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_OPEN_TAB, "habits"),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** A row's body: that habit's page in Meru (its timer, while one runs for it). */
    internal fun open(context: Context, habitId: Long) {
        val name = drawn?.rows?.firstOrNull { MeruSource.idOf(it.key) == habitId }?.name
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (habitId > 0 && name != null) {
            intent.putExtra(MainActivity.EXTRA_HABIT_ID, habitId).putExtra(MainActivity.EXTRA_HABIT_TITLE, name)
        } else {
            intent.putExtra(MainActivity.EXTRA_OPEN_TAB, "habits")
        }
        runCatching { context.startActivity(intent) }
    }
}

class HabitsWidgetReceiver : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        WidgetKeepAlive.sync(context)
    }

    override fun onDisabled(context: Context) {
        WidgetKeepAlive.sync(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when {
            intent.action == HabitsWidget.ACTION_STILL -> Unit
            intent.action == HabitsWidget.ACTION_OPEN -> HabitsWidget.open(context, intent.getLongExtra("habit", -1L))
            MeruActions.widgetTap(intent) != null -> {
                val pending = goAsync()
                HabitsWidget.tapped(context, intent)
                MeruActions.handleAsync(context, intent) { pending.finish() }
            }
            else -> super.onReceive(context, intent)
        }
    }

    /** Android's half-hourly tick, a placing, an update: read the day and draw. */
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetKeepAlive.sync(context)
        val pending = goAsync()
        HabitsWidget.refreshAsync(context) { pending.finish() }
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) = Unit
}
