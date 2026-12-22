package com.chiraglabs.meru.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.data.ChecklistItem
import com.chiraglabs.meru.data.Lead
import com.chiraglabs.meru.data.TagEntity
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TaskTemplate
import com.chiraglabs.meru.data.TaskTemplates
import com.chiraglabs.meru.ui.calendar.rememberUsualReminder
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.components.MeruSegmented
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.TagPickerDialog
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import java.time.LocalDate

private enum class NewTaskStep { QUICK, REPEAT, EDIT }

/**
 * Putting a task in: Quick add, and from it Repeat ("Add repeating task") or
 * Edit task ("Notes, checklist, tags and more"), one sheet at a time. Habit at
 * the top hands over to New habit through [onHabit]. [landsToday]: Today's
 * FAB, where a task with no date lands today.
 */
@Composable
fun NewTaskFlow(
    allTags: List<TagEntity>,
    onAdd: (TaskEntity, Set<Long>) -> Unit,
    onCreateTag: (String, String?, String?) -> Unit,
    onHabit: (() -> Unit)?,
    onDismiss: () -> Unit,
    landsToday: Boolean = false,
    /** A Board column's "+ Add" starts with its date or priority picked. */
    initial: QuickState = QuickState(),
    /** Meru's "Notes, checklist and more in Meru": Edit task first, with what was typed. */
    startInEditor: Boolean = false,
) {
    var step by remember { mutableStateOf(if (startInEditor) NewTaskStep.EDIT else NewTaskStep.QUICK) }
    // Closing Quick add with a line typed keeps it for next time (Back and a swipe down
    // used to throw it away). A start with something picked (a Board column) stays as asked.
    var q by remember { mutableStateOf(if (initial == QuickState()) QuickDraft.take() ?: initial else initial) }
    val today = LocalDate.now()
    val usual = rememberUsualReminder()

    when (step) {
        NewTaskStep.QUICK -> QuickAddSheet(
            state = q,
            allTags = allTags,
            landsToday = landsToday,
            usual = usual,
            onChange = { q = it },
            onAdd = { d -> onAdd(d.toTask(null), d.tagIds); onDismiss() },
            onRepeat = { step = NewTaskStep.REPEAT },
            onMore = { step = NewTaskStep.EDIT },
            onHabit = onHabit,
            onCreateTag = onCreateTag,
            onDismiss = { QuickDraft.keep(q); onDismiss() },
        )
        NewTaskStep.REPEAT -> RepeatSheet(
            draft = q.draft(today, landsToday, usual = usual),
            typed = q.text,
            onDone = { d -> if (d.title.isNotBlank()) { onAdd(d.toTask(null), d.tagIds); onDismiss() } },
            onDismiss = { step = NewTaskStep.QUICK },
        )
        NewTaskStep.EDIT -> TaskEditSheet(
            initial = null,
            seed = q.draft(today, landsToday, usual = usual),
            allTags = allTags,
            onSave = { t, tags -> onAdd(t, tags); onDismiss() },
            onDelete = null,
            onDismiss = onDismiss,
            onCreateTag = onCreateTag,
        )
    }
}

/**
 * The line being typed when Quick add was closed without adding. Held in memory
 * until the sheet next opens, where it comes back; adding or clearing the line ends it.
 */
internal object QuickDraft {
    private var kept: QuickState? = null

    fun keep(state: QuickState) {
        kept = state.takeIf { it.text.isNotBlank() }
    }

    fun take(): QuickState? = kept.also { kept = null }
}

/** What Quick add holds while you type. */
data class QuickState(
    val text: String = "",
    /** Keep as text: the typed date or repeat stays in the title. */
    val keep: Boolean = false,
    /** A day and time picked from the date chip, over what was read. */
    val picked: TaskDraft? = null,
    /** Remind as tapped; null follows the date (on when it has a time). */
    val remind: Boolean? = null,
    val high: Boolean = false,
    val tagIds: Set<Long> = emptySet(),
    val template: TaskTemplate? = null,
    /** The priority when High isn't on: Medium, or a Low column's Low. */
    val basePriority: Int = 1,
) {
    fun read(now: java.time.LocalDateTime = java.time.LocalDateTime.now()): QuickRead? = if (keep) null else QuickRead.of(text, now)

    /** [usual]: the person's usual reminder, or null while they haven't been asked: then at the time itself, as Quick add always did. */
    fun draft(today: LocalDate, landsToday: Boolean, now: java.time.LocalDateTime = java.time.LocalDateTime.now(), usual: Int? = null): TaskDraft {
        val r = read(now)
        val title = (r?.title ?: text.trim()).ifBlank { template?.title.orEmpty() }
        val day = if (picked != null) picked.day else r?.day ?: if (landsToday) today else null
        val minute = if (picked != null) picked.minute else r?.minute
        val items = template?.items.orEmpty().map { ChecklistItem(title = it) }
        return TaskDraft(
            title = title,
            day = day,
            minute = if (day == null) null else minute,
            priority = if (high) 2 else template?.priority ?: basePriority,
            remind = remind ?: (day != null && minute != null && usual != Lead.NONE),
            before = usual?.takeIf { it != Lead.NONE } ?: Lead.AT_START,
            checklist = items,
            checklistOn = template != null,
            tagIds = tagIds,
            repeat = r?.repeat,
        )
    }
}

