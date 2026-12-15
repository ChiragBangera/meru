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
import android.text.style.UnderlineSpan
import android.widget.RemoteViews
import com.chiraglabs.meru.MainActivity
import com.chiraglabs.meru.R
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.meru.MeruBead
import com.chiraglabs.meru.ui.tasks.TaskWords
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/**
 * "Meru · Task" (widgets canvas, board 4): one task on the home screen with its
 * checklist. Tick an item and it's struck through at once, where it is; a beat
 * later it sinks under what's left. Ticked items stay until "Clear N done". The
 * + opens "Add to <task>" over the home screen ([TaskWidgetAddActivity]). A task
 * that never ends stays for good; one that comes back moves on to its next one;
 * any other leaves once it's done.
 */
object TaskWidget {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()

    internal const val ACTION_TICK = "com.chiraglabs.meru.widget.TASK_TICK"
    internal const val ACTION_EDIT = "com.chiraglabs.meru.widget.TASK_EDIT"
    internal const val ACTION_DONE = "com.chiraglabs.meru.widget.TASK_DONE"
    internal const val ACTION_CLEAR = "com.chiraglabs.meru.widget.TASK_CLEAR"
    internal const val ACTION_PINNED = "com.chiraglabs.meru.widget.TASK_PINNED"
    internal const val EXTRA_TASK = "task"
    private const val EXTRA_WIDGET = "widget"
    internal const val EXTRA_INDEX = "index"
    internal const val EXTRA_TITLE = "title"

    /** The beat between a tick and the list sorting itself (board 4: struck at once, sinks a second later). */
    private const val SINK_MS = 1_000L

    // The list's kinds of item; the count never changes, so the launcher can reuse its views.
    private const val ITEM_ROW = 1
    private const val ITEM_CLEAR = 2
    private const val ITEM_NOTE = 3
    private const val ITEM_KINDS = 3

    /** What each widget last drew, so a tap repaints at once. */
    private val drawn = ConcurrentHashMap<Int, TaskCard>()

    internal fun ids(app: Context): IntArray = runCatching {
        AppWidgetManager.getInstance(app).getAppWidgetIds(ComponentName(app, TaskWidgetReceiver::class.java))
    }.getOrDefault(IntArray(0))

    /** Settings-free: which task each widget shows, by widget id. Never backed up (ids belong to this phone). */
    internal object Bindings {
        private const val FILE = "task_widgets.json"
        private fun file(app: Context) = File(app.noBackupFilesDir, FILE)

        @Synchronized
        fun all(app: Context): Map<Int, Long> = runCatching {
            val f = file(app)
            if (!f.exists()) return@runCatching emptyMap()
            val o = JSONObject(f.readText())
            o.keys().asSequence().associate { it.toInt() to o.getLong(it) }
        }.getOrDefault(emptyMap())

        fun of(app: Context, widget: Int): Long? = all(app)[widget]

        @Synchronized
        fun write(app: Context, map: Map<Int, Long>) {
            runCatching {
                val o = JSONObject()
                map.forEach { (k, v) -> o.put(k.toString(), v) }
                val f = file(app)
                val tmp = File(f.parentFile, "$FILE.tmp")
                tmp.writeText(o.toString())
                if (!tmp.renameTo(f)) f.writeText(o.toString())
            }
        }
    }

    /** [widget] shows [taskId] from now on: picked in "Show which task?" or pinned from the task. */
    fun bind(context: Context, widget: Int, taskId: Long) {
        val app = context.applicationContext
        Bindings.write(app, Bindings.all(app) + (widget to taskId))
        drawn.remove(widget)
    }

    internal fun unbind(context: Context, widgets: IntArray) {
        val app = context.applicationContext
        Bindings.write(app, Bindings.all(app) - widgets.toSet())
        widgets.forEach { drawn.remove(it) }
    }

