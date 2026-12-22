package com.chiraglabs.meru.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.MainActivity
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.decodeChecklist
import com.chiraglabs.meru.ui.components.Hairline
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.tasks.TaskWords
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.MeruThemeFromSettings
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch

/**
 * A Task widget's + (widgets canvas, board 4, phone 2): "Add to Shopping" over
 * the home screen, keyboard up. Each Add puts the item at the top of the list
 * (or unticks the one already there) and clears the line for the next; the
 * sheet stays until Done, so a whole shop goes in at once.
 */
class TaskWidgetAddActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as MeruApp
        val taskId = intent?.getLongExtra(TaskWidget.EXTRA_TASK, -1L) ?: -1L
        if (taskId <= 0) return finish()
        setContent {
            MeruThemeFromSettings(app.settings) {
                AddSheet(taskId, onDone = { finish() })
            }
        }
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}

@Composable
private fun AddSheet(taskId: Long, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as MeruApp
    val scope = rememberCoroutineScope()
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    var title by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf("") }
    // What the last Add did (board 4): the widget may sit under this sheet.
    var last by remember { mutableStateOf<com.chiraglabs.meru.data.ListAdd?>(null) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(taskId) {
        val task = app.repository.taskById(taskId)
        if (task == null) onDone() else title = task.title
    }
    fun add() {
        val name = draft.trim()
        if (name.isEmpty()) return
        draft = ""
        scope.launch {
            last = app.repository.addToList(taskId, name)
            TaskWidget.refresh(app)
        }
    }

    MeruSheet(onDismissRequest = onDone, containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 18.dp).navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (title.isEmpty()) "" else "Add to $title",
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onDone).padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Done", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold), color = ink)
                }
            }
            // Asked from inside the sheet, once the field is there: the keyboard comes up with it.
            LaunchedEffect(Unit) {
                runCatching { focus.requestFocus() }
                keyboard?.show()
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, color = ink)
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it.take(com.chiraglabs.meru.data.MAX_CHECKLIST_TITLE_LENGTH) },
                    singleLine = true,
                    textStyle = style,
                    cursorBrush = SolidColor(ink),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    // Enter adds and keeps the keyboard up for the next one.
                    keyboardActions = KeyboardActions(onDone = { add() }),
                    modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "New item" },
                    decorationBox = { inner ->
                        Box {
                            if (draft.isEmpty()) Text("New item", style = style, color = Roles.ink3)
                            inner()
                        }
                    },
                )
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(role = Role.Button, onClickLabel = "Add the item") { add() }
                        .semantics { contentDescription = "Add the item" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(UpArrow, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
                }
            }
            // One quiet line: "Added Butter" · "Eggs is back on the list". Its room is kept, so nothing jumps.
            Row(
                Modifier.heightIn(min = 18.dp).semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val said = last
                if (said != null && said.words.isNotEmpty()) {
                    if (said.kind != com.chiraglabs.meru.data.ListAdd.Kind.FULL) {
                        Icon(Tick, null, tint = ink2, modifier = Modifier.size(14.dp))
                    }
                    Text(
                        said.words,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold),
                        color = ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * A Task widget item's name, tapped: "Edit item" over the home screen with its
 * words in the line and the keyboard up. Done (or Enter) saves them; Remove from
 * list takes the item off. Closing the sheet any other way changes nothing.
 */
class TaskWidgetItemActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as MeruApp
        val taskId = intent?.getLongExtra(TaskWidget.EXTRA_TASK, -1L) ?: -1L
        val index = intent?.getIntExtra(TaskWidget.EXTRA_INDEX, -1) ?: -1
        val words = intent?.getStringExtra(TaskWidget.EXTRA_TITLE).orEmpty()
        if (taskId <= 0 || words.isEmpty()) return finish()
        setContent {
            MeruThemeFromSettings(app.settings) {
                ItemSheet(taskId, index, words, onDone = { finish() })
            }
        }
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}

@Composable
private fun ItemSheet(taskId: Long, index: Int, words: String, onDone: () -> Unit) {
    val app = LocalContext.current.applicationContext as MeruApp
    val scope = rememberCoroutineScope()
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    var value by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(words, TextRange(words.length))) }
    var saving by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    /** Saved before the sheet goes, so the widget behind it already reads right. */
    fun then(change: suspend () -> Unit) {
        if (saving) return
        saving = true
        scope.launch {
            change()
            TaskWidget.refresh(app)
            onDone()
        }
    }
    fun save() = then { app.repository.renameChecklistItem(taskId, index, words, value.text) }

    MeruSheet(onDismissRequest = onDone, containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 10.dp).navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Edit item",
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = ink2,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { save() }.padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Done", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold), color = ink)
                }
            }
            LaunchedEffect(Unit) {
                runCatching { focus.requestFocus() }
                keyboard?.show()
            }
            BasicTextField(
                value = value,
                onValueChange = {
                    val max = com.chiraglabs.meru.data.MAX_CHECKLIST_TITLE_LENGTH
                    value = if (it.text.length > max) it.copy(text = it.text.take(max)) else it
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, color = ink),
                cursorBrush = SolidColor(ink),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Item name" },
            )
            Box(
                Modifier
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button) { then { app.repository.removeChecklistItem(taskId, index, words) } },
                contentAlignment = Alignment.CenterStart,
            ) {
                Text("Remove from list", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold), color = ink2)
            }
        }
    }
}

