package com.chiraglabs.meru.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.CalendarContract
import android.text.format.DateFormat
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.chiraglabs.meru.MainActivity
import com.chiraglabs.meru.R
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.meru.MeruClock
import com.chiraglabs.meru.meru.MeruSource
import com.chiraglabs.meru.ui.calendar.CalendarModel
import com.chiraglabs.meru.ui.calendar.ItemLook
import com.chiraglabs.meru.ui.calendar.readable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit

/**
 * "Meru · Calendar" (widgets canvas, board 2): this week on top, today circled,
 * then what's left of today and all of tomorrow, hour by hour. It reads the
 * Calendar tab's own items, Google's events among them. A day on top opens Meru's
 * Calendar on that day, a row opens its habit, task or event there, and + adds to
 * today. Only days and ids travel in the taps; Meru looks the rest up on arrival. It redraws when the day changes, and on its own when something
 * starts or ends, so "now" never stays on a block that's over.
 */
object CalendarWidget {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()

    internal const val ACTION_OPEN_DAY = "com.chiraglabs.meru.widget.CALENDAR_DAY"
    internal const val EXTRA_DAY = "day"
    internal const val EXTRA_ITEM = "item"
    private const val WATCH = "calendar-widget-watch"
    private const val TICK = "calendar-widget-tick"

    private const val ITEM_LABEL = 1
    private const val ITEM_ROW = 2
    private const val ITEM_EMPTY = 3

    private val COLS = intArrayOf(R.id.w_c0, R.id.w_c1, R.id.w_c2, R.id.w_c3, R.id.w_c4, R.id.w_c5, R.id.w_c6)
    private val LETTERS = intArrayOf(R.id.w_cl0, R.id.w_cl1, R.id.w_cl2, R.id.w_cl3, R.id.w_cl4, R.id.w_cl5, R.id.w_cl6)
    private val CIRCLES = intArrayOf(R.id.w_cc0, R.id.w_cc1, R.id.w_cc2, R.id.w_cc3, R.id.w_cc4, R.id.w_cc5, R.id.w_cc6)
    private val NUMBERS = intArrayOf(R.id.w_cn0, R.id.w_cn1, R.id.w_cn2, R.id.w_cn3, R.id.w_cn4, R.id.w_cn5, R.id.w_cn6)

    internal fun ids(app: Context): IntArray = runCatching {
        AppWidgetManager.getInstance(app).getAppWidgetIds(ComponentName(app, CalendarWidgetReceiver::class.java))
    }.getOrDefault(IntArray(0))

    /** The card, and the minute of today it next changes (something starts or ends), if any. */
    private suspend fun load(app: Context): Pair<CalendarCard, Int?> {
        val repo = (app as MeruApp).repository
        val loaded = MeruSource.load(app)
        val zone = ZoneId.systemDefault()
        val now = MeruClock.now(app)
        val today = Schedule.startOfDayMillis(now)
        val tomorrow = CalendarModel.nextDay(today, zone)
        val date = CalendarModel.localDate(today, zone)
        val nowMinute = CalendarModel.minuteOf(now, today, zone)
        val habits = loaded.habits.values.toList()
        val scores = loaded.plans.mapValues { it.value.score }
        val book = repo.planBook.first()
        val tasks = repo.tasks.first()
        val google = app.googleCalendar.read(today, CalendarModel.nextDay(tomorrow, zone))
        val todayItems = CalendarModel.items(habits, scores, book, tasks, today, today, nowMinute, zone, google)
        val tomorrowItems = CalendarModel.items(habits, scores, book, tasks, tomorrow, today, nowMinute, zone, google)
        val monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val card = CalendarCard.of(
            weekDays = (0L..6L).map { monday.plusDays(it) },
            today = date,
            todayItems = todayItems,
            tomorrowItems = tomorrowItems,
            now = now,
            is24 = DateFormat.is24HourFormat(app),
            minutes = { item ->
                val h = item.habit
                when {
                    h == null -> 0
                    // Under way: until its window closes.
                    item.look == ItemLook.NOW -> book.windowFor(h, today)?.let { w -> w.endMinute - (item.minute ?: w.startMinute) } ?: CalendarModel.displayMinutes(h)
                    else -> CalendarModel.displayMinutes(h)
                }
            },
            dark = runCatching { WidgetTheme.appDark(app) }.getOrDefault(false),
            foot = CalendarCard.foot(google),
            zone = zone,
        )
        // The next start or end today: "now" moves then.
        val changes = todayItems.mapNotNull { item ->
            val m = item.minute ?: return@mapNotNull null
            val h = item.habit
            when {
                item.look == ItemLook.NOW && h != null -> book.windowFor(h, today)?.endMinute?.plus(1)
                m > nowMinute -> m
                else -> null
            }
        }.filter { it > nowMinute } + listOfNotNull(CalendarCard.nextChange(todayItems, now)?.takeIf { it < tomorrow }?.let { CalendarModel.minuteOf(it, today, zone) })
        return card to changes.minOrNull()
    }

