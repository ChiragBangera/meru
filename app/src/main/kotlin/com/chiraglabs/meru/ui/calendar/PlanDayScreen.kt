package com.chiraglabs.meru.ui.calendar

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.calendar.Access
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.plan.DaySeen
import com.chiraglabs.meru.plan.Ending
import com.chiraglabs.meru.plan.PlanBar
import com.chiraglabs.meru.plan.PlanDay
import com.chiraglabs.meru.plan.PlanDraft
import com.chiraglabs.meru.plan.PlanLine
import com.chiraglabs.meru.plan.PlanLines
import com.chiraglabs.meru.plan.PlanPage
import com.chiraglabs.meru.plan.PlanWords
import com.chiraglabs.meru.plan.Waiting
import com.chiraglabs.meru.plan.What
import com.chiraglabs.meru.ui.components.LiveButton
import com.chiraglabs.meru.ui.components.LocalSnackbarHost
import com.chiraglabs.meru.ui.components.MeruSnackbarHost
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.components.offerUndo
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.components.showNote
import com.chiraglabs.meru.ui.habits.HabitsViewModel
import com.chiraglabs.meru.ui.tasks.NewTaskFlow
import com.chiraglabs.meru.ui.tasks.TasksViewModel
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Keeps the draft while the page is open, through a rotation too. Leaving the page ends it. */
internal class PlanDayHolder(val plan: PlanDay) : ViewModel()

/**
 * Plan a day (canvas "Meru plan a day"): what's on it, and a draft around it that is only saved by "Set the plan".
 * Everything set here is for that day only.
 */