/**
 * The Tasks widget's + (widgets canvas, board 3): "New task" over the home
 * screen, keyboard up, Today picked. Add saves it and closes the sheet; the
 * widget shows it "just added".
 */
class TaskWidgetNewActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as MeruApp
        setContent {
            MeruThemeFromSettings(app.settings) {
                NewSheet(onDone = { finish() })
            }
        }
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}

/** Board 3's chips: Today, Tomorrow, No date, or a day (and time) from the calendar. */
private enum class NewWhen { TODAY, TOMORROW, NONE, PICKED }

@Composable
private fun NewSheet(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as MeruApp
    val scope = rememberCoroutineScope()
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val is24 = DateFormat.is24HourFormat(ctx)
    val today = remember { LocalDate.now() }
    val usual = com.chiraglabs.meru.ui.calendar.rememberUsualReminder()
    var name by remember { mutableStateOf("") }
    var choice by remember { mutableStateOf(NewWhen.TODAY) }
    var picked by remember { mutableStateOf<Pair<LocalDate, Int?>?>(null) }
    var pickDay by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf<LocalDate?>(null) }
    var saving by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    fun add() {
        val title = name.trim()
        if (title.isEmpty() || saving) return
        saving = true
        val (day, minute) = when (choice) {
            NewWhen.TODAY -> today to null
            NewWhen.TOMORROW -> today.plusDays(1) to null
            NewWhen.NONE -> null to null
            NewWhen.PICKED -> picked?.first to picked?.second
        }
        scope.launch {
            // As in the app's quick add: a task with a time takes the usual reminder.
            val task = com.chiraglabs.meru.ui.tasks.TaskDraft(title = title, day = day, minute = minute).withUsual(usual).toTask(null)
            val id = app.repository.saveTask(task)
            TasksWidget.added(app, id)
            onDone()
        }
    }

    MeruSheet(onDismissRequest = onDone, containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp).navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LaunchedEffect(Unit) {
                runCatching { focus.requestFocus() }
                keyboard?.show()
            }
            Text(
                "New task",
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                color = ink2,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, color = ink)
                BasicTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    textStyle = style,
                    cursorBrush = SolidColor(ink),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { add() }),
                    modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "New task" },
                    decorationBox = { inner ->
                        Box {
                            if (name.isEmpty()) Text("Name it", style = style, color = Roles.ink3)
                            inner()
                        }
                    },
                )
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(role = Role.Button, onClickLabel = "Add the task") { add() }
                        .semantics { contentDescription = "Add the task" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(UpArrow, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
                }
            }
            Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                WhenChip("Today", choice == NewWhen.TODAY) { choice = NewWhen.TODAY }
                WhenChip("Tomorrow", choice == NewWhen.TOMORROW) { choice = NewWhen.TOMORROW }
                WhenChip("No date", choice == NewWhen.NONE) { choice = NewWhen.NONE }
                val p = picked
                if (choice == NewWhen.PICKED && p != null) {
                    // The day picked shows in the calendar's place; tap it to change.
                    WhenChip(TaskWords.day(p.first, today) + (p.second?.let { ", " + TaskWords.clock(it, is24) } ?: ""), true) { pickDay = true }
                } else {
                    Box(
                        Modifier
                            .size(width = 44.dp, height = 36.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(100.dp))
                            .clickable(role = Role.Button, onClickLabel = "Pick a day and time") { pickDay = true }
                            .semantics { contentDescription = "Pick a day and time" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(com.chiraglabs.meru.ui.tasks.TaskIcons.Calendar, null, tint = ink, modifier = Modifier.size(18.dp))
                    }
                }
            }
            val timed = picked?.takeIf { choice == NewWhen.PICKED }?.let { (d, m) -> com.chiraglabs.meru.ui.tasks.TaskDraft(day = d, minute = m).withUsual(usual) }
            timed?.takeIf { it.minute != null }?.let { d ->
                Text(
                    com.chiraglabs.meru.data.leadLine(d.lead, d.due()!!, System.currentTimeMillis(), is24, "Meru").let { if (d.remind) "Reminder: " + it.replaceFirstChar(Char::lowercase) else "No reminder" },
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = ink2,
                )
            }
        }
    }

    if (pickDay) {
        com.chiraglabs.meru.ui.tasks.TaskDatePicker(
            initial = picked?.first ?: today,
            onPick = { d -> pickDay = false; pickTime = d },
            onDismiss = { pickDay = false },
        )
    }
    pickTime?.let { d ->
        // Cancel keeps the day with no time: all day.
        com.chiraglabs.meru.ui.components.TimeOfDayDialog(
            title = "At what time? Cancel for all day",
            initialMinutes = picked?.second,
            onConfirm = { m -> picked = d to m; choice = NewWhen.PICKED; pickTime = null },
            onDismiss = { picked = d to null; choice = NewWhen.PICKED; pickTime = null },
        )
    }
}

