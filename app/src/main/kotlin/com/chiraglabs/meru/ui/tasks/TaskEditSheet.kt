package com.chiraglabs.meru.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.ChecklistItem
import com.chiraglabs.meru.data.MAX_CHECKLIST_ITEMS
import com.chiraglabs.meru.data.MAX_CHECKLIST_TITLE_LENGTH
import com.chiraglabs.meru.data.TagEntity
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.ui.calendar.RemindRow
import com.chiraglabs.meru.ui.calendar.ReminderSheet
import com.chiraglabs.meru.ui.components.DialogAction
import com.chiraglabs.meru.ui.components.Hairline
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.components.SheetDialog
import com.chiraglabs.meru.ui.components.TagPickerDialog
import com.chiraglabs.meru.ui.components.TimeOfDayDialog
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import com.chiraglabs.meru.ui.theme.tagAccent
import java.time.LocalDate
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

private val danger: Color
    @Composable get() = if (isDarkScheme) InkSaffron.DangerDark else InkSaffron.Danger

/**
 * Edit task (TaskEdit board): title and notes in one card, CHECKLIST, WHEN,
 * WHEN IT'S DONE (Gone, Never ends, Comes back; Add to home screen), OPTIONS
 * (Remind me, Priority, Tags, Pin to top), the linked-tag
 * note and Delete task. Save goes ink once something changed; closing with
 * changes asks "Save your changes?". [initial] null is a new task, seeded
 * from Quick add with [seed].
 */