/**
 * Quick add (QuickAdd board): Task | Habit, "What needs doing?" with the add
 * button, what was read with Keep as text, Date · Repeat · Remind · High · #,
 * START FROM, and "Notes, checklist, tags and more". Rides above the keyboard.
 */
@Composable
private fun QuickAddSheet(
    state: QuickState,
    allTags: List<TagEntity>,
    landsToday: Boolean,
    usual: Int?,
    onChange: (QuickState) -> Unit,
    onAdd: (TaskDraft) -> Unit,
    onRepeat: () -> Unit,
    onMore: () -> Unit,
    onHabit: (() -> Unit)?,
    onCreateTag: (String, String?, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val is24 = rememberIs24Hour()
    val today = LocalDate.now()
    val read = remember(state.text, state.keep) { state.read() }
    val draft = state.draft(today, landsToday, usual = usual)
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val saffronText = if (isDarkScheme) InkSaffron.SaffronLight else InkSaffron.SaffronText
    var whenOpen by rememberSaveable { mutableStateOf(false) }
    var tagsOpen by rememberSaveable { mutableStateOf(false) }
    var pendingTag by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(allTags, pendingTag) {
        val name = pendingTag ?: return@LaunchedEffect
        allTags.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let {
            onChange(state.copy(tagIds = state.tagIds + it.id))
            pendingTag = null
        }
    }
    fun add() { if (draft.title.isNotBlank()) onAdd(draft) }

    MeruSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp)) {
            if (onHabit != null) {
                MeruSegmented(
                    options = listOf(false, true),
                    selectedOption = false,
                    onSelect = { if (it) onHabit() },
                    labelProvider = { if (it) "Habit" else "Task" },
                    height = 38.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val field = RoundedCornerShape(16.dp)
                val ink = MaterialTheme.colorScheme.onSurface
                val style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = ink)
                BasicTextField(
                    value = state.text,
                    onValueChange = { onChange(state.copy(text = it.replace("\n", " "), keep = false)) },
                    singleLine = true,
                    textStyle = style,
                    cursorBrush = SolidColor(ink),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { add() }),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .elevation(Elevation.E1, field)
                        .clip(field)
                        .background(MaterialTheme.colorScheme.surface)
                        .border(2.dp, ink, field)
                        .focusRequester(focus)
                        .semantics { contentDescription = "What needs doing?" },
                    decorationBox = { inner ->
                        Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                            if (state.text.isEmpty()) Text("What needs doing?", style = style, color = com.chiraglabs.meru.ui.theme.Roles.ink3)
                            inner()
                        }
                    },
                )
                val canAdd = draft.title.isNotBlank()
                val btn = RoundedCornerShape(16.dp)
                Box(
                    Modifier
                        .size(52.dp)
                        .then(if (canAdd) Modifier.elevation(Elevation.E2, btn) else Modifier)
                        .clip(btn)
                        .background(if (canAdd) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(enabled = canAdd, role = Role.Button, onClickLabel = "Add task") { add() }
                        .semantics { contentDescription = "Add task" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(TaskIcons.ArrowUp, null, tint = if (canAdd) MaterialTheme.colorScheme.onPrimary else com.chiraglabs.meru.ui.theme.Roles.ink3, modifier = Modifier.size(20.dp))
                }
            }

            if (read != null) {
                val card = RoundedCornerShape(14.dp)
                Row(
                    Modifier
                        .padding(top = 10.dp)
                        .fillMaxWidth()
                        .elevation(Elevation.E1, card)
                        .clip(card)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(if (read.repeat != null) TaskIcons.Repeat else TaskIcons.Calendar, null, tint = saffronText, modifier = Modifier.size(16.dp))
                    val whenWords = read.repeat?.let { it.words() + (read.minute?.let { m -> ", " + TaskWords.clockFull(m, is24) } ?: "") }
                        ?: TaskWords.chip(TaskDraft(day = read.day, minute = read.minute), today, is24)
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = ink2)) { append("Read \"") }
                            withStyle(SpanStyle(color = saffronText, fontWeight = FontWeight.ExtraBold)) { append(read.phrase) }
                            withStyle(SpanStyle(color = ink2)) { append("\" as ") }
                            withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold)) { append(whenWords) }
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold),
                        modifier = Modifier.weight(1f),
                    )
                    val keepShape = RoundedCornerShape(10.dp)
                    Box(
                        Modifier
                            .height(32.dp)
                            .clip(keepShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable(role = Role.Button) { onChange(state.copy(keep = true)) }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Keep as text", style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold))
                    }
                }
            }

            Row(
                Modifier.padding(top = 10.dp).fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OptionChip(TaskIcons.Calendar, TaskWords.chip(draft, today, is24), on = draft.day != null, role = Role.Button) { whenOpen = true }
                OptionChip(TaskIcons.Repeat, draft.repeat?.chipWords() ?: "Repeat", on = draft.repeat != null, role = Role.Button) { onRepeat() }
                val rings = draft.due()?.takeIf { draft.minute != null }?.let { Lead.fit(draft.lead, it, System.currentTimeMillis()) } ?: Lead.NONE
                OptionChip(TaskIcons.Bell, if (rings > Lead.AT_START) Lead.words(rings) else "Remind", on = draft.remind && draft.day != null, role = Role.Switch) {
                    onChange(state.copy(remind = !(draft.remind && draft.day != null)))
                }
                OptionChip(TaskIcons.FlagOutline, "High", on = state.high, role = Role.Switch) { onChange(state.copy(high = !state.high)) }
                val chosen = allTags.filter { it.id in state.tagIds }
                OptionChip(
                    null,
                    when (chosen.size) { 0 -> "#"; 1 -> "#${chosen.first().name}"; else -> "# ${chosen.size}" },
                    on = chosen.isNotEmpty(),
                    role = Role.Button,
                    description = if (chosen.isEmpty()) "Tags" else "Tags, ${chosen.size} chosen",
                ) { tagsOpen = true }
            }

            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "START FROM",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.5.sp),
                    color = ink2,
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TaskTemplates.all.forEach { t ->
                        TemplateChip(t.chipLabel, t == state.template) {
                            onChange(state.copy(template = if (t == state.template) null else t))
                        }
                    }
                }
            }
            state.template?.let { t ->
                Text(
                    t.note,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                    color = ink2,
                    modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 8.dp),
                )
            }
            Row(
                Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .height(40.dp)
                    .clickable(role = Role.Button, onClick = onMore),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Notes, checklist, tags and more", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold), color = ink2)
                Spacer(Modifier.width(6.dp))
                Icon(TaskIcons.ChevronRight, null, tint = ink2, modifier = Modifier.size(12.dp))
            }
        }
    }

    if (whenOpen) {
        var d by remember { mutableStateOf(draft) }
        MeruSheet(onDismissRequest = { whenOpen = false }) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                Text(
                    "When",
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, fontWeight = FontWeight.ExtraBold),
                    modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 12.dp),
                )
                WhenPanel(d, today, is24) { d = it }
                Spacer(Modifier.height(16.dp))
                PrimaryButton("Done", {
                    onChange(state.copy(picked = TaskDraft(day = d.day, minute = d.minute)))
                    whenOpen = false
                })
            }
        }
    }

    if (tagsOpen) {
        TagPickerDialog(
            allTags = allTags,
            selectedTagIds = state.tagIds,
            tagUsageCounts = emptyMap(),
            onToggleTag = { id -> onChange(state.copy(tagIds = if (id in state.tagIds) state.tagIds - id else state.tagIds + id)) },
            onCreateTag = { name, color, icon ->
                pendingTag = name.trim()
                onCreateTag(name, color, icon)
            },
            onDismiss = { tagsOpen = false },
        )
    }
}