/** Board 3's chip: 36 dp, round, ink when picked, outlined when not. */
@Composable
private fun WhenChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(100.dp)
    Box(
        Modifier
            .height(36.dp)
            .clip(shape)
            .then(if (selected) Modifier.background(MaterialTheme.colorScheme.primary) else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

/**
 * "Show which task?" (widgets canvas, board 4, phone 4): the launcher opens it
 * when a Task widget is placed, and again when one is held and reconfigured.
 * Lists that never end come first; then every other open task.
 */
class TaskWidgetPickActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as MeruApp
        val widget = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // Backing out of a first placing takes the widget away again.
        setResult(Activity.RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget))
        if (widget == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()
        val current = TaskWidget.Bindings.of(app, widget)
        setContent {
            MeruThemeFromSettings(app.settings) {
                PickSheet(
                    current = current,
                    onPick = { taskId ->
                        TaskWidget.bind(app, widget, taskId)
                        TaskWidget.refreshAsync(app) {
                            runOnUiThread {
                                setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget))
                                finish()
                            }
                        }
                    },
                    onCancel = { finish() },
                )
            }
        }
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}

@Composable
private fun PickSheet(current: Long?, onPick: (Long) -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as MeruApp
    val tasks by app.repository.tasks.collectAsStateWithLifecycle(initialValue = null)
    val open = tasks.orEmpty().filter { !it.done }
    val never = open.filter { it.neverEnds }
    val others = open.filterNot { it.neverEnds }
    var chosen by remember { mutableStateOf(current) }
    val picked = open.firstOrNull { it.id == chosen } ?: never.firstOrNull() ?: others.firstOrNull()
    val is24 = DateFormat.is24HourFormat(ctx)
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant

    MeruSheet(onDismissRequest = onCancel, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 24.dp).navigationBarsPadding()) {
            Text(
                "Show which task?",
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.ExtraBold),
                color = ink,
                modifier = Modifier.padding(top = 4.dp, bottom = 6.dp).semantics { heading() },
            )
            if (tasks != null && open.isEmpty()) {
                Text(
                    "No open tasks yet. Add one in Meru, then come back.",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
                    color = ink2,
                    modifier = Modifier.padding(top = 8.dp),
                )
                PillButton("Open Meru") {
                    ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(MainActivity.EXTRA_OPEN_TAB, "tasks"))
                    onCancel()
                }
                return@Column
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).selectableGroup()) {
                if (never.isNotEmpty()) {
                    Kicker("NEVER ENDS · STAYS ON THE HOME SCREEN", top = 10.dp)
                    never.forEach { t -> PickRow(t.title, TasksCard.left(t), t.id == picked?.id) { chosen = t.id } }
                }
                if (others.isNotEmpty()) {
                    Kicker("OTHER TASKS · GONE ONCE DONE", top = if (never.isEmpty()) 10.dp else 16.dp)
                    others.forEach { t -> PickRow(t.title, due(t, is24), t.id == picked?.id) { chosen = t.id } }
                }
            }
            PillButton(if (current == null) "Add to home screen" else "Show this task", enabled = picked != null) { picked?.let { onPick(it.id) } }
        }
    }
}

/** "Today, 9:00 am" · "Sat" · "No date". */
private fun due(t: TaskEntity, is24: Boolean): String {
    val at = t.dueAt ?: return "No date"
    val zone = ZoneId.systemDefault()
    val dt = Instant.ofEpochMilli(at).atZone(zone)
    val day = TaskWords.day(dt.toLocalDate(), LocalDate.now(zone))
    return if (t.allDay) day else day + ", " + TaskWords.clockFull(dt.hour * 60 + dt.minute, is24)
}

@Composable
private fun Kicker(text: String, top: androidx.compose.ui.unit.Dp) {
    Text(
        text,
        style = MeruMono.kicker.copy(fontSize = 10.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = top, bottom = 4.dp),
    )
}

@Composable
private fun PickRow(name: String, sub: String, selected: Boolean, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(20.dp).border(2.dp, if (selected) ink else Roles.ink3, CircleShape), contentAlignment = Alignment.Center) {
                if (selected) Box(Modifier.size(10.dp).clip(CircleShape).background(ink))
            }
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        Hairline()
    }
}

/** Board 4's button: ink, 52 dp, fully round. */
@Composable
private fun PillButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .padding(top = 16.dp)
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold),
            color = if (enabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val Tick: ImageVector by lazy {
    ImageVector.Builder("WidgetAddTick", 24.dp, 24.dp, 24f, 24f).addPath(
        pathData = addPathNodes("M5 12.5l4.5 4.5L19 7.5"),
        fill = null,
        stroke = SolidColor(Color.White),
        strokeLineWidth = 2.6f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ).build()
}

private val UpArrow: ImageVector by lazy {
    ImageVector.Builder("WidgetAddArrow", 24.dp, 24.dp, 24f, 24f).addPath(
        pathData = addPathNodes("M12 19V5M6 11l6-6 6 6"),
        fill = null,
        stroke = SolidColor(Color.White),
        strokeLineWidth = 2.2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ).build()
}