@Composable
fun TaskEditSheet(
    initial: TaskEntity?,
    initialTagIds: Set<Long> = emptySet(),
    seed: TaskDraft? = null,
    allTags: List<TagEntity>,
    onSave: (TaskEntity, Set<Long>) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    onCreateTag: (String, String?, String?) -> Unit,
) {
    val is24 = rememberIs24Hour()
    val today = LocalDate.now()
    val start = remember { initial?.let { TaskDraft.of(it, initialTagIds) } ?: seed ?: TaskDraft() }
    var d by remember { mutableStateOf(start) }
    val changes = d.changesFrom(start)
    val changed = changes.isNotEmpty() || (initial == null && d.title.isNotBlank())
    val canSave = d.title.isNotBlank() && changed

    var asking by remember { mutableStateOf(false) }
    var repeatOpen by remember { mutableStateOf(false) }
    var remindOpen by remember { mutableStateOf(false) }
    val settingsScope = androidx.compose.runtime.rememberCoroutineScope()
    var tagsOpen by remember { mutableStateOf(false) }
    var pendingTag by remember { mutableStateOf<String?>(null) }

    fun save() {
        if (d.title.isBlank()) return
        onSave(d.toTask(initial), d.tagIds)
    }

    // A tag made in the picker joins the task once it exists.
    LaunchedEffect(allTags, pendingTag) {
        val name = pendingTag ?: return@LaunchedEffect
        allTags.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let {
            d = d.copy(tagIds = d.tagIds + it.id)
            pendingTag = null
        }
    }

    MeruSheet(
        onDismissRequest = { if (changed && d.title.isNotBlank()) asking = true else onDismiss() },
        canSwipeAway = !(changed && d.title.isNotBlank()),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(end = 0.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { if (changed && d.title.isNotBlank()) asking = true else onDismiss() },
                    modifier = Modifier.padding(start = 0.dp).size(44.dp).graphicsLayer { translationX = -8.dp.toPx() },
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
                }
                Text(
                    if (initial == null) "New task" else "Edit task",
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, fontWeight = FontWeight.ExtraBold),
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                SaveButton(enabled = canSave) { save() }
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                TitleCard(d.title, d.notes, focus = initial == null && d.title.isBlank(), onTitle = { d = d.copy(title = it) }, onNotes = { d = d.copy(notes = it) })

                val total = d.checklist.size
                Section("CHECKLIST", if (total > 0) "${d.checklist.count { it.done }} OF $total · TICKS ON THE CARD TOO" else "")
                ChecklistCard(d.checklist, onChange = { d = d.copy(checklist = it, checklistOn = it.isNotEmpty() || d.checklistOn) })
                Text(
                    if (d.neverEnds) "Tick the items as you go; the task stays. Up to $MAX_CHECKLIST_ITEMS items."
                    else "Tick the last item and the task completes itself. Up to $MAX_CHECKLIST_ITEMS items.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp),
                )

                Section("WHEN")
                WhenPanel(d, today, is24) { d = it }
                if (initial != null && !d.unplanned) TaskList.plannedRow(initial, com.chiraglabs.meru.ui.today.nowHere(), is24)?.let { (title, words) ->
                    Spacer(Modifier.height(12.dp))
                    Panel {
                        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            RowText(title, words, Modifier.weight(1f).semantics(mergeDescendants = true) {})
                            IconButton(onClick = { d = d.copy(unplanned = true) }, modifier = Modifier.size(44.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear the planned time", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                Section("WHEN IT'S DONE")
                Panel {
                    WhenDone.entries.forEach { w ->
                        WhenDoneRow(w, selected = d.whenDone == w) {
                            when (w) {
                                WhenDone.GONE -> d = d.copy(repeat = null, neverEnds = false)
                                WhenDone.NEVER -> d = d.copy(repeat = null, neverEnds = true)
                                // Comes back is a schedule: picking it asks for one.
                                WhenDone.BACK -> if (d.repeat == null) repeatOpen = true
                            }
                        }
                    }
                    d.repeat?.let { r -> ScheduleChip(r.rowWords()) { repeatOpen = true } }
                    if (initial != null) {
                        Hairline()
                        val context = LocalContext.current
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) { com.chiraglabs.meru.widget.TaskWidget.pin(context, initial.id) }
                                .heightIn(min = 60.dp)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(TaskIcons.HomeScreen, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
                            RowText("Add to home screen", d.whenDone.home, Modifier.weight(1f))
                            Icon(TaskIcons.ChevronRight, null, tint = Roles.ink3, modifier = Modifier.size(14.dp))
                        }
                    }
                }

                Section("OPTIONS")
                Panel {
                    val due = d.due()
                    if (due != null && d.minute != null) {
                        RemindRow(d.lead, due, is24, by = "Meru", divider = false, onStep = { d = d.withLead(it) }, onOpen = { remindOpen = true })
                    } else Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(value = d.remind && d.day != null, enabled = d.day != null, role = Role.Switch) { d = d.copy(remind = it) }
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RowText("Remind me", if (d.day == null) "Pick a day first" else TaskWords.remind(d, is24), Modifier.weight(1f))
                        MeruSwitch(checked = d.remind && d.day != null, onCheckedChange = null, enabled = d.day != null)
                    }
                    Hairline()
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Priority", style = rowTitle(), modifier = Modifier.weight(1f))
                        PriorityPicker(d.priority) { d = d.copy(priority = it) }
                    }
                    Hairline()
                    TagsRow(allTags.filter { it.id in d.tagIds }, onRemove = { id -> d = d.copy(tagIds = d.tagIds - id) }, onAdd = { tagsOpen = true })
                    Hairline()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(value = d.pinned, role = Role.Switch) { d = d.copy(pinned = it) }
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RowText("Pin to top", "Stays above every group until you unpin it", Modifier.weight(1f))
                        MeruSwitch(checked = d.pinned, onCheckedChange = null)
                    }
                }

                LinkedTagNote(allTags, d.tagIds)

                if (onDelete != null) {
                    Row(
                        Modifier
                            .padding(top = 16.dp)
                            .fillMaxWidth()
                            .height(50.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(role = Role.Button) { onDelete() },
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(TaskIcons.Trash, null, tint = danger, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Delete task", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold), color = danger)
                    }
                }
            }
        }
    }

    val due = d.due()
    val minute = d.minute
    if (remindOpen && due != null && minute != null) {
        val settings = (LocalContext.current.applicationContext as MeruApp).settings
        ReminderSheet(
            listOf(d.title.trim(), TaskWords.clock(minute, is24)).filter { it.isNotEmpty() }.joinToString(", "), d.lead, due, is24,
            onDone = { lead, usual ->
                d = d.withLead(lead)
                if (usual) settingsScope.launch { settings.setRemindBefore(lead) }
                remindOpen = false
            },
            onDismiss = { remindOpen = false },
        )
    }

    if (repeatOpen) {
        RepeatSheet(draft = d, onDone = { d = it.copy(neverEnds = it.neverEnds && it.repeat == null); repeatOpen = false }, onDismiss = { repeatOpen = false })
    }

    if (tagsOpen) {
        TagPickerDialog(
            allTags = allTags,
            selectedTagIds = d.tagIds,
            tagUsageCounts = emptyMap(),
            onToggleTag = { id -> d = d.copy(tagIds = if (id in d.tagIds) d.tagIds - id else d.tagIds + id) },
            onCreateTag = { name, color, icon ->
                pendingTag = name.trim()
                onCreateTag(name, color, icon)
            },
            onDismiss = { tagsOpen = false },
        )
    }

    if (asking) {
        SheetDialog(
            title = "Save your changes?",
            message = if (initial == null) "This task isn't saved yet. Closing now would drop it."
            else "You changed ${TaskWords.joinChanges(changes)}. Closing now would drop it.",
            onDismiss = { asking = false },
            primary = DialogAction("Save", { asking = false; save() }),
            secondary = DialogAction("Discard changes", { asking = false; onDismiss() }),
            dismissLabel = null,
        )
    }
}