/** Date · Repeat · Remind · High · #: 38 dp, 13 radius, ink when on, white at e1 when off. */
@Composable
private fun OptionChip(icon: ImageVector?, label: String, on: Boolean, role: Role, description: String? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(13.dp)
    val fg = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .height(38.dp)
            .then(if (on) Modifier else Modifier.elevation(Elevation.E1, shape))
            .clip(shape)
            .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
            .then(
                if (role == Role.Switch) Modifier.toggleable(value = on, role = role) { onClick() }
                else Modifier.clickable(role = role, onClick = onClick),
            )
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(15.dp))
        Text(label, style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold), color = fg, maxLines = 1)
    }
}

/** START FROM: 32 dp pills. */
@Composable
private fun TemplateChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier
            .height(32.dp)
            .then(if (selected) Modifier else Modifier.elevation(Elevation.E1, shape))
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold),
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

/** The Repeat chip stays short: "Monthly", "Every 2 weeks", "After I finish". */
private fun com.chiraglabs.meru.data.TaskRepeat.chipWords(): String = when {
    freq == com.chiraglabs.meru.data.TaskRepeat.Freq.AFTER -> "After I finish"
    freq == com.chiraglabs.meru.data.TaskRepeat.Freq.WEEKLY && interval == 1 && days == com.chiraglabs.meru.data.TaskRepeat.WEEKDAYS -> "Weekdays"
    interval > 1 -> "Every $interval " + when (freq) {
        com.chiraglabs.meru.data.TaskRepeat.Freq.DAILY -> "days"
        com.chiraglabs.meru.data.TaskRepeat.Freq.WEEKLY -> "weeks"
        com.chiraglabs.meru.data.TaskRepeat.Freq.MONTHLY -> "months"
        else -> "years"
    }
    else -> freq.name.lowercase().replaceFirstChar { it.uppercase() }
}