@Composable
fun PlanDayScreen(day: Long, habitsVm: HabitsViewModel, tasksVm: TasksViewModel, onClose: () -> Unit, onPlansChanged: () -> Unit) {
    val app = LocalContext.current.applicationContext as MeruApp
    val desk = app.planDesk
    val date = remember(day) { CalendarModel.localDate(day) }
    val holder = viewModel(key = "plan-$date") { PlanDayHolder(PlanDay(desk, date)) }
    val plan = holder.plan
    val page by plan.state.collectAsStateWithLifecycle()
    val is24 = rememberIs24Hour()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val outside = LocalSnackbarHost.current
    val again = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(plan, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            desk.watch({ date }, again, habitsVm.plans.map { all -> all.mapValues { it.value.score } }).collect(plan::saw)
        }
    }
    // Left open past midnight, there's nothing of that day left to plan.
    val over = page.seen?.let { it.now.toLocalDate() > date } == true
    LaunchedEffect(over) { if (over) onClose() }
    LaunchedEffect(page.end) {
        val set = (page.end as? Ending.Set)?.set ?: return@LaunchedEffect
        val today = desk.now().toLocalDate()
        plan.finish()
        onPlansChanged()
        outside.offerUndo("The plan is set", PlanWords.set(set.items.map { it.minute }, date, today)) {
            val undone = runCatching { desk.undo(set) }.getOrNull()
            onPlansChanged()
            if (undone == null) outside.showNote("The plan is still set", "Your phone couldn’t undo it.")
            else PlanWords.undone(undone)?.let { (title, words) -> outside.showNote(title, words) }
        }
        onClose()
    }

    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    var event by remember { mutableStateOf<String?>(null) }
    var dragging by remember { mutableStateOf(false) }
    val seen = page.seen
    val today = seen?.now?.toLocalDate() ?: desk.now().toLocalDate()

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = !dragging)) {
            PageTop(date, seen, page, is24, onHours = { sheet = "hours" }, onClose = onClose)
            if (seen != null) PageBody(
                app, date, seen, page, plan, is24,
                onRetry = { again.tryEmit(Unit) }, onOpen = { open = it }, onEvent = { event = it }, onAdd = { sheet = "add" }, onDragging = { dragging = it },
            )
            if (seen != null && date != today && !page.asks) Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Ends(page, plan, onSet = { holder.viewModelScope.launch { plan.set() } }, onAdd = { sheet = "add" }, onClose = onClose)
                Repeat {
                    scope.launch {
                        val zone = ZoneId.systemDefault()
                        app.repository.repeatDayPlan(today.atStartOfDay(zone).toInstant().toEpochMilli(), day)
                        onPlansChanged()
                        onClose()
                    }
                }
            }
            Spacer(Modifier.height(if (date == today) if (page.hasAgain()) 200.dp else 140.dp else 28.dp).navigationBarsPadding())
        }
        MeruSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 120.dp).fillMaxWidth())
        if (seen != null && date == today && !page.asks) Pinned(Modifier.align(Alignment.BottomCenter)) {
            Ends(page, plan, onSet = { holder.viewModelScope.launch { plan.set() } }, onAdd = { sheet = "add" }, onClose = onClose)
        }
    }
    if (seen == null) return

    if (page.asks) HoursSheet(seen, is24, onSave = { hours, _ -> plan.answer(hours) }, onDismiss = onClose)
    else if (sheet == "hours") HoursSheet(
        seen, is24,
        onSave = { hours, works ->
            sheet = null
            plan.answer(hours)
            works?.let { desk.hours.work(date, it) }
        },
        onDismiss = { sheet = null },
    )
    val draft = page.draft
    if (sheet == "add" && draft != null) AddSheet(draft, seen, is24, onAdd = { k -> plan.change { it.add(k) } }, onNewTask = { sheet = "task" }, onDismiss = { sheet = null })
    if (sheet == "task") {
        val tags by tasksVm.tags.collectAsStateWithLifecycle()
        NewTaskFlow(
            allTags = tags,
            onAdd = { task, tagIds ->
                sheet = null
                holder.viewModelScope.launch { plan.expect("t:" + app.repository.saveTaskWithTags(task, tagIds)); again.tryEmit(Unit) }
            },
            onCreateTag = { name, color, icon -> tasksVm.createTag(name, color, icon) },
            onHabit = null,
            onDismiss = { if (sheet == "task") sheet = null },
        )
    }
    open?.let { k -> if (draft != null) ThingSheet(draft, k, seen, is24, onChange = plan::change, onDismiss = { open = null }) }
    event?.let { k ->
        val e = seen.read.events.firstOrNull { it.key == k }
        if (e == null) LaunchedEffect(k) { event = null } else {
            val zone = ZoneId.systemDefault()
            val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val now = seen.now.atZone(zone).toInstant().toEpochMilli()
            val blocks = remember(seen, is24) { CalendarModel.day(emptyList(), emptyMap(), seen.book, seen.moments, seen.tasks.values.toList(), start, today.atStartOfDay(zone).toInstant().toEpochMilli(), now, is24, google = seen.read).blocks }
            fun gone(why: String) { event = null; scope.launch { snackbar.showNote(why) } }
            EventSheet(
                e, overlapWords(e, blocks, is24), today, is24, app.googleCalendar, app.calendarEditor, onEdit = null,
                onGone = { gone("That event isn’t on your calendar any more.") }, onNoApp = { gone("No app on this phone can open it.") }, onDismiss = { event = null },
            )
        }
    }
    when (val end = page.end) {
        is Ending.Partly -> PartlySheet(
            end, is24,
            onAnother = { holder.viewModelScope.launch { plan.another() } },
            onUndo = {
                holder.viewModelScope.launch {
                    if (plan.undoOthers()) onPlansChanged() else snackbar.showNote("They are still set", "Your phone couldn’t undo it.")
                }
            },
            onLeave = plan::finish,
            onDismiss = { if (end.set == null) plan.back() else plan.finish() },
        )
        is Ending.NotSaved -> NotSavedSheet(onAgain = { holder.viewModelScope.launch { plan.set() } }, onDismiss = plan::back)
        else -> Unit
    }
}

