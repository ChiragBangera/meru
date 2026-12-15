package com.chiraglabs.meru.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.StrikethroughSpan
import android.widget.RemoteViews
import com.chiraglabs.meru.MainActivity
import com.chiraglabs.meru.R
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.meru.MeruBead
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

/**
 * "Meru · Tasks" (widgets canvas, board 2): overdue, today, then the rest, a
 * tick on every task. A tick strikes the task at once where it is; a beat
 * later it moves down to Done today, where a second tap brings it back. The +
 * opens "New task" over the home screen (board 3), and what was added shows on
 * a sunken row, "just added", for a few seconds.
 */
object TasksWidget {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()

    internal const val ACTION_TICK = "com.chiraglabs.meru.widget.TASKS_TICK"
    internal const val ACTION_OPEN = "com.chiraglabs.meru.widget.TASKS_OPEN"
    private const val EXTRA_TASK = "task"

    private const val SINK_MS = 1_000L
    private const val FRESH_MS = 8_000L

    private const val ITEM_LABEL = 1
    private const val ITEM_ROW = 2
    private const val ITEM_KINDS = 2

    /** What every Tasks widget last drew: the same list on each, so one is enough. */
    @Volatile private var drawn: TasksCard? = null

    /** The task just added from the + and when, for its "just added" band. */
    @Volatile private var fresh: Pair<Long, Long>? = null

    internal fun ids(app: Context): IntArray = runCatching {
        AppWidgetManager.getInstance(app).getAppWidgetIds(ComponentName(app, TasksWidgetReceiver::class.java))
    }.getOrDefault(IntArray(0))

    private suspend fun load(app: Context): TasksCard {
        val tasks = (app as MeruApp).repository.tasks.first()
        val dark = runCatching { MeruBead.appDark(app) }.getOrDefault(false)
        val justAdded = fresh?.takeIf { System.currentTimeMillis() - it.second < FRESH_MS }?.first
        return TasksCard.of(tasks, LocalDate.now(), DateFormat.is24HourFormat(app), dark, justAdded)
    }

    /** Reads every task again and redraws every Tasks widget. Costs nothing when none is placed. */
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

    /** The + added [taskId]: it shows "just added" for a few seconds, then reads as any other. */
    fun added(context: Context, taskId: Long) {
        val app = context.applicationContext
        fresh = taskId to System.currentTimeMillis()
        scope.launch {
            refresh(app)
            delay(FRESH_MS)
            refresh(app)
        }
    }

    private fun draw(app: Context, ids: IntArray, card: TasksCard) {
        val manager = AppWidgetManager.getInstance(app)
        ids.forEach { id -> runCatching { manager.updateAppWidget(id, views(app, card)) } }
    }

    /** A tick: struck at once where it is, saved, and a beat later the list sorts itself. */
    internal fun act(context: Context, intent: Intent, done: () -> Unit) {
        val app = context.applicationContext
        val taskId = intent.getLongExtra(EXTRA_TASK, -1L)
        scope.launch {
            try {
                val card = drawn ?: load(app).also { drawn = it }
                val next = card.toggled(taskId)
                drawn = next
                draw(app, ids(app), next)
                (app as MeruApp).repository.toggleTask(taskId)
                delay(SINK_MS)
                refresh(app)
            } catch (_: Exception) {
            } finally {
                done()
            }
        }
    }

    /** A row's body: that task opens in Meru, in its editor. */
    internal fun open(context: Context, taskId: Long) {
        runCatching { context.startActivity(openTask(context, taskId)) }
    }

    internal fun openTask(context: Context, taskId: Long): Intent = Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        .putExtra(MainActivity.EXTRA_OPEN_TAB, "tasks")
        .putExtra(MainActivity.EXTRA_OPEN_TASK, taskId)

    // ---- Drawing ----

    private fun views(app: Context, card: TasksCard): RemoteViews {
        val p = WidgetPaint(card.dark)
        val rv = RemoteViews(app.packageName, R.layout.widget_tasks)
        rv.tint(R.id.w_bg, p.card)
        rv.setOnClickPendingIntent(R.id.w_bg, openTasks(app))
        rv.setOnClickPendingIntent(R.id.w_head, openTasks(app))
        rv.setInt(R.id.w_line, "setBackgroundColor", p.line)
        rv.words(R.id.w_title, card.title, if (card.titleOverdue) p.overdue else p.ink)
        rv.words(R.id.w_stamp, card.stamp, p.ink2)
        rv.show(R.id.w_add, true)
        rv.tint(R.id.w_add_bg, p.sunken)
        rv.tint(R.id.w_add_icon, p.ink)
        rv.setContentDescription(R.id.w_add, "Add a task")
        rv.setOnClickPendingIntent(R.id.w_add, newTask(app))
        rv.show(R.id.w_pick, false)
        if (card.empty) {
            rv.show(R.id.w_list, false)
            rv.words(R.id.w_msg, "No tasks yet. Tap + to add one.", p.ink2)
            rv.show(R.id.w_fill, true)
            return rv
        }
        rv.show(R.id.w_msg, false)
        rv.show(R.id.w_fill, false)
        rv.show(R.id.w_list, true)
        rv.setPendingIntentTemplate(R.id.w_list, template(app))
        rv.setRemoteAdapter(R.id.w_list, items(app, card, p))
        return rv
    }