@Composable
private fun rowTitle() = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold)

@Composable
private fun RowText(title: String, sub: String, modifier: Modifier) {
    Column(modifier) {
        Text(title, style = rowTitle())
        Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** When it's done's choices: a radio, the name and what it means (widgets canvas, board 4, phone 1). */
@Composable
private fun WhenDoneRow(w: WhenDone, selected: Boolean, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(20.dp).border(2.dp, if (selected) ink else Roles.ink3, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Box(Modifier.size(10.dp).clip(CircleShape).background(ink))
        }
        RowText(w.label, w.sub, Modifier.weight(1f))
    }
}

/** Comes back's schedule, under its radio: "Weekly on Saturday", tap to change it. */
@Composable
private fun ScheduleChip(words: String, onClick: () -> Unit) {
    Row(
        Modifier
            .padding(start = 46.dp, end = 14.dp, bottom = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClickLabel = "Change the schedule", onClick = onClick)
            .heightIn(min = 44.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(TaskIcons.Repeat, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
        Text(words, style = rowTitle().copy(fontSize = 14.sp), modifier = Modifier.weight(1f, fill = false))
        Icon(TaskIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
    }
}

/** Save: ink once something changed, sunken until then. */
@Composable
private fun SaveButton(enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .height(40.dp)
            .clip(shape)
            .background(if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "Save",
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold),
            color = if (enabled) MaterialTheme.colorScheme.onPrimary else Roles.ink3,
        )
    }
}

@Composable
private fun TitleCard(title: String, notes: String, focus: Boolean, onTitle: (String) -> Unit, onNotes: (String) -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (focus) runCatching { focusRequester.requestFocus() } }
    Column(
        Modifier
            .fillMaxWidth()
            .elevation(Elevation.E2, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        val ink = MaterialTheme.colorScheme.onSurface
        Box {
            if (title.isEmpty()) Text("What needs doing?", style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, fontWeight = FontWeight.ExtraBold), color = Roles.ink3)
            BasicTextField(
                value = title,
                onValueChange = { onTitle(it.replace("\n", " ")) },
                textStyle = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = ink),
                cursorBrush = SolidColor(ink),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester).semantics { contentDescription = "Title" },
            )
        }
        Box(Modifier.padding(top = 6.dp)) {
            val style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
            if (notes.isEmpty()) Text("Notes or details", style = style, color = Roles.ink3)
            BasicTextField(
                value = notes,
                onValueChange = onNotes,
                textStyle = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                cursorBrush = SolidColor(ink),
                minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Notes" },
            )
        }
    }
}

/**
 * A checklist item's words, open for fixing: the cursor at their end. Done, or
 * leaving the line (even by closing the list), finishes with what's there.
 */