/** Meru has no reason to suggest anything, and they added nothing. */
private fun PlanDraft.isEmpty() = placed.isEmpty() && unsized.isEmpty() && waiting.isEmpty()

/** They changed something by hand, and planning the rest again would give another plan. */
private fun PlanPage.hasAgain(): Boolean {
    val d = draft ?: return false
    if (unsure || PlanWords.changed(d, false) != null) return false
    return (d.placed.any { it.locked } || d.out.isNotEmpty() || d.added.isNotEmpty()) && d.again().placed != d.placed
}

/** Which day, how much of it is free, the day as a bar, and how much is planned. */
@Composable
private fun PageTop(date: LocalDate, seen: DaySeen?, page: PlanPage, is24: Boolean, onHours: () -> Unit, onClose: () -> Unit) {
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val app = LocalContext.current.applicationContext as MeruApp
    val now = seen?.now ?: remember { app.planDesk.now() }
    val today = now.toLocalDate()
    val minute = now.hour * 60 + now.minute
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val kicker = when {
            date > today.plusDays(1) -> CalendarModel.dayLabel(date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
            else -> (if (date > today && minute >= PlanWords.EVENING) "TONIGHT · " else "TODAY · ") + clockWords(minute, is24)
        }
        Text(kicker.uppercase(Locale.getDefault()), style = MeruMono.kicker, color = ink2, modifier = Modifier.weight(1f))
        LiveButton()
        IconButton(onClick = onClose, modifier = Modifier.size(44.dp)) { Icon(Icons.Rounded.Close, "Close", tint = ink2, modifier = Modifier.size(22.dp)) }
    }
    Text(
        PlanWords.title(date, today), style = MaterialTheme.typography.displayLarge.copy(fontSize = 30.sp, lineHeight = 36.sp),
        modifier = Modifier.padding(horizontal = 20.dp).semantics { heading() },
    )
    if (seen == null) return
    val sub = when {
        page.asks -> "One question first."
        page.unsure -> "Free time isn’t known yet."
        else -> listOfNotNull(page.draft?.let { PlanWords.free(it.day, it.free, it.open.size) } ?: PlanWords.free(seen.facts.day), PlanWords.uncounted(seen.read)).joinToString(" ")
    }
    Text(sub, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp), color = ink2, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp))
    if (page.asks) return
    val lines = remember(seen, page.draft, is24) { PlanLines.of(seen, page.draft, is24) }
    DayBar(remember(seen) { PlanBar.of(seen) }, lines, seen.habits, is24, Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp))
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 2.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val stat = if (page.unsure || page.draft == null) "No plan yet" else PlanWords.stat(page.draft, today)
        Text(stat, style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.ExtraBold), modifier = Modifier.weight(1f).padding(vertical = 5.dp))
        Row(
            Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onHours).heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Your hours", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold))
            Icon(CalIcons.Right, null, tint = ink2, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun PageBody(
    app: MeruApp, date: LocalDate, seen: DaySeen, page: PlanPage, plan: PlanDay, is24: Boolean,
    onRetry: () -> Unit, onOpen: (String) -> Unit, onEvent: (String) -> Unit, onAdd: () -> Unit, onDragging: (Boolean) -> Unit,
) {
    val today = seen.now.toLocalDate()
    val draft = page.draft
    val google = app.googleCalendar
    val chosen by google.choices.state.collectAsStateWithLifecycle()
    val connect = rememberCalendarConnect(google)
    if (date != today && !page.asks) Moments(seen, date, is24)
    if (seen.read.access != Access.NONE && !page.asks) {
        // Planned without it: that it isn't counted stays on top of the page.
        if (page.unsure) CalendarNotice(seen.read, chosen, "", app.calendarEditor, google.choices, onConnect = connect, onRetry = onRetry, onWithout = plan::without)
        else if (!page.without) CalendarNotice(seen.read, chosen, PlanWords.name(date, today), app.calendarEditor, google.choices, onConnect = connect, onRetry = onRetry)
    }
    val changed = if (draft != null && !page.unsure) PlanWords.changed(draft, is24) else null
    if (draft != null && changed != null) {
        val with = draft.clashes.first { it.with?.what == What.EVENT }.with
        NoticeCard("Your calendar just changed", changed, seen.read.events.firstOrNull { it.key == with?.key }?.source?.color, primary = "Plan the rest again" to { plan.change { it.again() } }, secondary = null)
    }

    var settled by remember { mutableStateOf(emptySet<Pair<String, Int>>()) }
    var kept by remember { mutableStateOf(emptySet<String>()) }
    val lines = remember(seen, draft, is24, settled, kept) { PlanLines.of(seen, draft, is24, settled = settled, kept = kept) }
    val anyDraft = lines.any { it is PlanLine.Draft }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = if (page.asks || page.unsure || changed != null) 18.dp else 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        PlanLabel(PlanWords.label(date, seen.now), Modifier.weight(1f).semantics { heading() })
        if (anyDraft) NotSavedYet()
    }
    Panel {
        if (lines.isEmpty()) Text(
            "Nothing has a time ${PlanWords.onDay(date, today)} yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp),
        )
        DayRows(lines, draft, seen, is24, plan, onOpen, onEvent, onDragging, onSettle = { settled = settled + it }, onKeep = { kept = kept + it })
        if (anyDraft) RemindRow(seen.planning.remind) { app.planHours.remind(it) }
    }
    if (draft == null || page.unsure) return
    if (draft.isEmpty()) {
        val (title, words) = PlanWords.nothing(draft, seen.now)
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp).semantics(mergeDescendants = true) {}) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.ExtraBold))
            Text(words, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 19.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        }
        return
    }
    if (draft.unsized.isNotEmpty()) {
        PlanLabel("HOW LONG WILL THESE TAKE?", Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 8.dp).semantics { heading() })
        LongList("sizes", draft.unsized.size) { i -> SizeRow(draft, draft.unsized[i].key, seen, divider = i > 0) { m -> plan.change { d -> d.size(draft.unsized[i].key, m) } } }
    }
    if (draft.waiting.isNotEmpty()) {
        PlanLabel(if (date == today) "NO ROOM TODAY" else "NO ROOM ON ${PlanWords.name(date, today).uppercase(Locale.getDefault())}", Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 8.dp).semantics { heading() })
        LongList("waiting", draft.waiting.size) { i -> WaitingRow(draft.waiting[i], draft, seen, is24, divider = i > 0) { how -> plan.change(how) } }
    }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp)) { LineButton("Add something", Icons.Rounded.Add, onAdd) }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) = Card(Modifier.padding(horizontal = 16.dp), content = content)