    private fun items(app: Context, card: TasksCard, p: WidgetPaint): RemoteViews.RemoteCollectionItems {
        val list = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(ITEM_KINDS)
        val used = HashSet<Long>()
        fun add(kind: Int, key: Long, view: RemoteViews) {
            var itemId = (key shl 2) or kind.toLong()
            while (!used.add(itemId)) itemId += 4
            list.addItem(itemId, view)
        }
        card.sections.forEach { s ->
            val label = RemoteViews(app.packageName, R.layout.widget_tasks_label)
            label.words(R.id.w_label, s.label, if (s.red) p.overdue else p.ink2)
            add(ITEM_LABEL, s.key.hashCode().toLong(), label)
            s.rows.forEach { r -> add(ITEM_ROW, r.id, row(app, r, p)) }
        }
        return list.build()
    }

    private fun row(app: Context, r: TasksRow, p: WidgetPaint): RemoteViews {
        val rv = RemoteViews(app.packageName, R.layout.widget_tasks_row)
        rv.show(R.id.w_hl, r.fresh)
        if (r.fresh) rv.tint(R.id.w_hl, p.sunken)
        val name: CharSequence = if (r.done) {
            SpannableString(r.name).apply { setSpan(StrikethroughSpan(), 0, r.name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        } else {
            r.name
        }
        rv.words(R.id.w_tname, name, if (r.done) p.ink2 else p.ink)
        rv.words(R.id.w_tsub, r.sub, p.ink2)
        rv.setOnClickFillInIntent(R.id.w_trow, Intent(ACTION_OPEN).putExtra(EXTRA_TASK, r.id))
        if (r.list) {
            // A list that never ends: its chevron opens it, like the row.
            rv.show(R.id.w_tbox, false)
            rv.show(R.id.w_tcheck, false)
            rv.show(R.id.w_tchev, true)
            rv.tint(R.id.w_tchev, p.ink2)
            rv.setContentDescription(R.id.w_ttick, "Open ${r.name}")
            rv.setOnClickFillInIntent(R.id.w_ttick, Intent(ACTION_OPEN).putExtra(EXTRA_TASK, r.id))
        } else {
            rv.show(R.id.w_tchev, false)
            rv.show(R.id.w_tbox, true)
            rv.setImageViewResource(R.id.w_tbox, if (r.done) R.drawable.widget_box22 else R.drawable.widget_box22_ring)
            rv.tint(R.id.w_tbox, if (r.done) p.ink else p.ink3)
            rv.show(R.id.w_tcheck, r.done)
            rv.tint(R.id.w_tcheck, p.card)
            rv.setContentDescription(R.id.w_ttick, if (r.done) "${r.name}, done. Tap to undo" else "Mark ${r.name} done")
            rv.setOnClickFillInIntent(R.id.w_ttick, Intent(ACTION_TICK).putExtra(EXTRA_TASK, r.id))
        }
        return rv
    }

    private fun template(app: Context): PendingIntent = PendingIntent.getBroadcast(
        app, 0,
        Intent(app, TasksWidgetReceiver::class.java).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    private fun openTasks(app: Context): PendingIntent = PendingIntent.getActivity(
        app, 2,
        Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_OPEN_TAB, "tasks"),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun newTask(app: Context): PendingIntent = PendingIntent.getActivity(
        app, 3,
        Intent(app, TaskWidgetNewActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

class TasksWidgetReceiver : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        WidgetKeepAlive.sync(context)
    }

    override fun onDisabled(context: Context) {
        WidgetKeepAlive.sync(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            TasksWidget.ACTION_TICK -> {
                val pending = goAsync()
                TasksWidget.act(context, intent) { pending.finish() }
            }
            TasksWidget.ACTION_OPEN -> TasksWidget.open(context, intent.getLongExtra("task", -1L))
            else -> super.onReceive(context, intent)
        }
    }

    /** Android's half-hourly tick (Today and Tomorrow move on at midnight), a placing, an update. */
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetKeepAlive.sync(context)
        val pending = goAsync()
        TasksWidget.refreshAsync(context) { pending.finish() }
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) = Unit
}