@Composable
internal fun ItemNameField(
    name: String,
    style: TextStyle,
    onText: (String) -> Unit,
    onFinish: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var value by remember { mutableStateOf(TextFieldValue(name, TextRange(name.length))) }
    var focused by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val latestFinish by androidx.compose.runtime.rememberUpdatedState(onFinish)
    fun finish() {
        if (finished) return
        finished = true
        latestFinish(value.text)
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { finish() } }
    BasicTextField(
        value = value,
        onValueChange = {
            value = if (it.text.length > MAX_CHECKLIST_TITLE_LENGTH) it.copy(text = it.text.take(MAX_CHECKLIST_TITLE_LENGTH)) else it
            onText(value.text)
        },
        singleLine = true,
        textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { finish() }),
        modifier = modifier
            .focusRequester(focus)
            .onFocusChanged { if (it.isFocused) focused = true else if (focused) finish() }
            .semantics { contentDescription = "Item name" },
    )
}

/** CHECKLIST: drag by the dots, tick, tap the words to fix them, remove; + Add item and Mark all done. */
@Composable
private fun ChecklistCard(items: List<ChecklistItem>, onChange: (List<ChecklistItem>) -> Unit) {
    // Checklist rows sit a little closer than other rows (17 Nov): 38 dp.
    val rowPx = with(LocalDensity.current) { 38.dp.toPx() }
    var dragIndex by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var adding by remember { mutableStateOf(false) }
    var newItem by remember { mutableStateOf("") }
    // The item whose words are being fixed: its place, and what it read before.
    var editing by remember { mutableStateOf<Pair<Int, String>?>(null) }
    val latest by androidx.compose.runtime.rememberUpdatedState(items)
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val hairline = MaterialTheme.colorScheme.outlineVariant

    Panel {
        items.forEachIndexed { i, item ->
            if (i > 0) Hairline()
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .graphicsLayer {
                        if (i == dragIndex) {
                            translationY = dragOffset
                            shadowElevation = 8.dp.toPx()
                        }
                    }
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(start = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .size(width = 22.dp, height = 38.dp)
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { editing = null; dragIndex = i; dragOffset = 0f },
                                onDragEnd = { dragIndex = -1; dragOffset = 0f },
                                onDragCancel = { dragIndex = -1; dragOffset = 0f },
                            ) { change, amount ->
                                change.consume()
                                dragOffset += amount.y
                                val list = latest
                                val at = dragIndex
                                if (at < 0) return@detectDragGestures
                                val to = when {
                                    dragOffset > rowPx / 2 && at < list.lastIndex -> at + 1
                                    dragOffset < -rowPx / 2 && at > 0 -> at - 1
                                    else -> at
                                }
                                if (to != at) {
                                    val moved = list.toMutableList().apply { add(to, removeAt(at)) }
                                    dragOffset += if (to > at) -rowPx else rowPx
                                    dragIndex = to
                                    onChange(moved)
                                }
                            }
                        }
                        .semantics { contentDescription = "Drag to reorder ${item.title}" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(TaskIcons.Grip, null, tint = Roles.ink3.copy(alpha = 0.8f), modifier = Modifier.size(14.dp))
                }
                val boxShape = RoundedCornerShape(6.dp)
                Box(
                    Modifier
                        .size(20.dp)
                        .clip(boxShape)
                        .background(if (item.done) MaterialTheme.colorScheme.onSurface else Color.Transparent)
                        .then(if (item.done) Modifier else Modifier.border(2.dp, Roles.ink3, boxShape))
                        .toggleable(value = item.done, role = Role.Checkbox) { on ->
                            onChange(items.mapIndexed { j, it -> if (j == i) it.copy(done = on, completedAt = if (on) System.currentTimeMillis() else null) else it })
                        }
                        .semantics { contentDescription = item.title },
                    contentAlignment = Alignment.Center,
                ) {
                    if (item.done) Icon(TaskIcons.Check, null, tint = MaterialTheme.colorScheme.surface, modifier = Modifier.size(12.dp))
                }
                val nameStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                val edit = editing
                if (edit != null && edit.first == i) {
                    key(edit) {
                        ItemNameField(
                            name = item.title,
                            style = nameStyle,
                            // Into the draft as it's typed, so Save never loses it; emptied, it keeps its old words.
                            onText = { text ->
                                val words = text.trim().ifEmpty { edit.second }
                                if (latest.getOrNull(edit.first)?.title != words) {
                                    onChange(latest.mapIndexed { j, it -> if (j == edit.first) it.copy(title = words) else it })
                                }
                            },
                            onFinish = { if (editing == edit) editing = null },
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clickable(role = Role.Button, onClickLabel = "Edit item") { editing = i to item.title },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            item.title,
                            style = nameStyle.copy(textDecoration = if (item.done) TextDecoration.LineThrough else null),
                            color = if (item.done) Roles.ink3 else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = { editing = null; onChange(items.filterIndexed { j, _ -> j != i }) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Remove ${item.title}", tint = Roles.ink3, modifier = Modifier.size(14.dp))
                }
            }
        }
        if (items.isNotEmpty()) Hairline()
        Row(
            Modifier.fillMaxWidth().height(44.dp).padding(start = 6.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(32.dp))
            if (adding) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                fun commit() {
                    val t = newItem.trim().take(MAX_CHECKLIST_TITLE_LENGTH)
                    if (t.isNotEmpty() && items.size < MAX_CHECKLIST_ITEMS) onChange(items + ChecklistItem(title = t))
                    newItem = ""
                }
                BasicTextField(
                    value = newItem,
                    onValueChange = { newItem = it.take(MAX_CHECKLIST_TITLE_LENGTH) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (newItem.isBlank()) adding = false else commit() }),
                    modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "New item" },
                    decorationBox = { inner ->
                        Box {
                            if (newItem.isEmpty()) Text("Item", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold), color = Roles.ink3)
                            inner()
                        }
                    },
                )
            } else {
                val full = items.size >= MAX_CHECKLIST_ITEMS
                Text(
                    if (full) "$MAX_CHECKLIST_ITEMS items, the most a list holds" else "+ Add item",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                    color = Roles.ink3,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = !full, role = Role.Button) { adding = true }
                        .padding(vertical = 12.dp),
                )
            }
            if (items.isNotEmpty()) {
                val allDone = items.all { it.done }
                Text(
                    if (allDone) "Untick all" else "Mark all done",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold),
                    modifier = Modifier
                        .clickable(role = Role.Button) {
                            val now = System.currentTimeMillis()
                            onChange(items.map { it.copy(done = !allDone, completedAt = if (allDone) null else it.completedAt ?: now) })
                        }
                        .padding(vertical = 12.dp, horizontal = 2.dp),
                )
            }
        }
    }
}