/** The first few of a long list, and a way to the rest. */
@Composable
private fun LongList(name: String, count: Int, row: @Composable (Int) -> Unit) {
    var all by rememberSaveable(name) { mutableStateOf(false) }
    val shown = if (all || count <= SHOWN + 1) count else SHOWN
    Panel {
        for (i in 0 until shown) row(i)
        if (shown < count) MoreRow(count - shown) { all = true }
    }
}

/** The day, top to bottom. Habits and suggestions trade places by dragging, past anything that stays. */
@Composable
private fun DayRows(
    lines: List<PlanLine>, draft: PlanDraft?, seen: DaySeen, is24: Boolean, plan: PlanDay, onOpen: (String) -> Unit, onEvent: (String) -> Unit, onDragging: (Boolean) -> Unit,
    onSettle: (Pair<String, Int>) -> Unit, onKeep: (String) -> Unit,
) {
    val view = LocalView.current
    val now by rememberUpdatedState(lines)
    val heights = remember { HashMap<String, Int>() }
    var dragged by remember { mutableStateOf<String?>(null) }
    var dy by remember { mutableFloatStateOf(0f) }
    val saffron = if (isDarkScheme) InkSaffron.SaffronLight else InkSaffron.SaffronText
    fun PlanLine.moves() = draft != null && (this is PlanLine.Draft || this is PlanLine.There && thing != null && key.startsWith("h:"))
    fun swap(a: PlanLine, b: PlanLine) {
        plan.change { it.move(a.key, b.from).move(b.key, a.from) }
        view.tick()
    }
    /** The nearest one that moves, above or below [i], and how far its place is. */
    fun beside(i: Int, down: Boolean): Pair<PlanLine, Int>? {
        var far = 0
        var at = if (down) i + 1 else i - 1
        while (at in now.indices) {
            far += heights[now[at].key] ?: 0
            if (now[at].moves()) return now[at] to far
            at += if (down) 1 else -1
        }
        return null
    }

    lines.forEachIndexed { at, line ->
        key(line.key) {
            val lift = dragged == line.key
            Box(Modifier.zIndex(if (lift) 2f else 0f).graphicsLayer { if (lift) translationY = dy }.onSizeChanged { heights[line.key] = it.height }) {
                if (line is PlanLine.Kept) { KeptRow(line, is24, divider = at > 0); return@Box }
                val put = line as? PlanLine.Draft
                val set = line as? PlanLine.There
                val met = line as? PlanLine.Event
                val moves = line.moves()
                val grip = if (!moves) null else Modifier.pointerInput(line.key) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { dragged = line.key; dy = 0f; onDragging(true); view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) },
                        onDrag = { change, by ->
                            change.consume()
                            dy += by.y
                            val i = now.indexOfFirst { it.key == line.key }
                            val next = beside(i, down = dy > 0)
                            if (next != null) {
                                val (other, far) = next
                                val half = (heights[other.key] ?: 0) / 2
                                if (kotlin.math.abs(dy) > far - half) { dy -= if (dy > 0) far else -far; swap(now[i], other) }
                            }
                        },
                        onDragEnd = { dragged = null; dy = 0f; onDragging(false) },
                        onDragCancel = { dragged = null; dy = 0f; onDragging(false) },
                    )
                }
                val (title, sub) = when (line) { is PlanLine.Draft -> line.title to line.sub; is PlanLine.There -> line.title to line.sub; is PlanLine.Event -> line.title to line.sub; is PlanLine.Kept -> line.title to "" }
                val habit = habitOf(line.key, seen.habits)
                val late = set?.late
                val hit = set?.hit
                PlanRow(
                    title = title,
                    sub = hit?.words(is24) ?: late?.let { "You started after ${clockWords(it.usualStart, is24)} on ${it.late} of ${it.of} days" } ?: sub,
                    time = if (line.from < 0) "all day" else clockWords(line.from, is24),
                    divider = at > 0 && lines[at - 1] !is PlanLine.Draft,
                    draft = put != null, event = met?.busy == true, strong = put?.clash != null || set?.strong == true || hit != null || late != null,
                    subColor = if (late != null) saffron else null,
                    was = put?.placed?.was?.let { clockWords(it, is24) }, locked = put?.placed?.locked == true && put.clash == null, grip = grip,
                    mark = { if (met != null) EventMark(met.event.source.color) else PlanMark(habit, draft = put != null) },
                    rowModifier = Modifier
                        .then(
                            if (met != null) Modifier.clickable(role = Role.Button, onClickLabel = "Open event") { onEvent(met.key) }
                            else if (draft != null && draft.thing(line.key) != null) Modifier.clickable(role = Role.Button, onClickLabel = "Change") { onOpen(line.key) } else Modifier,
                        )
                        .semantics(mergeDescendants = true) {
                            if (put != null) contentDescription = "Suggested, not saved"
                            if (moves) customActions = listOfNotNull(
                                beside(at, down = false)?.first?.let { o -> CustomAccessibilityAction("Move earlier") { swap(line, o); true } },
                                beside(at, down = true)?.first?.let { o -> CustomAccessibilityAction("Move later") { swap(line, o); true } },
                            )
                        },
                    actions = rowActions(line, draft, plan, is24, onSettle, onKeep, seen),
                )
            }
        }
    }
}