    suspend fun refresh(context: Context) {
        val app = context.applicationContext
        val ids = ids(app)
        if (ids.isEmpty()) return
        lock.withLock {
            runCatching {
                val (card, next) = load(app)
                val manager = AppWidgetManager.getInstance(app)
                ids.forEach { id -> runCatching { manager.updateAppWidget(id, views(app, card)) } }
                tickAt(app, next)
                watch(app)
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

    /** Redraw at [minute] of today (else just after midnight), when "now" next moves. */
    private fun tickAt(app: Context, minute: Int?) {
        val zone = ZoneId.systemDefault()
        val now = MeruClock.now(app)
        val today = Schedule.startOfDayMillis(now)
        val at = if (minute != null) today + minute * 60_000L else CalendarModel.nextDay(today, zone) + 60_000L
        val delay = (at - now).coerceAtLeast(30_000L)
        val work = OneTimeWorkRequestBuilder<CalendarTickWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
        runCatching { WorkManager.getInstance(app).enqueueUniqueWork(TICK, ExistingWorkPolicy.REPLACE, work) }
    }

    internal fun stopTicks(app: Context) {
        runCatching { WorkManager.getInstance(app).cancelUniqueWork(TICK) }
        runCatching { WorkManager.getInstance(app).cancelUniqueWork(WATCH) }
    }

    /** Asks Android to wake Meru when the phone's calendar changes, so an event moved in Google moves here too. */
    internal fun watch(app: Context, again: Boolean = false) {
        val google = (app as MeruApp).googleCalendar
        val manager = WorkManager.getInstance(app)
        if (google.choices.state.value.calendars.isEmpty() || !google.allowed()) { manager.cancelUniqueWork(WATCH); return }
        val work = OneTimeWorkRequestBuilder<CalendarChangedWorker>().setConstraints(
            Constraints.Builder().addContentUriTrigger(CalendarContract.CONTENT_URI, true)
                // A sync makes many changes at once.
                .setTriggerContentUpdateDelay(2, TimeUnit.SECONDS).setTriggerContentMaxDelay(20, TimeUnit.SECONDS).build(),
        ).build()
        manager.enqueueUniqueWork(WATCH, if (again) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP, work)
    }

    // ---- Drawing ----

    private fun views(app: Context, card: CalendarCard): RemoteViews {
        val p = WidgetPaint(card.dark)
        val rv = RemoteViews(app.packageName, R.layout.widget_calendar)
        rv.tint(R.id.w_bg, p.card)
        rv.setOnClickPendingIntent(R.id.w_bg, openDay(app, null))
        rv.setInt(R.id.w_line, "setBackgroundColor", p.line)
        card.week.forEachIndexed { i, d ->
            if (i >= COLS.size) return@forEachIndexed
            rv.setTextViewText(LETTERS[i], d.letter)
            rv.setTextColor(LETTERS[i], p.ink2)
            rv.setTextViewText(NUMBERS[i], d.number.toString())
            rv.setTextColor(NUMBERS[i], if (d.today) p.card else p.ink)
            rv.setViewVisibility(CIRCLES[i], if (d.today) android.view.View.VISIBLE else android.view.View.INVISIBLE)
            if (d.today) rv.tint(CIRCLES[i], p.ink)
            rv.setContentDescription(COLS[i], d.say)
            rv.setOnClickPendingIntent(COLS[i], openDay(app, d.date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()))
        }
        rv.setPendingIntentTemplate(R.id.w_list, template(app))
        rv.tint(R.id.w_add_bg, p.ink)
        rv.tint(R.id.w_add_icon, p.card)
        card.week.firstOrNull { it.today }?.let { rv.setContentDescription(R.id.w_add, it.say.replaceFirst("Show", "Add on")) }
        rv.setOnClickPendingIntent(R.id.w_add, openItem(app, 18, ADD))
        rv.words(R.id.w_foot, card.foot, p.ink)
        rv.setOnClickPendingIntent(R.id.w_foot, openItem(app, 19, ACCESS))
        // The list ends above the line, not under it.
        rv.setViewLayoutMargin(R.id.w_list, RemoteViews.MARGIN_BOTTOM, if (card.foot.isEmpty()) 0f else 60f, TypedValue.COMPLEX_UNIT_DIP)
        val list = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(3)
        val used = HashSet<Long>()
        fun add(kind: Int, key: String, view: RemoteViews) {
            var itemId = (key.hashCode().toLong() shl 2) or kind.toLong()
            while (!used.add(itemId)) itemId += 4
            list.addItem(itemId, view)
        }
        val zone = ZoneId.systemDefault()
        val today = card.week.firstOrNull { it.today }?.date
        card.sections.forEachIndexed { s, section ->
            val day = today?.plusDays(s.toLong())?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
            val label = RemoteViews(app.packageName, R.layout.widget_calendar_label)
            label.words(R.id.w_label, section.label, p.ink2)
            add(ITEM_LABEL, "label:$s", label)
            if (section.entries.isEmpty()) {
                val empty = RemoteViews(app.packageName, R.layout.widget_calendar_empty)
                empty.words(R.id.w_cempty, section.empty, p.ink2)
                empty.setOnClickFillInIntent(R.id.w_cempty, Intent(ACTION_OPEN_DAY).putExtra(EXTRA_DAY, day ?: -1L))
                add(ITEM_EMPTY, "empty:$s", empty)
            }
            section.entries.forEach { e ->
                val row = RemoteViews(app.packageName, R.layout.widget_calendar_row)
                row.words(R.id.w_ctime, e.time, if (e.now) p.nowText else p.ink2)
                row.tint(R.id.w_cbar, if (e.now) p.nowFill else p.bar)
                row.words(R.id.w_cname, e.name, p.ink)
                row.words(R.id.w_csub, e.sub, p.ink2)
                row.show(R.id.w_cevent, e.calendar != null)
                e.calendar?.let { row.tint(R.id.w_cevent, readable(it, p.card, p.ink)) }
                row.show(R.id.w_ctask, e.taskId != null)
                row.tint(R.id.w_ctask, p.ink3)
                row.setOnClickFillInIntent(R.id.w_crow, Intent(ACTION_OPEN_DAY).putExtra(EXTRA_DAY, day ?: -1L).putExtra(EXTRA_ITEM, e.key))
                add(ITEM_ROW, "$s:${e.key}", row)
            }
        }
        rv.setRemoteAdapter(R.id.w_list, list.build())
        return rv
    }

    private fun template(app: Context): PendingIntent = PendingIntent.getBroadcast(
        app, 0,
        Intent(app, CalendarWidgetReceiver::class.java).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    /** Meru's Calendar on [day] (null: today), and there [item]: a row's key, [ADD] or [ACCESS]. */
    internal fun dayIntent(context: Context, day: Long?, item: String? = null): Intent = Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        .putExtra(MainActivity.EXTRA_OPEN_TAB, "calendar")
        .apply {
            if (day != null && day > 0) putExtra(MainActivity.EXTRA_CALENDAR_DAY, day)
            if (item != null) putExtra(MainActivity.EXTRA_CALENDAR_ITEM, item)
        }

    private fun openItem(app: Context, code: Int, item: String): PendingIntent =
        PendingIntent.getActivity(app, code, dayIntent(app, null, item), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun openDay(app: Context, day: Long?): PendingIntent = PendingIntent.getActivity(
        app, 20 + (day?.let { (it / 86_400_000L % 1000).toInt() } ?: 0),
        dayIntent(app, day),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    internal fun open(context: Context, day: Long, item: String?) {
        runCatching { context.startActivity(dayIntent(context, day.takeIf { it > 0 }, item)) }
    }

    /** The + and the line about missing meetings, in place of a row's key. */
    const val ADD = "add"
    const val ACCESS = "access"
}

/** The phone's calendar changed: the widget follows, and waits for the next change. */
class CalendarChangedWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        CalendarWidget.refresh(applicationContext)
        if (CalendarWidget.ids(applicationContext).isNotEmpty()) CalendarWidget.watch(applicationContext, again = true)
        return Result.success()
    }
}

/** Redraws the Calendar widget when "now" moves on (a block starts or ends, or midnight). */
class CalendarTickWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        CalendarWidget.refresh(applicationContext)
        return Result.success()
    }
}

class CalendarWidgetReceiver : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        WidgetKeepAlive.sync(context)
    }

    override fun onDisabled(context: Context) {
        WidgetKeepAlive.sync(context)
        CalendarWidget.stopTicks(context.applicationContext)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            CalendarWidget.ACTION_OPEN_DAY -> CalendarWidget.open(context, intent.getLongExtra(CalendarWidget.EXTRA_DAY, -1L), intent.getStringExtra(CalendarWidget.EXTRA_ITEM))
            else -> super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetKeepAlive.sync(context)
        val pending = goAsync()
        CalendarWidget.refreshAsync(context) { pending.finish() }
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) = Unit
}