/**
 * WHEN: Today · Tomorrow · Weekend · Next Mon · Custom… · No date, then
 * 9 am · 1 pm · 6 pm · 9 pm · All day and any other time, and where it lands.
 */
@Composable
internal fun WhenPanel(d: TaskDraft, today: LocalDate, is24: Boolean, onChange: (TaskDraft) -> Unit) {
    var pickDay by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    val lit = DateChoice.of(d.day, today)
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        ChipGrid(DateChoice.entries, columns = 3) { c ->
            val label = if (c == DateChoice.CUSTOM && lit == DateChoice.CUSTOM) TaskWords.day(d.day!!, today) else c.label
            Chip(label, selected = c == lit, role = Role.RadioButton, modifier = Modifier.weight(1f)) {
                when (c) {
                    DateChoice.CUSTOM -> pickDay = true
                    DateChoice.NONE -> onChange(d.copy(day = null, minute = null, remind = false))
                    // A day picked from No date starts at 6 pm, as typed dates do.
                    else -> onChange(d.copy(day = c.day(today), minute = if (d.day == null) 18 * 60 else d.minute))
                }
            }
        }
        if (d.day != null) {
            Hairline(Modifier.padding(top = 10.dp))
            val other = d.minute?.takeIf { it !in TaskWords.TIMES }
            val times: List<Int?> = TaskWords.TIMES + listOf(null, -1)
            Column(Modifier.padding(top = 10.dp)) {
                ChipGrid(times, columns = 3) { m ->
                    val label = when (m) {
                        null -> "All day"
                        -1 -> other?.let { TaskWords.clock(it, is24) } ?: "Other…"
                        else -> TaskWords.clock(m, is24)
                    }
                    val on = when (m) {
                        null -> d.minute == null
                        -1 -> other != null
                        else -> d.minute == m
                    }
                    MonoChip(label, on, Modifier.weight(1f)) {
                        if (m == -1) pickTime = true else onChange(d.copy(minute = m))
                    }
                }
            }
            Text(
                TaskWords.lands(d, today, is24),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 10.dp),
            )
        }
    }
    if (pickDay) {
        TaskDatePicker(d.day ?: today, { onChange(d.copy(day = it, minute = if (d.day == null) 18 * 60 else d.minute)) }, { pickDay = false })
    }
    if (pickTime) {
        TimeOfDayDialog(
            title = "Time",
            initialMinutes = d.minute ?: 18 * 60,
            onConfirm = { onChange(d.copy(minute = it)); pickTime = false },
            onDismiss = { pickTime = false },
        )
    }
}