private fun View.tick() = performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)

/** The buttons a row needs: two things at once, a time that passed, or one that keeps slipping. */
private fun rowActions(line: PlanLine, draft: PlanDraft?, plan: PlanDay, is24: Boolean, onSettle: (Pair<String, Int>) -> Unit, onKeep: (String) -> Unit, seen: DaySeen): (@Composable () -> Unit)? {
    if (draft == null) return null
    val k = line.key
    fun short(m: Int) = CalendarModel.shortClock(m, is24)
    if (line is PlanLine.Draft) {
        val c = line.clash ?: return null
        // The card on top is about what the calendar did.
        if (c.with?.what == What.EVENT) return null
        return {
            c.next?.let { to -> RowButton("Move to ${short(to)}", filled = true) { plan.change { it.shift(k) } } }
            if (c.with != null) RowButton("Keep ${short(line.from)}") { plan.change { it.move(k, line.from) } }
            if (c.with == null || c.next == null) RowButton("Leave it out") { plan.change { it.leave(k) } }
        }
    }
    val there = line as? PlanLine.There ?: return null
    there.hit?.let { hit ->
        return {
            hit.start?.let { to -> RowButton("Start at ${short(to)}", filled = true) { plan.change { it.move(k, to) } } }
            RowButton("Keep ${short(line.from)}") { onSettle(k to line.from) }
        }
    }
    val late = there.late ?: return null
    val anchor = habitOf(k, seen.habits)?.let { h ->
        val day = seen.facts.day.date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        CalendarModel.anchorWords(h, seen.book, day, seen.moments.associate { it.id to it.name }, seen.habits.mapValues { it.value.title })
    }
    return {
        RowButton("Move to ${short(late.minute)}", filled = true) { plan.change { it.move(k, late.minute) } }
        RowButton("Keep " + (anchor ?: short(line.from))) { onKeep(k) }
    }
}