    /**
     * Edit task › Add to home screen: asks the launcher to place a Task widget
     * showing [taskId]. The launcher calls back with the new widget's id.
     */
    fun pin(context: Context, taskId: Long) {
        val app = context.applicationContext
        val manager = AppWidgetManager.getInstance(app)
        val placed = Intent(app, TaskWidgetReceiver::class.java).setAction(ACTION_PINNED).putExtra(EXTRA_TASK, taskId)
        // Mutable: the launcher adds the new widget's id.
        val callback = PendingIntent.getBroadcast(app, taskId.hashCode(), placed, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        val asked = runCatching {
            manager.isRequestPinAppWidgetSupported &&
                manager.requestPinAppWidget(ComponentName(app, TaskWidgetReceiver::class.java), null, callback)
        }.getOrDefault(false)
        if (!asked) {
            android.widget.Toast.makeText(
                context, "Hold an empty spot on your home screen, then Widgets › Meru · Task", android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }

    // ---- Reading ----

    private suspend fun card(app: Context, widget: Int, dark: Boolean): Pair<TaskCard?, Boolean> {
        val repo = (app as MeruApp).repository
        val id = Bindings.of(app, widget) ?: return null to false
        var task = repo.taskById(id) ?: return null to true
        // Comes back: once done, the widget moves on to the next one.
        if (task.done && !task.neverEnds) {
            repo.nextOf(task.id)?.let { next ->
                bind(app, widget, next.id)
                task = next
            }
        }
        return TaskCard.of(task, due(app, task), dark) to false
    }

    /** "Today, 9:00 am" · "Sat" · "": under a task with no checklist. */
    private fun due(app: Context, t: TaskEntity): String {
        val at = t.dueAt ?: return ""
        val zone = ZoneId.systemDefault()
        val dt = Instant.ofEpochMilli(at).atZone(zone)
        val day = TaskWords.day(dt.toLocalDate(), LocalDate.now(zone))
        return if (t.allDay) day else day + ", " + TaskWords.clockFull(dt.hour * 60 + dt.minute, DateFormat.is24HourFormat(app))
    }

    /** Reads every placed Task widget's task again and redraws it. Costs nothing when none is placed. */
    suspend fun refresh(context: Context) {
        val app = context.applicationContext
        val ids = ids(app)
        if (ids.isEmpty()) return
        lock.withLock {
            val dark = runCatching { MeruBead.appDark(app) }.getOrDefault(false)
            val manager = AppWidgetManager.getInstance(app)
            ids.forEach { id ->
                runCatching {
                    val (card, gone) = card(app, id, dark)
                    if (card != null) drawn[id] = card else drawn.remove(id)
                    manager.updateAppWidget(id, views(app, id, card, gone, dark))
                }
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

    // ---- Taps ----

    /**
     * A tick, a task's own tick or "Clear N done": every widget showing the task
     * repaints at once, then it's saved, and a beat later the list sorts itself.
     */
    internal fun act(context: Context, intent: Intent, done: () -> Unit) {
        val app = context.applicationContext
        val widget = intent.getIntExtra(EXTRA_WIDGET, AppWidgetManager.INVALID_APPWIDGET_ID)
        scope.launch {
            try {
                val repo = (app as MeruApp).repository
                val card = drawn[widget]
                    ?: card(app, widget, runCatching { MeruBead.appDark(app) }.getOrDefault(false)).first?.also { drawn[widget] = it }
                    ?: return@launch
                val index = intent.getIntExtra(EXTRA_INDEX, -1)
                val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
                val next = when (intent.action) {
                    ACTION_TICK -> card.toggled(index)
                    ACTION_CLEAR -> card.cleared()
                    else -> card.copy(done = !card.done)
                }
                paint(app, next)
                when (intent.action) {
                    ACTION_TICK -> repo.toggleChecklistItem(card.taskId, index, title)
                    ACTION_CLEAR -> repo.clearDoneItems(card.taskId)
                    else -> repo.toggleTask(card.taskId)
                }
                if (intent.action == ACTION_TICK) delay(SINK_MS)
                refresh(app)
            } catch (_: Exception) {
            } finally {
                done()
            }
        }
    }

    /** Draws [card] on every widget showing its task, straight away. */
    private fun paint(app: Context, card: TaskCard) {
        val manager = AppWidgetManager.getInstance(app)
        ids(app).filter { drawn[it]?.taskId == card.taskId }.forEach { id ->
            drawn[id] = card
            runCatching { manager.updateAppWidget(id, views(app, id, card, gone = false, dark = card.dark)) }
        }
    }

    // ---- Drawing ----

    private fun views(app: Context, id: Int, card: TaskCard?, gone: Boolean, dark: Boolean): RemoteViews {
        val p = WidgetPaint(card?.dark ?: dark)
        val rv = RemoteViews(app.packageName, R.layout.widget_task)
        rv.tint(R.id.w_bg, p.card)
        rv.setOnClickPendingIntent(R.id.w_bg, openTasks(app))
        // The title opens the task itself, in its editor.
        rv.setOnClickPendingIntent(R.id.w_head, card?.let { openTask(app, id, it.taskId) } ?: openTasks(app))
        rv.setInt(R.id.w_line, "setBackgroundColor", p.line)

        // No task to show: never picked, deleted, or done and gone.
        val finished = card != null && card.done && !card.neverEnds
        if (card == null || finished) {
            rv.words(R.id.w_title, card?.title ?: "Meru · Task", p.ink)
            rv.words(R.id.w_stamp, card?.stamp.orEmpty(), p.ink2)
            rv.show(R.id.w_add, false)
            rv.show(R.id.w_list, false)
            rv.words(
                R.id.w_msg,
                when {
                    finished -> "Done and off your list. Pick another task, or hold this widget to remove it."
                    gone -> "That task was deleted."
                    else -> "Keep one task and its checklist here, like Shopping."
                },
                p.ink2,
            )
            rv.show(R.id.w_fill, true)
            rv.pill(R.id.w_pick, R.id.w_pick_bg, R.id.w_pick_text, if (card == null && !gone) "Pick a task" else "Pick another task", p.sunken, p.ink)
            rv.setOnClickPendingIntent(R.id.w_pick, pick(app, id))
            return rv
        }

        rv.words(R.id.w_title, card.title, p.ink)
        rv.words(R.id.w_stamp, card.stamp, p.ink2)
        rv.show(R.id.w_add, true)
        rv.tint(R.id.w_add_bg, p.sunken)
        rv.tint(R.id.w_add_icon, p.ink)
        rv.setContentDescription(R.id.w_add, "Add to ${card.title}")
        rv.setOnClickPendingIntent(R.id.w_add, add(app, id, card))
        rv.show(R.id.w_msg, false)
        rv.show(R.id.w_fill, false)
        rv.show(R.id.w_pick, false)
        rv.show(R.id.w_list, true)
        rv.setPendingIntentTemplate(R.id.w_list, template(app))
        rv.setRemoteAdapter(R.id.w_list, items(app, id, card, p))
        return rv
    }

    /** The list: the note over a finished list, every item, then "Clear N done". Stable ids keep the scroll. */
    private fun items(app: Context, widget: Int, card: TaskCard, p: WidgetPaint): RemoteViews.RemoteCollectionItems {
        val list = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(ITEM_KINDS)
        val used = HashSet<Long>()
        fun add(kind: Int, key: String, view: RemoteViews) {
            var itemId = (key.hashCode().toLong() shl 2) or kind.toLong()
            while (!used.add(itemId)) itemId += 4
            list.addItem(itemId, view)
        }
        if (card.items.isEmpty()) {
            if (card.neverEnds) {
                add(ITEM_NOTE, "note", note(app, "Nothing on it yet", "Tap + to add the first one", p))
            } else {
                // No checklist: the task is its own one row.
                add(ITEM_ROW, "task", row(app, widget, card.title, card.due, ticked = card.done, p, fill = fill(ACTION_DONE, widget)))
            }
            return list.build()
        }
        if (card.nothingLeft) add(ITEM_NOTE, "note", note(app, "Nothing left", "${card.title} stays here for next time", p))
        card.items.forEach { item ->
            fun forItem(action: String) = fill(action, widget).putExtra(EXTRA_TASK, card.taskId).putExtra(EXTRA_INDEX, item.index).putExtra(EXTRA_TITLE, item.title)
            add(ITEM_ROW, item.title, row(app, widget, item.title, "", item.done, p, fill = forItem(ACTION_TICK), edit = forItem(ACTION_EDIT)))
        }
        if (card.ticked > 0) {
            val rv = RemoteViews(app.packageName, R.layout.widget_task_clear)
            val words = "Clear ${card.ticked} done"
            rv.words(R.id.w_clear, SpannableString(words).apply { setSpan(UnderlineSpan(), 0, words.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }, p.ink2)
            rv.setOnClickFillInIntent(R.id.w_clear, fill(ACTION_CLEAR, widget))
            add(ITEM_CLEAR, "clear", rv)
        }
        return list.build()
    }

    /**
     * A row's two taps: its box ([fill]) and its name ([edit], or [fill] again
     * for a task with no checklist). Both are always set: the launcher reuses rows.
     */
    private fun row(app: Context, widget: Int, title: String, sub: String, ticked: Boolean, p: WidgetPaint, fill: Intent, edit: Intent? = null): RemoteViews {
        val rv = RemoteViews(app.packageName, R.layout.widget_task_row)
        rv.setImageViewResource(R.id.w_box, if (ticked) R.drawable.widget_box else R.drawable.widget_box_ring)
        rv.tint(R.id.w_box, if (ticked) p.ink else p.ink3)
        rv.show(R.id.w_check, ticked)
        rv.tint(R.id.w_check, p.card)
        val name: CharSequence = if (ticked) {
            SpannableString(title).apply { setSpan(StrikethroughSpan(), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        } else {
            title
        }
        rv.words(R.id.w_item_name, name, if (ticked) p.ink2 else p.ink)
        rv.words(R.id.w_item_sub, sub, p.ink2)
        val whole = if (ticked) "$title, ticked. Tap to untick" else "$title. Tap to tick"
        rv.setContentDescription(R.id.w_tick, if (edit == null) whole else if (ticked) "Untick $title" else "Tick $title")
        rv.setOnClickFillInIntent(R.id.w_tick, fill)
        rv.setContentDescription(R.id.w_item_text, if (edit == null) whole else if (ticked) "$title, ticked. Tap to edit" else "$title. Tap to edit")
        rv.setOnClickFillInIntent(R.id.w_item_text, edit ?: fill)
        return rv
    }

    private fun note(app: Context, title: String, sub: String, p: WidgetPaint): RemoteViews {
        val rv = RemoteViews(app.packageName, R.layout.widget_task_note)
        rv.words(R.id.w_note_title, title, p.ink)
        rv.words(R.id.w_note_sub, sub, p.ink2)
        return rv
    }

    /** The list's one PendingIntent: each row fills in its own tap. */
    private fun template(app: Context): PendingIntent = PendingIntent.getBroadcast(
        app, 0,
        // A tap on the home screen is the user waiting: delivered ahead of background broadcasts.
        Intent(app, TaskWidgetReceiver::class.java).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    /** A name's tap: the "Edit item" sheet over the home screen. */
    internal fun edit(context: Context, intent: Intent) {
        val sheet = Intent(context, TaskWidgetItemActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(EXTRA_TASK, intent.getLongExtra(EXTRA_TASK, -1L))
            .putExtra(EXTRA_INDEX, intent.getIntExtra(EXTRA_INDEX, -1))
            .putExtra(EXTRA_TITLE, intent.getStringExtra(EXTRA_TITLE))
        runCatching { context.startActivity(sheet) }
    }

    private fun fill(action: String, widget: Int) = Intent(action).putExtra(EXTRA_WIDGET, widget)

    private fun openTasks(app: Context): PendingIntent = PendingIntent.getActivity(
        app, 1,
        Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_OPEN_TAB, "tasks"),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun openTask(app: Context, widget: Int, taskId: Long): PendingIntent = PendingIntent.getActivity(
        app, 10_000 + widget, TasksWidget.openTask(app, taskId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun add(app: Context, widget: Int, card: TaskCard): PendingIntent = PendingIntent.getActivity(
        app, widget,
        Intent(app, TaskWidgetAddActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(EXTRA_TASK, card.taskId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun pick(app: Context, widget: Int): PendingIntent = PendingIntent.getActivity(
        app, widget,
        Intent(app, TaskWidgetPickActivity::class.java)
            .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

class TaskWidgetReceiver : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        WidgetKeepAlive.sync(context)
    }

    override fun onDisabled(context: Context) {
        WidgetKeepAlive.sync(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        TaskWidget.unbind(context, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            TaskWidget.ACTION_TICK, TaskWidget.ACTION_DONE, TaskWidget.ACTION_CLEAR -> {
                val pending = goAsync()
                TaskWidget.act(context, intent) { pending.finish() }
            }
            TaskWidget.ACTION_EDIT -> TaskWidget.edit(context, intent)
            TaskWidget.ACTION_PINNED -> {
                val widget = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                val task = intent.getLongExtra(TaskWidget.EXTRA_TASK, -1L)
                if (widget != AppWidgetManager.INVALID_APPWIDGET_ID && task > 0) {
                    TaskWidget.bind(context, widget, task)
                    val pending = goAsync()
                    TaskWidget.refreshAsync(context) { pending.finish() }
                }
            }
            else -> super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetKeepAlive.sync(context)
        val pending = goAsync()
        TaskWidget.refreshAsync(context) { pending.finish() }
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) = Unit
}
