package com.chiraglabs.meru.meru

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.chiraglabs.meru.MainActivity
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.CountEventSource
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.data.stepsFor
import com.chiraglabs.meru.notifications.QuickHaptics
import com.chiraglabs.meru.timer.SessionTimerService
import com.chiraglabs.meru.timer.TimerStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * What the card's buttons do (Meru 0.2 slice 4). Every row type can be acted
 * on from the card, and Undo puts it back as it was. The moves for an overdue
 * task are shared with HabitNotifier's digest.
 */
object MeruActions {

    private const val ACTION = "com.chiraglabs.meru.meru.ACT"
    private const val X_ACT = "act"
    private const val X_KEY = "key"
    private const val X_AMOUNT = "amount"
    private const val X_UNDO = "undo"
    private const val X_SESSION = "session"
    private const val X_DAY = "day"
    private const val X_IDS = "ids"
    private const val X_INDEXES = "indexes"
    private const val X_OLD_DUE = "oldDue"
    private const val X_OLD_ALLDAY = "oldAllDay"

    /** What an Undo puts back. */
    enum class UndoKind { CHECK, STEPS, PLUS, TOTAL, CHECKIN, TASK_DONE, TASK_MOVE, SESSION, MINUS, STEP_BACK, PLAN_MOVE }

    /** 0.4: what Move puts back on Undo, kept in MeruPrefs (it survives Android restarting the app). */
    internal fun planBeforeJson(h: HabitEntity, ov: com.chiraglabs.meru.data.PlanOverrideEntity?): org.json.JSONObject =
        org.json.JSONObject().apply {
            put("planKind", h.planKind)
            put("planMinute", h.planMinute ?: org.json.JSONObject.NULL)
            put("momentId", h.momentId ?: org.json.JSONObject.NULL)
            put("afterHabitId", h.afterHabitId ?: org.json.JSONObject.NULL)
            put("reminderMinutes", h.reminderMinutes ?: org.json.JSONObject.NULL)
            if (ov != null) put("override", org.json.JSONObject().apply {
                put("id", ov.id); put("day", ov.day); put("minute", ov.minute)
                put("durationMinutes", ov.durationMinutes); put("extra", ov.extra)
            })
        }