/** WHEN's time chips: mono 12 sp, 34 dp. */
@Composable
private fun MonoChip(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .height(34.dp)
            .then(if (selected) Modifier else Modifier.elevation(Elevation.E1, shape))
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        val style = MeruMono.kicker.copy(
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.sp,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        )
        BasicText(label, style = style, maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = style.fontSize))
    }
}

/** Low · Medium · High on a sunken track, 58 dp each; High goes red. */
@Composable
private fun PriorityPicker(priority: Int, onPick: (Int) -> Unit) {
    val track = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .height(36.dp)
            .clip(track)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(3.dp),
    ) {
        listOf(0 to "Low", 1 to "Medium", 2 to "High").forEach { (p, label) ->
            val on = p == priority
            val seg = RoundedCornerShape(9.dp)
            Box(
                Modifier
                    .widthIn(min = 58.dp)
                    .height(30.dp)
                    .then(if (on) Modifier.elevation(Elevation.E1, seg) else Modifier)
                    .clip(seg)
                    .background(if (!on) Color.Transparent else if (p == 2) danger else MaterialTheme.colorScheme.surface)
                    .selectable(selected = on, role = Role.RadioButton) { onPick(p) }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                val style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = when {
                        on && p == 2 -> Color.White
                        on -> MaterialTheme.colorScheme.onSurface
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Text(label, style = style, maxLines = 1)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagsRow(tags: List<TagEntity>, onRemove: (Long) -> Unit, onAdd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Tags", style = rowTitle())
        FlowRow(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val pill = RoundedCornerShape(16.dp)
            tags.forEach { tag ->
                Row(
                    Modifier
                        .height(32.dp)
                        .clip(pill)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(role = Role.Button, onClickLabel = "Remove #${tag.name}") { onRemove(tag.id) }
                        .padding(start = 10.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(tagAccent(tag).main))
                    Text("#${tag.name}", style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold), maxLines = 1)
                    Icon(Icons.Rounded.Close, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(12.dp))
                }
            }
            Box(
                Modifier
                    .height(32.dp)
                    .clip(pill)
                    .border(1.5.dp, MaterialTheme.colorScheme.outline, pill)
                    .clickable(role = Role.Button, onClick = onAdd)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("+ Tag", style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * "Tag it #hydration and finishing it adds +1 to Water. Linked tags are set on
 * the habit." Shown when a running count takes +1 from a tag.
 */
@Composable
private fun LinkedTagNote(allTags: List<TagEntity>, chosen: Set<Long>) {
    val repo = (LocalContext.current.applicationContext as? MeruApp)?.repository
    val habits by remember(repo) { repo?.habits ?: flowOf(emptyList()) }.collectAsState(emptyList())
    val linked = habits.filter { it.trackingMode == TrackingMode.COUNT.ordinal && it.linkedTagId != null && it.pausedAt == null }
    if (linked.isEmpty()) return
    val hit = linked.firstOrNull { it.linkedTagId in chosen }
    val habit = hit ?: linked.first()
    val tag = allTags.firstOrNull { it.id == habit.linkedTagId } ?: return
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(TaskIcons.Link, null, tint = com.chiraglabs.meru.ui.theme.HabitAccentPalette.resolve(habit.colorKey, habit.id, isDarkScheme).main, modifier = Modifier.size(18.dp))
        val ink = MaterialTheme.colorScheme.onSurface
        Text(
            buildAnnotatedString {
                if (hit != null) {
                    append("Finishing it adds +1 to ${habit.title}.")
                } else {
                    append("Tag it ")
                    withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold, color = ink)) { append("#${tag.name}") }
                    append(" and finishing it adds +1 to ${habit.title}.")
                }
                append(" Linked tags are set on the habit.")
            },
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