/** The moments that day's habits follow. */
@Composable
private fun Moments(seen: DaySeen, date: LocalDate, is24: Boolean) {
    val used = remember(seen, date) {
        val day = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val there = seen.facts.day.taken.filter { it.what == What.HABIT }.map { it.key }.toSet()
        val ids = seen.habits.values.filter { "h:${it.id}" in there }.mapNotNull { h -> seen.book.versionFor(h, day).takeIf { it.planKind == PlanKind.MOMENT.ordinal }?.momentId }.toSet()
        seen.moments.filter { it.id in ids }.sortedBy { it.minuteOfDay }
    }
    if (used.isEmpty()) return
    PlanLabel("MOMENTS", Modifier.padding(start = 20.dp, top = 6.dp))
    Row(Modifier.padding(top = 8.dp, bottom = 10.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        used.forEach { m ->
            val shape = RoundedCornerShape(17.dp)
            Row(
                Modifier.heightIn(min = 34.dp).elevation(Elevation.E1, shape).clip(shape).background(MaterialTheme.colorScheme.surface).padding(horizontal = 12.dp).semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MomentDiamond(size = 8.dp)
                Text(m.name, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold))
                Text(clockWords(m.minuteOfDay, is24), style = MeruMono.kicker.copy(fontSize = 12.sp, letterSpacing = 0.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun RemindRow(on: Boolean, onChange: (Boolean) -> Unit) {
    val (allowed, allow) = rememberMayRing()
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().height(1.dp).background(CalColors.hairline))
    Row(
        Modifier.fillMaxWidth().toggleable(on && allowed, role = Role.Switch) { want -> if (!allowed) { onChange(true); allow() } else onChange(want) }
            .heightIn(min = 56.dp).padding(start = 37.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(CalIcons.Bell, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
        Column(Modifier.weight(1f)) {
            Text("Remind me at these times", style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.ExtraBold))
            if (!allowed) Text("Notifications are off. Tap to turn them on.", style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = scheme.onSurfaceVariant)
        }
        MeruSwitch(on && allowed, null)
    }
}

/** A task without a length. Picking one plans it, and the task keeps it. */
@Composable
private fun SizeRow(draft: PlanDraft, key: String, seen: DaySeen, divider: Boolean, onPick: (Int) -> Unit) {
    val thing = draft.thing(key) ?: return
    var other by rememberSaveable(key) { mutableStateOf(false) }
    if (divider) Box(Modifier.fillMaxWidth().height(1.dp).background(CalColors.hairline))
    Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
        Named(thing.title, PlanWords.unsized(thing, seen.now.toLocalDate(), seen.facts.day.date), key, seen)
        LengthChips(null, Modifier.padding(top = 10.dp), onOther = { other = true }, onPick = onPick)
    }
    if (other) LengthDialog(null, onPick = { other = false; onPick(it) }, onDismiss = { other = false })
}

@Composable
private fun Named(title: String, line: String, key: String, seen: DaySeen) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    PlanMark(habitOf(key, seen.habits))
    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
        Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.ExtraBold))
        Text(line, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What isn't in the plan, why, and what can be done about it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WaitingRow(w: Waiting, draft: PlanDraft, seen: DaySeen, is24: Boolean, divider: Boolean, onChange: ((PlanDraft) -> PlanDraft) -> Unit) {
    val today = seen.now.toLocalDate()
    val key = w.thing.key
    if (divider) Box(Modifier.fillMaxWidth().height(1.dp).background(CalColors.hairline))
    Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.padding(top = 4.dp)) { PlanMark(habitOf(key, seen.habits)) }
        Column(Modifier.weight(1f)) {
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Text(w.thing.title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.ExtraBold))
                Text(PlanWords.noRoom(w, draft, today, is24), style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PlanWords.actions(w, is24).forEach { label ->
                    RowButton(label, filled = w.use != null) {
                        val use = w.use
                        onChange { d -> if (use != null) d.move(key, use.from) else if (w.canAdd) d.add(key) else w.part?.let { d.part(key, it) } ?: d }
                    }
                }
                RowButton(if (draft.day.date == today) "Not today" else "Not that day") { onChange { it.leave(key) } }
            }
        }
    }
}