    /** The habit as it was before Move, rebuilt on today's copy of it, and today's old one-day move. */
    internal fun planBeforeOf(now: HabitEntity, o: org.json.JSONObject): Pair<HabitEntity, com.chiraglabs.meru.data.PlanOverrideEntity?> {
        fun intOrNull(k: String) = if (o.isNull(k)) null else o.optInt(k)
        fun longOrNull(k: String) = if (o.isNull(k)) null else o.optLong(k)
        val h = now.copy(
            planKind = o.optInt("planKind", now.planKind),
            planMinute = intOrNull("planMinute"),
            momentId = longOrNull("momentId"),
            afterHabitId = longOrNull("afterHabitId"),
            reminderMinutes = intOrNull("reminderMinutes"),
        )
        val ov = o.optJSONObject("override")?.let { v ->
            com.chiraglabs.meru.data.PlanOverrideEntity(
                id = v.optLong("id"), habitId = now.id, day = v.optLong("day"), minute = v.optInt("minute"),
                durationMinutes = v.optInt("durationMinutes"), extra = v.optBoolean("extra"),
            )
        }
        return h to ov
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * The home-screen widgets' buttons: the card's own action, sent to the widget's
     * [receiver] (Today's unless named), which paints the tap at once and hands it to [handleAsync].
     */
    fun intent(context: Context, b: MeruButton, receiver: Class<*> = com.chiraglabs.meru.widget.DayWidgetReceiver::class.java): Intent =
        Intent(context, receiver).setAction(ACTION)
            .putExtra(X_ACT, b.action.name)
            .putExtra(X_KEY, b.key)
            .putExtra(X_AMOUNT, b.amount)
            .setData(Uri.parse("meru://widget/${b.action.name}/${Uri.encode(b.key ?: "-")}/${b.amount}"))
            // A tap on the home screen is the user waiting: delivered ahead of background broadcasts.
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)

    /** A tap that came from the widget: what it does, to what, by how much. Null for any other sender. */
    fun widgetTap(intent: Intent): Triple<MeruAction, String?, Int>? {
        if (intent.data?.host != "widget") return null
        val act = intent.getStringExtra(X_ACT)?.let { a -> MeruAction.entries.firstOrNull { it.name == a } } ?: return null
        return Triple(act, intent.getStringExtra(X_KEY), intent.getIntExtra(X_AMOUNT, 0))
    }

    fun handleAsync(context: Context, intent: Intent, haptic: Boolean = true, done: () -> Unit = {}) {
        scope.launch {
            try {
                handle(context.applicationContext, intent, haptic)
            } catch (e: Exception) {
                // A button must never crash the app.
                if (com.chiraglabs.meru.BuildConfig.DEBUG) android.util.Log.e("Meru", "action failed", e)
            } finally {
                // The home-screen widget follows at once, whoever acted.
                runCatching { com.chiraglabs.meru.widget.DayWidget.refresh(context.applicationContext) }
                runCatching { com.chiraglabs.meru.widget.HabitsWidget.refresh(context.applicationContext) }
                runCatching { com.chiraglabs.meru.widget.CalendarWidget.refresh(context.applicationContext) }
                done()
            }
        }
    }

    suspend fun handle(context: Context, intent: Intent, haptic: Boolean = true) {
        val act = intent.getStringExtra(X_ACT)?.let { a -> MeruAction.entries.firstOrNull { it.name == a } } ?: return
        if (com.chiraglabs.meru.BuildConfig.DEBUG) android.util.Log.d("Meru", "action $act key=${intent.getStringExtra(X_KEY)} undo=${intent.getStringExtra(X_UNDO)}")
        val key = intent.getStringExtra(X_KEY)
        val amount = intent.getIntExtra(X_AMOUNT, 0)
        val repo = (context.applicationContext as MeruApp).repository
        val now = MeruClock.now(context)
        val today = Schedule.startOfDayMillis(now)
        val id = key?.let(MeruSource::idOf)
        suspend fun habit(): HabitEntity? = id?.let { hid -> repo.allHabits.first().firstOrNull { it.id == hid } }
        suspend fun task(): TaskEntity? = id?.let { tid -> repo.tasks.first().firstOrNull { it.id == tid } }

        when (act) {
            MeruAction.START -> {
                val h = habit() ?: return
                val minutes = h.target.takeIf { h.trackingMode == TrackingMode.MINUTES.ordinal && it > 0 } ?: 10.0
                SessionTimerService.start(context, h.id, h.title, h.icon, (minutes * 60).roundToInt())
            }
            MeruAction.DONE -> {
                val h = habit() ?: return
                repo.completeCheckIn(h, today)
            }
            MeruAction.STEP_DONE, MeruAction.ALL_STEPS -> {
                val h = habit() ?: return
                val steps = stepsFor(h.stepsJson, today)
                val all = com.chiraglabs.meru.data.decodeSteps(h.stepsJson, forDay = today)
                val open = all.indices.filter { idx -> !all[idx].done && all[idx].appliesOn(today) }
                val ticking = if (act == MeruAction.ALL_STEPS) open else open.take(1)
                if (ticking.isEmpty() || steps.isEmpty()) return
                for (idx in ticking) repo.completeStep(h, idx, today)
                val u = undo(UndoKind.STEPS, key!!).putExtra(X_DAY, today).putExtra(X_INDEXES, ticking.toIntArray())
                val after = repo.allHabits.first().firstOrNull { it.id == h.id } ?: h
                val left = com.chiraglabs.meru.data.decodeSteps(after.stepsJson, forDay = today).count { !it.done && it.appliesOn(today) }
            }
            MeruAction.PLUS -> {
                val h = habit() ?: return
                val n = amount.coerceAtLeast(1).toDouble()
                if (h.isAccumulating) {
                    repo.addCountEvent(habitId = h.id, amount = n, source = CountEventSource.NOTIFICATION, day = today)
                } else {
                    repo.addEffort(h, today, n, source = CountEventSource.NOTIFICATION)
                }
                val u = undo(if (h.isAccumulating) UndoKind.TOTAL else UndoKind.PLUS, key!!).putExtra(X_DAY, today).putExtra(X_AMOUNT, amount)
                val loaded = MeruSource.load(context)
                val item = loaded.inputs.items.firstOrNull { it.key == key }
                if (item?.done == true) {
                } else {
                    val words = item?.let {
                        // A running total has no goal: "+1 problem · 3 today".
                        val stand = if (it.kind == MeruKind.TOTAL) "${num(it.amount)} today" else "${num(it.amount)} of ${num(it.target)}"
                        "${MeruEngine.plusLabel(it, amount)} · $stand"
                    } ?: "+$amount"
                }
            }
            MeruAction.CHECKIN_YES -> {
                val h = habit() ?: return
                val day = dayBefore(today)
                repo.completeCheckIn(h, day)
            }
            MeruAction.CHECKIN_ALL_KEPT -> {
                val loaded = MeruSource.load(context)
                val day = dayBefore(today)
                val ids = loaded.inputs.checkIns.mapNotNull { MeruSource.idOf(it.key) }
                val habits = repo.allHabits.first().filter { it.id in ids }
                for (h in habits) repo.completeCheckIn(h, day)
            }
            MeruAction.TASK_DONE -> {
                val t = task() ?: return
                repo.setDoneTasks(setOf(t.id), true)
            }
            MeruAction.TASK_NOT_DONE -> {
                val t = task() ?: return
                repo.undoTaskCompletion(setOf(t.id))
            }
            MeruAction.TASK_TODAY, MeruAction.TASK_TOMORROW -> {
                val t = task() ?: return
                val (due, allDay) = if (act == MeruAction.TASK_TODAY) at(today, amount) to false else tomorrowAtNine(now) to false
                repo.setDueDateTasks(setOf(t.id), due, allDay)
                val is24 = android.text.format.DateFormat.is24HourFormat(context)
                val words = if (act == MeruAction.TASK_TODAY) "${t.title} · today, ${clockWords(amount, is24)}" else "${t.title} · tomorrow"
            }
            MeruAction.ALL_TO_TODAY -> {
                val loaded = MeruSource.load(context)
                val ids = loaded.inputs.overdue.mapNotNull { MeruSource.idOf(it.key) }.toSet()
                val tasks = repo.tasks.first().filter { it.id in ids }
                val minute = loaded.inputs.freeSlotMinute ?: (18 * 60)
                for (t in tasks) repo.setDueDateTasks(setOf(t.id), at(today, minute), false)
            }
            MeruAction.UNDO -> undoIt(context, intent)
            // Later, Not today, Tuck, Wake and the coach's answers only ever moved the bead and the
            // card, which are gone (17 Dec 2026); with them off these did nothing, and still don't.
            MeruAction.LATER, MeruAction.NOT_TODAY, MeruAction.TUCK, MeruAction.TUCK_TOMORROW, MeruAction.WAKE,
            MeruAction.CHECKIN_NO, MeruAction.COACH_STEP_BACK, MeruAction.COACH_KEEP, MeruAction.COACH_LEAVE, MeruAction.COACH_MOVE -> Unit
            MeruAction.STEP_TOGGLE -> {
                val h = habit() ?: return
                val all = com.chiraglabs.meru.data.decodeSteps(h.stepsJson, forDay = today)
                if (amount !in all.indices) return
                repo.toggleStep(h, amount, today)
            }
            MeruAction.MINUS -> {
                val h = habit() ?: return
                val n = amount.coerceAtLeast(1).toDouble()
                if (h.isAccumulating) repo.logCountCorrection(h.id, -n, day = today) else repo.removeEffort(h, today, n)
                val loaded = MeruSource.load(context)
                val item = loaded.inputs.items.firstOrNull { it.key == key }
                val words = item?.let { "−${amount.coerceAtLeast(1)} ${it.title} · ${num(it.amount)} of ${num(it.target)}" } ?: "−$amount"
            }
            MeruAction.UNDO_ITEM -> undoItem(context, key ?: return, today)
            MeruAction.TIMER_PAUSE -> SessionTimerService.pause(context)
            MeruAction.TIMER_RESUME -> SessionTimerService.resume(context)
            MeruAction.TIMER_FINISH -> SessionTimerService.stop(context)
            MeruAction.TIMER_CANCEL -> SessionTimerService.cancel(context)
            MeruAction.CHECKIN_GO_THROUGH, MeruAction.OPEN_TASKS, MeruAction.SHAPE_TOMORROW, MeruAction.LOOK_BACK, MeruAction.OPEN_ITEM -> Unit
        }
        if (haptic) QuickHaptics.tick(context)
    }

    private fun undo(kind: UndoKind, key: String) = Intent().putExtra(X_UNDO, kind.name).putExtra(X_KEY, key)

    private fun moveUndo(key: String, tasks: List<TaskEntity>) = undo(UndoKind.TASK_MOVE, key)
        .putExtra(X_IDS, tasks.map { it.id }.toLongArray())
        .putExtra(X_OLD_DUE, tasks.map { it.dueAt ?: -1L }.toLongArray())
        .putExtra(X_OLD_ALLDAY, tasks.map { it.allDay }.toBooleanArray())

    private suspend fun undoIt(context: Context, intent: Intent) {
        val kind = intent.getStringExtra(X_UNDO)?.let { u -> UndoKind.entries.firstOrNull { it.name == u } }
        val repo = (context.applicationContext as MeruApp).repository
        val key = intent.getStringExtra(X_KEY)
        val id = key?.let(MeruSource::idOf)
        val day = intent.getLongExtra(X_DAY, Schedule.startOfDayMillis(MeruClock.now(context)))
        suspend fun habit(hid: Long?): HabitEntity? = hid?.let { h -> repo.allHabits.first().firstOrNull { it.id == h } }
        when (kind) {
            UndoKind.CHECK -> habit(id)?.let { repo.removeCheckIn(it, day) }
            UndoKind.STEPS -> habit(id)?.let { h -> intent.getIntArrayExtra(X_INDEXES)?.forEach { idx -> repo.toggleStep(h, idx, day) } }
            UndoKind.PLUS -> habit(id)?.let { repo.removeEffort(it, day, intent.getIntExtra(X_AMOUNT, 1).toDouble()) }
            UndoKind.TOTAL -> habit(id)?.let { repo.logCountCorrection(it.id, -intent.getIntExtra(X_AMOUNT, 1).toDouble(), day = day) }
            UndoKind.CHECKIN -> intent.getLongArrayExtra(X_IDS)?.forEach { hid -> habit(hid)?.let { repo.removeCheckIn(it, day) } }
            UndoKind.TASK_DONE -> intent.getLongArrayExtra(X_IDS)?.toSet()?.let { repo.undoTaskCompletion(it) }
            UndoKind.TASK_MOVE -> {
                val ids = intent.getLongArrayExtra(X_IDS) ?: return
                val dues = intent.getLongArrayExtra(X_OLD_DUE) ?: return
                val allDays = intent.getBooleanArrayExtra(X_OLD_ALLDAY) ?: BooleanArray(ids.size)
                ids.forEachIndexed { i, tid -> repo.setDueDateTasks(setOf(tid), dues[i].takeIf { it > 0 }, allDays[i]) }
            }
            UndoKind.MINUS -> habit(id)?.let { h ->
                val n = intent.getIntExtra(X_AMOUNT, 1).toDouble()
                if (h.isAccumulating) repo.logCountCorrection(h.id, n, day = day) else repo.addEffort(h, day, n, source = CountEventSource.NOTIFICATION)
            }
            UndoKind.SESSION -> {
                repo.undoTimerSession(intent.getLongExtra(X_SESSION, 0L))
                TimerStateHolder.finished.value = null
            }
            UndoKind.STEP_BACK -> Unit
            UndoKind.PLAN_MOVE -> id?.let { hid ->
                val prefs = MeruPrefs(context)
                val saved = prefs.planBefore(hid) ?: return@let
                val h = habit(hid) ?: return@let
                val (before, ov) = planBeforeOf(h, saved)
                repo.undoPlanChange(before, day, ov)
                prefs.setPlanBefore(hid, null)
            }
            null -> Unit
        }
    }

    /**
     * Finished today's Undo (0.3 day card): back where it was, by the same
     * paths the app un-checks with. Not today comes back; a task is open again;
     * a habit's check-in comes off; a count goes back one step. Timer sessions
     * are measured time and stay, as in every other un-check.
     */
    private suspend fun undoItem(context: Context, key: String, today: Long) {
        val repo = (context.applicationContext as MeruApp).repository
        val memory = MeruPrefs(context).memory()
        if (key in memory.notToday) return
        val id = MeruSource.idOf(key) ?: return
        if (key.startsWith("t:")) {
            repo.undoTaskCompletion(setOf(id))
        } else {
            val h = repo.allHabits.first().firstOrNull { it.id == id } ?: return
            when {
                h.isAccumulating -> Unit
                h.trackingMode == TrackingMode.COUNT.ordinal -> repo.removeEffort(h, today, com.chiraglabs.meru.data.getHabitPaceStep(h).coerceAtLeast(1.0))
                else -> repo.removeCheckIn(h, today)
            }
        }
    }

    private fun num(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else String.format(java.util.Locale.US, "%.1f", v)

    private fun dayBefore(today: Long): Long {
        val zone = ZoneId.systemDefault()
        return Instant.ofEpochMilli(today).atZone(zone).toLocalDate().minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    private fun at(today: Long, minute: Int): Long {
        val zone = ZoneId.systemDefault()
        return Instant.ofEpochMilli(today).atZone(zone).toLocalDate().atStartOfDay(zone).plusMinutes(minute.toLong()).toInstant().toEpochMilli()
    }

    /** Gap check: Tomorrow moves a task to 9:00 tomorrow. */
    fun tomorrowAtNine(now: Long): Long {
        val zone = ZoneId.systemDefault()
        return Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
    }
}