/** The end of the page: set it, or what there is to do when there is nothing to set. */
@Composable
private fun Ends(page: PlanPage, plan: PlanDay, onSet: () -> Unit, onAdd: () -> Unit, onClose: () -> Unit) {
    val draft = page.draft
    when {
        draft != null && !page.unsure && draft.isEmpty() -> {
            PrimaryButton("Add something", onAdd, icon = Icons.Rounded.Add)
            QuietButton("Leave it free", onClose)
        }
        draft != null && !page.unsure && draft.placed.isEmpty() && draft.unsized.isEmpty() -> QuietButton("Close", onClose)
        else -> {
            if (page.hasAgain()) Box(Modifier.clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.background)) { LineButton("Plan the rest again", CalIcons.Cycle) { plan.change { it.again() } } }
            PrimaryButton("Set the plan", onSet, enabled = draft != null && !page.unsure && draft.placed.isNotEmpty() && !page.saving)
        }
    }
}

/** Stays at the bottom, over a fade. */
@Composable
private fun Pinned(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val paper = MaterialTheme.colorScheme.background
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(24.dp).background(Brush.verticalGradient(listOf(paper.copy(alpha = 0f), paper))))
        Column(Modifier.fillMaxWidth().background(paper).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun Repeat(onClick: () -> Unit) = Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    Box(Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 44.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        Text("Repeat today’s plan", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline))
    }
}
