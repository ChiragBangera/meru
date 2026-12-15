package com.chiraglabs.meru.ui.habits

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.DEFAULT_MOMENTS
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitLineParser
import com.chiraglabs.meru.data.HabitStep
import com.chiraglabs.meru.data.HabitTemplate
import com.chiraglabs.meru.data.HabitTemplates
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.TagEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.ui.components.AllHabitIconsDialog
import com.chiraglabs.meru.ui.components.HabitIcon
import com.chiraglabs.meru.ui.components.Hairline
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.components.Radio
import com.chiraglabs.meru.ui.components.MeruConfirmDialog
import com.chiraglabs.meru.ui.components.MeruFilledChip
import com.chiraglabs.meru.ui.components.AppPanel
import com.chiraglabs.meru.ui.components.MeruSegmented
import com.chiraglabs.meru.ui.components.MeruStepper
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.components.SectionLabel
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.SunkenField
import com.chiraglabs.meru.ui.components.TagPickerDialog
import com.chiraglabs.meru.ui.components.TimeOfDayDialog
import com.chiraglabs.meru.ui.components.formatDate
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.HabitAccentPalette
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.settled
import com.chiraglabs.meru.ui.theme.settledColor
import kotlinx.coroutines.flow.flowOf

private enum class EditorPage { MAIN, SCHEDULE, STARTERS, NAME, MORE }

/** Picker order (Build plan §2 hues): Iris, Plum, Sage, Sky, Ochre, Teal, Stone, Clay. */
private val hueKeys = listOf("indigo", "lavender", "moss", "blue", "amber", "ocean", "slate", "coral")

/**
 * New habit and Edit habit (boards NewHabit1–3, EditHabit): one sheet. A new
 * habit starts from a typed line that fills the fields below; Schedule opens
 * in place; colour, tags, steps and why sit under More. Editing adds pause,
 * archive and delete.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HabitEditorSheet(
    initial: HabitEntity?,
    allTags: List<TagEntity> = emptyList(),
    initialTagIds: Set<Long> = emptySet(),
    accumulatingHabitLinkedTagIds: Set<Long> = emptySet(),
    hasHistory: Boolean = false,
    onSave: (HabitEntity, Set<Long>) -> Unit,
    onCreateTag: (String) -> Unit = {},
    onCreateTagWithColorAndIcon: ((String, String?, String?) -> Unit)? = null,
    onDelete: (() -> Unit)?,
    onDeleteForever: (() -> Unit)? = null,
    onPause: ((resumeAt: Long?) -> Unit)? = null,
    onResume: (() -> Unit)? = null,
    /** A new habit planned at this minute already (Calendar's "+ New habit at 3 pm"). */
    newAtMinute: Int? = null,
    onDismiss: () -> Unit,
) {
    val repository = (LocalContext.current.applicationContext as? MeruApp)?.repository
    val moments by remember(repository) { repository?.moments ?: flowOf(DEFAULT_MOMENTS) }.collectAsState(initial = emptyList())
    val habits by remember(repository) { repository?.habits ?: flowOf(emptyList()) }.collectAsState(initial = emptyList())
    val others = remember(habits, initial) { habits.filter { it.id != initial?.id } }
    val sessions by remember(repository, initial?.id) {
        initial?.let { repository?.effortSessionsForHabit(it.id) } ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val history = remember(sessions) { HabitHistory.of(sessions) }
    val is24 = rememberIs24Hour()

    val startDraft = remember {
        initial?.let { HabitDraft.from(it, initialTagIds) }
            ?: newAtMinute?.let { HabitDraft(time = TimeMode.CLOCK, clockMinute = it) }
            ?: HabitDraft()
    }
    var draft by remember { mutableStateOf(startDraft) }
    var line by remember { mutableStateOf("") }
    var heard by remember { mutableStateOf<List<String>>(emptyList()) }
    var page by remember { mutableStateOf(EditorPage.MAIN) }
    var moreOpen by remember { mutableStateOf(initial != null) }

    var askUnsaved by remember { mutableStateOf(false) }
    var askSwitch by remember { mutableStateOf<TrackingMode?>(null) }
    var askSwitchKind by remember { mutableStateOf(false) }
    var askPause by remember { mutableStateOf(false) }
    var askArchive by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }
    var pickIcon by remember { mutableStateOf(false) }
    var pickTags by remember { mutableStateOf(false) }

    val isNew = initial == null
    val changed = draft != startDraft || line.isNotBlank()
    val valid = draft.title.isNotBlank() && !(draft.days == DaysMode.DAYS && draft.weekdays.isEmpty())
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.2f
    val accent = HabitAccentPalette.resolve(if (isNew) draft.shownColorKey else draft.colorKey, initial?.id ?: 0L, dark)

    val dismiss = { if (changed) askUnsaved = true else onDismiss() }
    val save = {
        if (valid) {
            val base = initial ?: HabitEntity(title = draft.title, createdAt = System.currentTimeMillis())
            onSave(draft.toHabit(base, moments, others), draft.tagIds)
        }
    }
    val back = { if (page != EditorPage.MAIN) page = EditorPage.MAIN else dismiss() }
    // What the typed line said a keystroke ago, so a half-typed reading can be taken back.
    var lastRead by remember { mutableStateOf<HabitLineParser.Result?>(null) }
    val switchTo = { t: TrackingMode -> draft = draft.copy(tracking = t, target = HabitDraft.goalFor(t), runningTotal = false) }

    fun applyLine(text: String) {
        line = text
        val r = HabitLineParser.parse(text, moments, others.map { it.id to it.title })
        heard = r.heard
        draft = draft.withLine(r, lastRead)
        lastRead = r
    }

    fun applyStarter(t: HabitTemplate) {
        val amount = when (t.trackingMode) {
            TrackingMode.MINUTES -> " ${t.target.toInt()} min"
            TrackingMode.COUNT -> " ${t.target.toInt()} ${t.unit.ifBlank { "times" }}"
            TrackingMode.DONE -> ""
        }
        applyLine(t.title + amount)
        draft = draft.copy(
            icon = t.icon,
            iconPicked = true,
            colorKey = if (t.colorKey == "auto") draft.colorKey else t.colorKey,
            steps = t.steps.map { HabitStep(it) },
            stepsOn = t.trackingMode == TrackingMode.DONE && t.steps.isNotEmpty(),
        )
        page = EditorPage.MAIN
    }

    MeruSheet(
        onDismissRequest = dismiss,
        // Dragging a changed sheet away would lose the edits; it asks first.
        canSwipeAway = !changed,
        // Back steps out of Schedule, Name or More first; the sheet handles it below.
        handleBack = false,
    ) {
        BackHandler(onBack = back)
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                val forward = targetState != EditorPage.MAIN
                (slideInHorizontally { if (forward) it / 6 else -it / 6 } + fadeIn()) togetherWith
                    (slideOutHorizontally { if (forward) -it / 6 else it / 6 } + fadeOut())
            },
            label = "editorPage",
            modifier = Modifier.fillMaxHeight(),
        ) { p ->
            when (p) {
                EditorPage.MAIN -> if (initial != null) {
                    EditorFrame(
                        title = "Edit habit",
                        leading = null,
                        onClose = dismiss,
                        closeOnLeft = true,
                        headerAction = { SaveChip(enabled = changed && valid, onClick = save) },
                    ) {
                        EditMainPage(
                            initial = initial,
                            draft = draft,
                            onDraft = { draft = it },
                            history = history,
                            accentMain = accent.main,
                            accentTint = accent.container,
                            accentName = accent.name,
                            moments = moments,
                            others = others,
                            allTags = allTags,
                            is24 = is24,
                            onName = { page = EditorPage.NAME },
                            onSwitch = { askSwitchKind = true },
                            onSchedule = { page = EditorPage.SCHEDULE },
                            onMore = { page = EditorPage.MORE },
                            onPause = if (initial.pausedAt == null && onPause != null) ({ askPause = true }) else null,
                            onResume = if (initial.pausedAt != null) onResume else null,
                            onArchive = onDelete?.let { { askArchive = true } },
                            onDeleteForever = onDeleteForever?.let { { askDelete = true } },
                        )
                    }
                } else EditorFrame(
                    title = if (isNew) "New habit" else "Edit habit",
                    leading = null,
                    onClose = dismiss,
                    headerAction = if (isNew) null else ({ SaveChip(enabled = changed && valid, onClick = save) }),
                    primary = if (isNew) {
                        val name = draft.title.trim()
                        (if (name.isEmpty()) "Create habit" else "Create $name · ${draft.amountText()}") to save
                    } else {
                        null
                    },
                    primaryEnabled = valid,
                ) {
                    MainPage(
                        initial = initial,
                        draft = draft,
                        onDraft = { draft = it },
                        line = line,
                        heard = heard,
                        onLine = ::applyLine,
                        accentMain = accent.main,
                        accentTint = accent.container,
                        moments = moments,
                        others = others,
                        is24 = is24,
                        allTags = allTags,
                        lockedLinkTags = accumulatingHabitLinkedTagIds,
                        moreOpen = moreOpen,
                        onToggleMore = { moreOpen = !moreOpen },
                        onTracking = { t ->
                            if (!isNew && hasHistory && TrackingMode.entries[initial.trackingMode] != t && draft.tracking != t) {
                                askSwitch = t
                            } else {
                                draft = draft.copy(tracking = t, target = HabitDraft.goalFor(t), runningTotal = false)
                            }
                        },
                        onSchedule = { page = EditorPage.SCHEDULE },
                        onStarters = { page = EditorPage.STARTERS },
                        onPickIcon = { pickIcon = true },
                        onPickTags = { pickTags = true },
                        onPause = if (initial?.pausedAt == null && onPause != null) ({ askPause = true }) else null,
                        onResume = if (initial?.pausedAt != null) onResume else null,
                        onArchive = onDelete?.let { { askArchive = true } },
                        onDeleteForever = onDeleteForever?.let { { askDelete = true } },
                    )
                }
                EditorPage.SCHEDULE -> EditorFrame(
                    title = "Schedule",
                    leading = { page = EditorPage.MAIN },
                    onClose = null,
                    primary = "Done" to { page = EditorPage.MAIN },
                ) {
                    SchedulePage(draft, { draft = it }, accent.main, accent.container, moments, others, is24)
                }
                EditorPage.NAME -> EditorFrame(
                    title = "Name",
                    leading = { page = EditorPage.MAIN },
                    onClose = null,
                    primary = "Done" to { page = EditorPage.MAIN },
                ) {
                    HeroCard(
                        isNew = false,
                        text = draft.title,
                        onText = { draft = draft.copy(title = it) },
                        caption = "The name shows on Today, the calendar and every nudge.",
                        icon = draft.shownIcon,
                        main = accent.main,
                        tint = accent.container,
                        onIcon = { pickIcon = true },
                    )
                    ColourAndIcon(draft, { draft = it }, onPickIcon = { pickIcon = true }, isNew = false, habitId = initial?.id ?: 0L)
                }
                EditorPage.MORE -> EditorFrame(
                    title = "More",
                    leading = { page = EditorPage.MAIN },
                    onClose = null,
                    primary = "Done" to { page = EditorPage.MAIN },
                ) {
                    if (draft.isCheck) {
                        SectionLabel("Steps")
                        Note("Break it into steps if it has parts; the last step ticks it off.", Modifier.padding(horizontal = 22.dp))
                        Column(Modifier.padding(horizontal = 16.dp)) { StepsEditor(draft) { draft = it } }
                    }
                    MoreSections(draft, { draft = it }, allTags, accumulatingHabitLinkedTagIds, { pickIcon = true }, { pickTags = true }, isNew = false, habitId = initial?.id ?: 0L, showColour = false)
                }
                EditorPage.STARTERS -> EditorFrame(
                    title = "Need an idea?",
                    leading = { page = EditorPage.MAIN },
                    onClose = null,
                ) {
                    StartersPage(onPick = ::applyStarter)
                }
            }
        }
    }

    if (askUnsaved) {
        MeruConfirmDialog(
            title = if (isNew) "Discard this habit?" else "Discard your changes?",
            message = if (isNew) "Nothing has been saved yet." else "${initial.title} stays as it was.",
            confirmLabel = "Discard",
            dismissLabel = "Keep editing",
            isDestructive = true,
            onConfirm = { askUnsaved = false; onDismiss() },
            onDismiss = { askUnsaved = false },
        )
    }
    askSwitch?.let { t ->
        MeruConfirmDialog(
            title = "Track it differently?",
            message = "Your history stays. From today it's read in the new way" +
                (if (t == TrackingMode.DONE) ": a day with any log counts as done." else "."),
            confirmLabel = "Switch",
            dismissLabel = "Keep " + trackingLabel(draft.tracking).lowercase(),
            onConfirm = {
                draft = draft.copy(tracking = t, target = HabitDraft.goalFor(t), runningTotal = false)
                askSwitch = null
            },
            onDismiss = { askSwitch = null },
        )
    }
    if (askSwitchKind && initial != null) {
        SwitchDialog(
            current = draft.tracking,
            history = history,
            onSwitch = { t -> switchTo(t); askSwitchKind = false },
            onDismiss = { askSwitchKind = false },
        )
    }
    if (askPause && initial != null) {
        PauseDialog(initial.title, onPause = { until -> askPause = false; onPause?.invoke(until) }, onDismiss = { askPause = false })
    }
    if (askArchive && initial != null) {
        ArchiveDialog(initial.title, history, onArchive = { askArchive = false; onDelete?.invoke() }, onDismiss = { askArchive = false })
    }
    if (askDelete && initial != null) {
        DeleteDialog(
            initial.title,
            TrackingMode.entries.getOrElse(initial.trackingMode) { TrackingMode.DONE },
            history,
            onDelete = { askDelete = false; onDeleteForever?.invoke() },
            onArchiveInstead = { askDelete = false; askArchive = true },
            onDismiss = { askDelete = false },
        )
    }
    if (pickIcon) {
        AllHabitIconsDialog(
            selectedIcon = draft.shownIcon,
            accentColor = accent.main,
            onSelectIcon = { draft = draft.copy(icon = it, iconPicked = true); pickIcon = false },
            onDismiss = { pickIcon = false },
        )
    }
    if (pickTags) {
        TagPickerDialog(
            allTags = allTags,
            selectedTagIds = draft.tagIds,
            tagUsageCounts = emptyMap(),
            onToggleTag = { id -> draft = draft.copy(tagIds = if (id in draft.tagIds) draft.tagIds - id else draft.tagIds + id) },
            onCreateTag = { name, color, icon -> onCreateTagWithColorAndIcon?.invoke(name, color, icon) ?: onCreateTag(name) },
            onDismiss = { pickTags = false },
        )
    }
}

private fun trackingLabel(t: TrackingMode) = when (t) {
    TrackingMode.DONE -> "Check off"
    TrackingMode.COUNT -> "Count"
    TrackingMode.MINUTES -> "Time"
}

// ── Frame: header, scrolling body, sticky primary ───────────────────────

@Composable
private fun EditorFrame(
    title: String,
    leading: (() -> Unit)?,
    onClose: (() -> Unit)?,
    closeOnLeft: Boolean = false,
    headerAction: (@Composable () -> Unit)? = null,
    primary: Pair<String, () -> Unit>? = null,
    primaryEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val paper = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxWidth().fillMaxHeight()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(52.dp).padding(start = if (leading == null && !closeOnLeft) 20.dp else 8.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (closeOnLeft && onClose != null) {
                    IconButton(onClick = onClose, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }
                if (leading != null) {
                    IconButton(onClick = leading, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Back")
                    }
                }
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, fontWeight = FontWeight.ExtraBold),
                    textAlign = if (leading != null) androidx.compose.ui.text.style.TextAlign.Center else null,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                // Balances the back button so a sub-page's title sits in the middle.
                if (leading != null && headerAction == null && onClose == null) Spacer(Modifier.width(44.dp))
                headerAction?.invoke()
                if (onClose != null && !closeOnLeft) {
                    IconButton(onClick = onClose, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = if (primary != null) 112.dp else 32.dp),
                content = content,
            )
        }
        if (primary != null) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(0f to paper.copy(alpha = 0f), 0.3f to paper))
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
            ) {
                PrimaryButton(primary.first, primary.second, enabled = primaryEnabled, icon = if (leading == null) Icons.Rounded.Check else null)
            }
        }
    }
}

private fun Modifier.fillMaxSize() = this.fillMaxWidth().fillMaxHeight()

@Composable
private fun SaveChip(enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .padding(end = 6.dp)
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

// ── Main page ────────────────────────────────────────────────────────────

@Composable
private fun MainPage(
    initial: HabitEntity?,
    draft: HabitDraft,
    onDraft: (HabitDraft) -> Unit,
    line: String,
    heard: List<String>,
    onLine: (String) -> Unit,
    accentMain: Color,
    accentTint: Color,
    moments: List<MomentEntity>,
    others: List<HabitEntity>,
    is24: Boolean,
    allTags: List<TagEntity>,
    lockedLinkTags: Set<Long>,
    moreOpen: Boolean,
    onToggleMore: () -> Unit,
    onTracking: (TrackingMode) -> Unit,
    onSchedule: () -> Unit,
    onStarters: () -> Unit,
    onPickIcon: () -> Unit,
    onPickTags: () -> Unit,
    onPause: (() -> Unit)?,
    onResume: (() -> Unit)?,
    onArchive: (() -> Unit)?,
    onDeleteForever: (() -> Unit)?,
) {
    val isNew = initial == null
    if (onResume != null && initial?.pausedAt != null) {
        PausedBanner(initial.pausedAt, onResume)
    }

    HeroCard(
        isNew = isNew,
        text = if (isNew) line else draft.title,
        onText = { if (isNew) onLine(it) else onDraft(draft.copy(title = it)) },
        caption = if (isNew) heardCaption(line, draft.title, heard) else editCaption(initial, draft, moments, others),
        icon = draft.shownIcon,
        main = accentMain,
        tint = accentTint,
        onIcon = onPickIcon,
    )
    if (isNew) {
        Row(Modifier.padding(horizontal = 22.dp).padding(top = 8.dp), verticalAlignment = Alignment.Top) {
            Text(
                "Say it the way you'd say it: “Read 20 pages after dinner”, “Run 3 times a week at 6 am”. Any name works.",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                color = Roles.ink3,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                "Need an idea?",
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clickable(role = Role.Button, onClick = onStarters).padding(vertical = 2.dp),
            )
        }
    }

    SectionLabel("Track it as")
    TrackPanel(draft, onDraft, onTracking)

    SectionLabelAside("Schedule", "TAP TO CHANGE")
    val start = remember(draft, moments, others) {
        windowStart(draft.toHabit(initial ?: HabitEntity(title = ""), moments, others), moments, others)
    }
    AppPanel {
        SummaryRow("Days", draft.daysText(), null, divider = false, onClick = onSchedule)
        SummaryRow("Time", draft.whenText(moments, others, is24), draft.planText(start, is24), onClick = onSchedule)
        if (rememberMeruOn()) {
            val peek = remember(draft, moments, others) { peekMinute(draft, initial ?: HabitEntity(title = draft.title), moments, others) }
            SummaryRow("How Meru nudges", NudgeWords.title(draft.nudge), NudgeWords.row(draft, peek, is24), onClick = onSchedule)
        } else {
            SummaryRow("Reminder", reminderValue(draft, initial, moments, others, is24), reminderSub(draft), onClick = onSchedule)
        }
    }

    if (isNew) {
        MoreToggle(open = moreOpen, draft = draft, accentName = HabitAccentPalette.nameFor(draft.shownColorKey), onClick = onToggleMore)
    }
    AnimatedVisibility(visible = moreOpen || !isNew) {
        Column {
            MoreSections(draft, onDraft, allTags, lockedLinkTags, onPickIcon, onPickTags, isNew, initial?.id ?: 0L)
        }
    }

    if (!isNew) {
        SectionLabel("Pause, archive or delete")
        AppPanel {
            if (onPause != null) {
                ActionRow(Icons.Rounded.Pause, "Pause", "Vacation, illness, a busy week. Strength and streak hold still.", divider = false, onClick = onPause)
            }
            if (onArchive != null) {
                ActionRow(Icons.Rounded.Archive, "Archive", "Off Today and Habits. History stays in Effort; restore any time.", divider = onPause != null, onClick = onArchive)
            }
            if (onDeleteForever != null) {
                ActionRow(Icons.Rounded.DeleteOutline, "Delete forever", "Removes the habit and every log of it.", danger = true, divider = true, onClick = onDeleteForever)
            }
        }
    }
}

private fun heardCaption(line: String, name: String, heard: List<String>): String = when {
    line.isBlank() -> "Start typing. An amount, a time or “after coffee” fills in the rest."
    heard.isEmpty() -> "Saved as “${name.ifBlank { "this habit" }}”. Add an amount or a time and it fills in below."
    else -> "Saved as “${name.ifBlank { "this habit" }}”. Picked up ${heard.joinToString(", ")}; change any of it below."
}

private fun editCaption(h: HabitEntity, d: HabitDraft, moments: List<MomentEntity>, others: List<HabitEntity>): String {
    val type = trackingLabel(d.tracking)
    val amount = when {
        d.isTime -> "${d.target} min a day"
        d.isCount && d.runningTotal -> "running total"
        d.isCount -> "${d.target} ${d.unit.ifBlank { "times" }} a day"
        else -> d.daysText().lowercase()
    }
    val whenWords = d.whenText(moments, others, false).lowercase()
    return "$type · $amount · $whenWords\nStarted ${formatDate(h.createdAt)}"
}

@Composable
private fun PausedBanner(pausedAt: Long, onResume: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .padding(bottom = 12.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(settledColor)
            .settled(shape)
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Paused since ${formatDate(pausedAt)}",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        Row(
            Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.primary)
                .clickable(role = Role.Button, onClick = onResume)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.PlayArrow, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Resume", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun HeroCard(
    isNew: Boolean,
    text: String,
    onText: (String) -> Unit,
    caption: String,
    icon: String,
    main: Color,
    tint: Color,
    onIcon: () -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp)
            .fillMaxWidth()
            .elevation(Elevation.E2, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HueDisc(main, tint)
            Spacer(Modifier.width(12.dp))
            val style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp)
            BasicTextField(
                value = text,
                onValueChange = { onText(it.take(if (isNew) 80 else 60)) },
                singleLine = true,
                textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                modifier = Modifier.weight(1f).semantics { contentDescription = if (isNew) "What will you do?" else "Name" },
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (text.isEmpty()) Text(if (isNew) "What will you do?" else "Name", style = style, color = Roles.ink3)
                        inner()
                    }
                },
            )
        }
        Hairline(Modifier.padding(top = 10.dp))
        Text(
            caption,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

@Composable
private fun TrackPanel(draft: HabitDraft, onDraft: (HabitDraft) -> Unit, onTracking: (TrackingMode) -> Unit) {
    PanelBox {
        MeruSegmented(
            options = listOf(TrackingMode.DONE, TrackingMode.COUNT, TrackingMode.MINUTES),
            selectedOption = draft.tracking,
            onSelect = onTracking,
            labelProvider = ::trackingLabel,
            modifier = Modifier.fillMaxWidth(),
        )
        when (draft.tracking) {
            TrackingMode.MINUTES -> {
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    MeruStepper(draft.target, { onDraft(draft.copy(target = it).let { d -> d.copy(minimum = d.suggestedMinimum) }) }, range = 5..600, step = 5, unitLabel = "minutes")
                    Spacer(Modifier.width(12.dp))
                    Text("min a day", style = MaterialTheme.typography.titleSmall)
                }
                Note("Start it with the focus timer, or log the minutes after.")
            }
            TrackingMode.COUNT -> {
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!draft.runningTotal) {
                        MeruStepper(draft.target, { onDraft(draft.copy(target = it).let { d -> d.copy(minimum = d.suggestedMinimum) }) }, range = 1..999, unitLabel = draft.unit)
                        Spacer(Modifier.width(10.dp))
                    }
                    SunkenField(
                        value = draft.unit,
                        onValueChange = { onDraft(draft.copy(unit = it)) },
                        placeholder = "glasses, pages…",
                        label = "Unit",
                        maxLength = 20,
                        suffix = if (draft.runningTotal) null else "a day",
                        modifier = Modifier.weight(1f),
                    )
                }
                SwitchLine(
                    title = "Just keep a running total",
                    sub = "No daily goal and no streak. Every +1 adds up.",
                    checked = draft.runningTotal,
                    onChange = { onDraft(draft.copy(runningTotal = it)) },
                )
            }
            TrackingMode.DONE -> {
                Note("Done or not, once on the day. Break it into steps if it has parts; the last step ticks it off.")
                StepsEditor(draft, onDraft)
            }
        }
        if (draft.hasFloor) {
            Hairline(Modifier.padding(top = 10.dp))
            val unitWord = if (draft.isTime) "min" else draft.unit.ifBlank { "times" }
            SwitchLine(
                title = "Bad-day minimum",
                sub = if (draft.floorOn) {
                    "On a rough day, ${draft.suggestedMinimum} $unitWord still keeps the chain. It counts as part done, never as missed."
                } else {
                    "Off. Anything short of the goal counts as part done."
                },
                checked = draft.floorOn,
                onChange = { on -> onDraft(draft.copy(floorOn = on, minimum = draft.suggestedMinimum)) },
            )
        }
    }
}

@Composable
private fun StepsEditor(draft: HabitDraft, onDraft: (HabitDraft) -> Unit) {
    var newStep by remember { mutableStateOf("") }
    var alertFor by remember { mutableStateOf<Int?>(null) }
    val is24 = rememberIs24Hour()
    val shape = RoundedCornerShape(15.dp)
    Column(
        Modifier
            .padding(top = 8.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(settledColor),
    ) {
        draft.steps.forEachIndexed { i, step ->
            if (i > 0) Hairline()
            Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", style = MeruMono.kicker.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold), color = Roles.ink3, modifier = Modifier.width(18.dp))
                Text(step.title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (step.weekdaysOnly) {
                    // Set from the habit page's "Weekdays only"; tap to ask for it every day again.
                    Box(
                        Modifier
                            .padding(end = 6.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable(role = Role.Button, onClickLabel = "Ask every day") {
                                onDraft(draft.copy(steps = draft.steps.mapIndexed { j, s -> if (j == i) s.copy(weekdaysOnly = false) else s }))
                            }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                    ) {
                        Text("Weekdays", style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val hasAlert = step.reminderMinutes != null
                Box(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (hasAlert) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                        .clickable(role = Role.Button, onClickLabel = "Step alert") { alertFor = i }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                ) {
                    Text(
                        step.reminderMinutes?.let { clockWords(it, is24) } ?: "Alert",
                        style = MeruMono.kicker.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
                        color = if (hasAlert) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { onDraft(draft.copy(steps = draft.steps.filterIndexed { j, _ -> j != i })) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Remove ${step.title}", tint = Roles.ink3, modifier = Modifier.size(14.dp))
                }
            }
        }
        if (draft.steps.isNotEmpty()) Hairline()
        val add = {
            val t = newStep.trim()
            if (t.isNotEmpty() && draft.steps.size < 10) {
                onDraft(draft.copy(steps = draft.steps + HabitStep(t), stepsOn = true))
                newStep = ""
            }
        }
        Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("+", style = MaterialTheme.typography.titleMedium, color = Roles.ink3, modifier = Modifier.width(18.dp))
            BasicTextField(
                value = newStep,
                onValueChange = { newStep = it.take(60) },
                singleLine = true,
                textStyle = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp, color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { add() }),
                modifier = Modifier.weight(1f).semantics { contentDescription = "Add a step" },
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (newStep.isEmpty()) Text(if (draft.steps.isEmpty()) "Add a step (optional)" else "Add a step", style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp), color = Roles.ink3)
                        inner()
                    }
                },
            )
            val ready = newStep.isNotBlank()
            Box(
                Modifier
                    .height(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (ready) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable(enabled = ready, role = Role.Button, onClick = add)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Add",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold),
                    color = if (ready) MaterialTheme.colorScheme.onPrimary else Roles.ink3,
                )
            }
        }
    }
    alertFor?.let { i ->
        val step = draft.steps.getOrNull(i)
        if (step != null) {
            TimeOfDayDialog(
                title = step.title,
                initialMinutes = step.reminderMinutes,
                onConfirm = { m ->
                    onDraft(draft.copy(steps = draft.steps.mapIndexed { j, s -> if (j == i) s.copy(reminderMinutes = m) else s }))
                    alertFor = null
                },
                onDismiss = { alertFor = null },
                onClear = {
                    onDraft(draft.copy(steps = draft.steps.mapIndexed { j, s -> if (j == i) s.copy(reminderMinutes = null) else s }))
                    alertFor = null
                },
            )
        } else {
            alertFor = null
        }
    }
}

@Composable
private fun MoreToggle(open: Boolean, draft: HabitDraft, accentName: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val chosen = draft.tagIds.size
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .padding(top = 12.dp)
            .fillMaxWidth()
            .then(if (open) Modifier else Modifier.elevation(Elevation.E1, shape))
            .clip(shape)
            .background(if (open) Color.Transparent else MaterialTheme.colorScheme.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (open) "Fewer options" else "Colour, tags" + (if (draft.isCount) ", count from tasks" else "") + ", why",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                if (open) "All optional. Change them later from the habit." else
                    "$accentName · $chosen tag${if (chosen == 1) "" else "s"}" + if (draft.why.isNotBlank()) " · “${draft.why}”" else "",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            Icons.Rounded.KeyboardArrowDown,
            contentDescription = null,
            tint = Roles.ink3,
            modifier = Modifier.size(20.dp).rotate(if (open) 180f else 0f),
        )
    }
}

@Composable
private fun ColourAndIcon(
    draft: HabitDraft,
    onDraft: (HabitDraft) -> Unit,
    onPickIcon: () -> Unit,
    isNew: Boolean,
    habitId: Long,
    showIcon: Boolean = true,
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.2f
    // An old "auto" habit shows the hue it's drawn in today.
    val selectedHue = if (isNew) draft.shownColorKey else HabitAccentPalette.resolve(draft.colorKey, habitId, dark).key
    SectionLabel(if (showIcon) "Colour and icon" else "Colour")
    PanelBox(padding = if (showIcon) 12.dp else 10.dp) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            hueKeys.forEach { key ->
                val hue = HabitAccentPalette.resolve(key, 0L, dark)
                val selected = selectedHue == key
                val ring = MaterialTheme.colorScheme.onSurface
                val paper = MaterialTheme.colorScheme.surface
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.RadioButton, onClickLabel = hue.name) { onDraft(draft.copy(colorKey = key)) }
                        .semantics { contentDescription = hue.name + if (selected) ", selected" else "" },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(38.dp)) {
                        // A 30 dp swatch; the chosen one gets a 2 dp paper gap and a 2 dp ink ring.
                        if (selected) {
                            drawCircle(ring, radius = 19.dp.toPx())
                            drawCircle(paper, radius = 17.dp.toPx())
                        }
                        drawCircle(hue.main, radius = 15.dp.toPx())
                    }
                }
            }
        }
        if (showIcon) {
            Hairline(Modifier.padding(top = 12.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onPickIcon)
                    .padding(top = 10.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Icon", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                HabitIcon(draft.shownIcon, modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.width(8.dp))
                Text("Change", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

}

@Composable
private fun MoreSections(
    draft: HabitDraft,
    onDraft: (HabitDraft) -> Unit,
    allTags: List<TagEntity>,
    lockedLinkTags: Set<Long>,
    onPickIcon: () -> Unit,
    onPickTags: () -> Unit,
    isNew: Boolean,
    habitId: Long,
    showColour: Boolean = true,
) {
    if (showColour) ColourAndIcon(draft, onDraft, onPickIcon, isNew, habitId, showIcon = false)

    SectionLabel("Tags")
    TagGrid(draft, onDraft, allTags, onPickTags)

    if (draft.isCount) {
        SectionLabel("Count from tasks")
        val linkable = allTags.filter { it.id in draft.tagIds && (it.id !in lockedLinkTags || it.id == draft.linkedTagId) }
        val tag = linkable.firstOrNull { it.id == draft.linkedTagId } ?: linkable.firstOrNull()
        PanelBox(padding = 0.dp) {
            SwitchRow(
                title = if (tag != null) "Add +1 when I finish a #${tag.name} task" else "Add +1 when I finish a tagged task",
                sub = if (tag != null) "Your task list keeps this count for you." else "Pick a tag above first; tasks with it count here.",
                checked = tag != null && draft.linkedTagId == tag.id,
                enabled = tag != null,
                onChange = { on -> onDraft(draft.copy(linkedTagId = if (on) tag?.id else null)) },
            )
        }
    }

    SectionLabel("A line for yourself")
    PanelBox(padding = 0.dp) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            BasicTextField(
                value = draft.why,
                onValueChange = { onDraft(draft.copy(why = it.take(80))) },
                singleLine = true,
                textStyle = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Why this matters" },
                decorationBox = { inner ->
                    Box {
                        if (draft.why.isEmpty()) {
                            Text("Why this matters to you", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold), color = Roles.ink3)
                        }
                        inner()
                    }
                },
            )
            Text(
                if (draft.isTime) "Shown quietly when the focus timer starts." else "Shown on the reminder and the habit’s page.",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
    if (isNew) Spacer(Modifier.height(4.dp))
}

/** Tags (NewHabit1): three to a row, each a dot in its tag colour and the name; "+ New tag" last. */
@Composable
private fun TagGrid(draft: HabitDraft, onDraft: (HabitDraft) -> Unit, allTags: List<TagEntity>, onNewTag: () -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.2f
    val cells: List<TagEntity?> = allTags + null
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        cells.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { tag ->
                    val shape = RoundedCornerShape(18.dp)
                    if (tag == null) {
                        Box(
                            Modifier.weight(1f).height(36.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable(role = Role.Button, onClick = onNewTag),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("+ New tag", style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        val on = tag.id in draft.tagIds
                        val accent = com.chiraglabs.meru.ui.theme.TagAccentPalette.resolve(tag, dark)
                        Row(
                            Modifier
                                .weight(1f)
                                .height(36.dp)
                                .then(if (on) Modifier else Modifier.elevation(Elevation.E1, shape))
                                .clip(shape)
                                .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                                .clickable(role = Role.Checkbox) {
                                    onDraft(draft.copy(tagIds = if (on) draft.tagIds - tag.id else draft.tagIds + tag.id))
                                }
                                .padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(if (on) accent.inverseMain else accent.main))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "#" + tag.name,
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold),
                                color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    sub: String,
    divider: Boolean,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    Column {
        if (divider) Hairline()
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ── Schedule page (NewHabit2) ────────────────────────────────────────────

@Composable
private fun SchedulePage(
    draft: HabitDraft,
    onDraft: (HabitDraft) -> Unit,
    main: Color,
    tint: Color,
    moments: List<MomentEntity>,
    others: List<HabitEntity>,
    is24: Boolean,
) {
    var pickClock by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(14.dp).clip(CircleShape).background(tint), contentAlignment = Alignment.Center) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(main))
        }
        Spacer(Modifier.width(8.dp))
        Text(
            draft.title.ifBlank { "This habit" } + " · " + draft.amountText() + if (draft.isCheck) "" else " a day",
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    SectionLabel("Days")
    PanelBox {
        MeruSegmented(
            options = DaysMode.entries,
            selectedOption = draft.days,
            onSelect = { onDraft(draft.copy(days = it)) },
            labelProvider = { it.label },
            modifier = Modifier.fillMaxWidth(),
        )
        when (draft.days) {
            DaysMode.DAYS -> Row(Modifier.padding(top = 12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { i, label ->
                    val day = i + 1
                    MeruFilledChip(
                        selected = day in draft.weekdays,
                        onClick = { onDraft(draft.copy(weekdays = if (day in draft.weekdays) draft.weekdays - day else draft.weekdays + day)) },
                        label = label,
                        horizontalPadding = 0.dp,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            DaysMode.WEEK, DaysMode.MONTH -> Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                val week = draft.days == DaysMode.WEEK
                MeruStepper(
                    if (week) draft.timesPerWeek else draft.timesPerMonth,
                    { onDraft(if (week) draft.copy(timesPerWeek = it) else draft.copy(timesPerMonth = it)) },
                    range = if (week) 1..7 else 1..28,
                )
                Spacer(Modifier.width(10.dp))
                Text(if (week) "times a week" else "days a month", style = MaterialTheme.typography.titleSmall)
            }
            DaysMode.DAILY -> Unit
        }
        Note(draft.daysNote())
    }

    SectionLabel("Time")
    PanelBox {
        MeruSegmented(
            options = TimeMode.entries,
            selectedOption = draft.time,
            onSelect = { t ->
                onDraft(
                    if (t == TimeMode.MOMENT && draft.momentId == null && draft.afterHabitId == null) {
                        draft.copy(time = t, momentId = moments.firstOrNull()?.id)
                    } else {
                        draft.copy(time = t)
                    },
                )
            },
            labelProvider = { it.label },
            modifier = Modifier.fillMaxWidth(),
        )
        when (draft.time) {
            TimeMode.MOMENT -> {
                val options = moments.map { MomentOption(it.id, null, it.name, clockWords(it.minuteOfDay, is24)) } +
                    others.filter { !it.deleted && it.afterHabitId != it.id }.take(6)
                        .map { MomentOption(null, it.id, "After ${it.title}", "habit") }
                MomentGrid(options, draft, onDraft)
                Note("Moments are things you already do, so the habit has something to follow. Their times come from your routine in Settings.")
            }
            TimeMode.CLOCK -> Row(Modifier.padding(top = 12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SquareButton("−", "5 minutes earlier") { onDraft(draft.copy(clockMinute = Math.floorMod(draft.clockMinute - 5, 24 * 60))) }
                Text(
                    clockWords(draft.clockMinute, is24),
                    style = MeruMono.numeral(32),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(role = Role.Button, onClickLabel = "Pick a time") { pickClock = true },
                )
                SquareButton("+", "5 minutes later") { onDraft(draft.copy(clockMinute = Math.floorMod(draft.clockMinute + 5, 24 * 60))) }
            }
            TimeMode.ANY -> Note("No set time. It waits in All day on Today and never shows as late. Good for counts like water; most habits stick better with a time.")
        }
        val start = remember(draft, moments, others) {
            windowStart(draft.toHabit(HabitEntity(title = draft.title), moments, others), moments, others)
        }
        if (start != null) {
            Hairline(Modifier.padding(top = 14.dp))
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("On plan if started within", style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp), modifier = Modifier.weight(1f))
                MeruSegmented(
                    options = listOf(20, 40, 60),
                    selectedOption = draft.windowMinutes,
                    onSelect = { onDraft(draft.copy(windowMinutes = it)) },
                    labelProvider = { "${it}m" },
                    height = 36.dp,
                    modifier = Modifier.width(150.dp),
                )
            }
            WindowBand(start, draft.windowMinutes, main, tint, is24)
            Note("Start inside the band and the day counts as on plan. Later still counts as done, just not on plan. This is the band you'll see on the habit's page.")
        }
    }

    if (rememberMeruOn()) {
        // Meru on: the New habit sheet's Reminder section becomes How Meru nudges.
        SectionLabel("How Meru nudges")
        val planned = draft.toHabit(HabitEntity(title = draft.title), moments, others)
        if (draft.canPace) {
            // Pacing still shapes the card ("Water 5 of 8, on pace") and when it peeks.
            val paced = draft.reminder == ReminderStyle.PACED
            AppPanel(Modifier.padding(bottom = 12.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .toggleable(value = paced, role = Role.Switch) { onDraft(draft.withReminder(if (it) ReminderStyle.PACED else ReminderStyle.AT)) }
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Pace it through the day", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "The card shows how you’re doing against the pace; Meru peeks only when you’re 2 behind.",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    MeruSwitch(checked = paced, onCheckedChange = null)
                }
            }
        }
        NudgeChoice(draft, onDraft, draft.nudgeMinute(planned, moments, others), is24, Modifier.padding(horizontal = 16.dp))
        if (pickClock) {
            TimeOfDayDialog(
                title = draft.title.ifBlank { "Time" },
                initialMinutes = draft.clockMinute,
                onConfirm = { onDraft(draft.copy(clockMinute = it)); pickClock = false },
                onDismiss = { pickClock = false },
            )
        }
        return
    }
    SectionLabel("Reminder")
    val planned = draft.toHabit(HabitEntity(title = draft.title), moments, others)
    val nudge = draft.nudgeMinute(planned, moments, others)
    val start = windowStart(planned, moments, others)
    val pace = remember(draft.target, draft.tracking) {
        com.chiraglabs.meru.data.calculateDistributedTimes(8 * 60, 20 * 60, draft.target)
    }
    AppPanel {
        ReminderOption(
            ReminderStyle.AT, draft, onDraft,
            "One nudge at ${clockWords(nudge, is24)}",
            "Only if it isn’t started yet. Act on it from the shade: start, snooze or done.",
            divider = false,
        )
        if (draft.canPace) {
            ReminderOption(
                ReminderStyle.PACED, draft, onDraft,
                "Pace it through the day",
                if (draft.isTime) {
                    "${numberWord(pace.size)} short sessions of ${maxOf(1, Math.round(draft.target / pace.size.toFloat()))} min between 8 am and 8 pm. " +
                        "Stops once today’s ${draft.target} min are in."
                } else {
                    "${numberWord(pace.size)} short nudges between 8 am and 8 pm while you’re behind. Stops once all ${draft.target} are in."
                },
                divider = true,
            )
        }
        ReminderOption(ReminderStyle.NONE, draft, onDraft, "No reminder", "It still shows on Today and the calendar.", divider = true)
    }
    if (draft.reminder != ReminderStyle.NONE) {
        NudgePreview(draft, nudge, start, pace, moments, others, is24)
    }

    if (pickClock) {
        TimeOfDayDialog(
            title = draft.title.ifBlank { "Time" },
            initialMinutes = draft.clockMinute,
            onConfirm = { onDraft(draft.copy(clockMinute = it)); pickClock = false },
            onDismiss = { pickClock = false },
        )
    }
}

private data class MomentOption(val momentId: Long?, val habitId: Long?, val label: String, val time: String)

@Composable
private fun MomentGrid(options: List<MomentOption>, draft: HabitDraft, onDraft: (HabitDraft) -> Unit) {
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { o ->
                    val selected = if (o.habitId != null) draft.afterHabitId == o.habitId else draft.afterHabitId == null && draft.momentId == o.momentId
                    val shape = RoundedCornerShape(14.dp)
                    Row(
                        Modifier
                            .weight(1f)
                            .height(44.dp)
                            .then(if (selected) Modifier else Modifier.elevation(Elevation.E1, shape))
                            .clip(shape)
                            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                            .clickable(role = Role.RadioButton) {
                                onDraft(
                                    if (o.habitId != null) {
                                        draft.copy(afterHabitId = o.habitId, momentId = null, beforeMoment = false)
                                    } else {
                                        draft.copy(momentId = o.momentId, afterHabitId = null)
                                    },
                                )
                            }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        // Board: gap 6 px between the name and its time.
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        // Shrinks before it cuts, so "After Meditate" stays readable at a large font.
                        androidx.compose.foundation.text.BasicText(
                            o.label,
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold),
                            color = { fg },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 13.sp),
                            modifier = Modifier.weight(1f),
                        )
                        Text(o.time, style = MeruMono.kicker.copy(fontSize = 11.sp), color = if (selected) fg.copy(alpha = 0.7f) else Roles.ink3)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** The on-plan window as a band over a three-hour axis, with the start dot. */
@Composable
private fun WindowBand(start: Int, minutes: Int, main: Color, tint: Color, is24: Boolean) {
    val axis0 = Math.floorDiv(start - 60, 30) * 30
    val span = 180f
    fun pct(t: Int) = ((t - axis0) / span).coerceIn(0f, 1f)
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val ring = MaterialTheme.colorScheme.surface
    Canvas(Modifier.padding(top = 14.dp).fillMaxWidth().height(26.dp)) {
        val w = size.width
        drawRoundRect(track, Offset(0f, 11.dp.toPx()), Size(w, 4.dp.toPx()), CornerRadius(2.dp.toPx()))
        val l = pct(start) * w
        val r = pct(start + minutes) * w
        drawRoundRect(tint, Offset(l, 4.dp.toPx()), Size(r - l, 18.dp.toPx()), CornerRadius(6.dp.toPx()))
        drawCircle(ring, 8.dp.toPx(), Offset(l, 13.dp.toPx()))
        drawCircle(main, 6.dp.toPx(), Offset(l, 13.dp.toPx()))
    }
    Box(Modifier.fillMaxWidth().height(16.dp)) {
        val style = MeruMono.kicker.copy(fontSize = 10.5.sp, letterSpacing = 0.sp)
        Text(clockWords(axis0, is24), style = style, color = Roles.ink3, modifier = Modifier.align(Alignment.CenterStart))
        Text(clockWords(axis0 + 180, is24), style = style, color = Roles.ink3, modifier = Modifier.align(Alignment.CenterEnd))
        BandLabel(clockWords(start, is24), pct(start), style)
        BandLabel(clockWords(start + minutes, is24), pct(start + minutes), style)
    }
}

@Composable
private fun BoxScope.BandLabel(text: String, fraction: Float, style: androidx.compose.ui.text.TextStyle) {
    Text(
        text,
        style = style,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.align(androidx.compose.ui.BiasAlignment((fraction * 2 - 1).coerceIn(-0.72f, 0.72f), 0f)),
    )
}

@Composable
private fun ReminderOption(
    style: ReminderStyle,
    draft: HabitDraft,
    onDraft: (HabitDraft) -> Unit,
    title: String,
    sub: String,
    divider: Boolean,
) {
    Column {
        if (divider) Hairline()
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.RadioButton) { onDraft(draft.withReminder(style)) }
                .heightIn(min = 56.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Radio(selected = draft.reminder == style)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun reminderValue(d: HabitDraft, initial: HabitEntity?, moments: List<MomentEntity>, others: List<HabitEntity>, is24: Boolean): String = when (d.reminder) {
    ReminderStyle.NONE -> "None"
    ReminderStyle.PACED -> if (d.canPace) "Paced through the day" else "None"
    ReminderStyle.AT -> "At " + clockWords(d.nudgeMinute(d.toHabit(initial ?: HabitEntity(title = d.title), moments, others), moments, others), is24)
}

private fun reminderSub(d: HabitDraft): String? = when (d.reminder) {
    // The board reads "Then paced until all N are in" here, but one nudge never paces; say what it does.
    ReminderStyle.AT -> "Only if it isn’t done yet"
    ReminderStyle.PACED -> if (d.isTime) "Until today’s ${d.target} min are in" else "Until all ${d.target} are in"
    ReminderStyle.NONE -> "It still shows on Today and the calendar"
}

@Composable
private fun SquareButton(text: String, label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(15.dp)
    Box(
        Modifier
            .size(44.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .settled(shape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.titleLarge)
    }
}

// ── Starters (decision 2: HabitTemplates in a plain list) ───────────────

@Composable
private fun StartersPage(onPick: (HabitTemplate) -> Unit) {
    Note("Pick one to fill the line. You can change any of it before creating.", Modifier.padding(horizontal = 22.dp))
    HabitTemplates.all.groupBy { it.category }.forEach { (category, list) ->
        SectionLabel(category)
        AppPanel {
            list.forEachIndexed { i, t ->
                val amount = when (t.trackingMode) {
                    TrackingMode.MINUTES -> "${t.target.toInt()} min"
                    TrackingMode.COUNT -> "${t.target.toInt()} ${t.unit}"
                    TrackingMode.DONE -> if (t.steps.isNotEmpty()) "${t.steps.size} steps" else "Check off"
                }
                Column {
                    if (i > 0) Hairline()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) { onPick(t) }
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HabitIcon(t.icon, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(12.dp))
                        Text(t.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text(amount, style = MeruMono.kicker.copy(fontSize = 12.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

// ── Small parts ──────────────────────────────────────────────────────────

/** A white e1 panel with 12 dp padding, for controls rather than rows. */
@Composable
private fun PanelBox(padding: androidx.compose.ui.unit.Dp = 12.dp, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(padding),
        content = content,
    )
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(top = 10.dp, start = 2.dp, end = 2.dp),
    )
}

@Composable
private fun SwitchRow(title: String, sub: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Switch) { onChange(!checked) }
            .heightIn(min = 56.dp)
            .padding(start = 16.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold))
            Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        MeruSwitch(checked = checked, onCheckedChange = if (enabled) onChange else null)
    }
}

@Composable
private fun SwitchLine(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) { onChange(!checked) }
            .padding(top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp))
            Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        MeruSwitch(checked = checked, onCheckedChange = onChange)
    }
}

/** Section label with a quiet mono note on the right: "SCHEDULE · TAP TO CHANGE". */
@Composable
private fun SectionLabelAside(text: String, aside: String) {
    Row(
        Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 24.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            text.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        Text(aside, style = MeruMono.kicker.copy(fontSize = 11.sp, letterSpacing = 0.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * New habit's schedule rows (NewHabit1): the label left in 14.5 bold; the
 * value right-aligned in 13.5 bold ink with its small line under it.
 */
@Composable
private fun SummaryRow(label: String, value: String, sub: String?, divider: Boolean = true, onClick: () -> Unit) {
    Column {
        if (divider) Hairline()
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(start = 16.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text(
                    value,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                )
                if (sub != null) {
                    Text(
                        sub,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Roles.ink3, modifier = Modifier.size(16.dp))
        }
    }
}

/** The habit's hue as the boards draw it: a 44 dp tint disc around a 22 dp dot. */
@Composable
internal fun HueDisc(main: Color, tint: Color, size: androidx.compose.ui.unit.Dp = 44.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(tint), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size / 2).clip(CircleShape).background(main))
    }
}

private fun numberWord(n: Int): String =
    listOf("No", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten", "Eleven", "Twelve").getOrElse(n) { "$n" }

/**
 * What the nudge will look like in the shade (NewHabit2): a settled card
 * with the time, the line, and the actions it offers.
 */
@Composable
private fun NudgePreview(
    draft: HabitDraft,
    nudge: Int,
    start: Int?,
    pace: List<Int>,
    moments: List<MomentEntity>,
    others: List<HabitEntity>,
    is24: Boolean,
) {
    val paced = draft.reminder == ReminderStyle.PACED && draft.canPace
    val name = draft.title.ifBlank { "This habit" }
    // The shade's own words (NotifWords), so this preview is the real card.
    val anchor: com.chiraglabs.meru.notifications.Anchor? = when (draft.planKind) {
        PlanKind.MOMENT -> moments.firstOrNull { it.id == draft.momentId }?.name?.let {
            if (draft.beforeMoment) com.chiraglabs.meru.notifications.Anchor.Before(it) else com.chiraglabs.meru.notifications.Anchor.After(it)
        }
        PlanKind.AFTER_HABIT -> others.firstOrNull { it.id == draft.afterHabitId }?.title?.let { com.chiraglabs.meru.notifications.Anchor.After(it) }
        else -> null
    }
    val share = maxOf(1, Math.round(draft.target / pace.size.toFloat()))
    val end = start?.let { it + draft.windowMinutes }
    val time = if (paced) clockWords(pace.first(), is24) else clockWords(nudge, is24)
    val words = com.chiraglabs.meru.notifications.NotifWords
    val card = when {
        paced && draft.isTime -> words.pacedTime(name, share, 0.0, draft.target.toDouble())
        paced -> words.countCard(name, 0.0, draft.target.toDouble(), share, pace.first(), 0.0, null, false, is24)
        draft.isTime -> words.timeNudge(name, anchor, draft.target, end, is24)
        draft.isCount -> words.countCard(name, 0.0, draft.target.toDouble(), null, null, 0.0, end, false, is24)
        else -> words.checkNudge(name, anchor, draft.why, end, is24)
    }
    val title = card.title
    val body = card.body
    val unitWord = draft.unit.trim().let { u -> if (u.isEmpty() || u == "times") "" else " " + (singularUnit(u) ?: u) }
    val actions = when {
        draft.isTime -> listOfNotNull("Start ${if (paced) share else draft.target}m", if (paced) null else "In 15 min", "Log ${if (paced) share else draft.target}m")
        draft.isCount -> listOfNotNull("+1$unitWord", if (draft.target >= 2) "+2" else null, if (paced) null else "In 15 min")
        else -> listOf("Done", "In 15 min")
    }
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 10.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(settledColor)
            .settled(shape)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(16.dp).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.onSurface))
            Spacer(Modifier.width(6.dp))
            Text("Meru · $time", style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, letterSpacing = 0.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold), modifier = Modifier.padding(top = 6.dp))
        Text(body, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            val style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
            val tone = com.chiraglabs.meru.ui.theme.InkSaffron.SaffronText.let { if (MaterialTheme.colorScheme.background.luminance() < 0.2f) com.chiraglabs.meru.ui.theme.InkSaffron.SaffronLight else it }
            actions.forEach { Text(it, style = style, color = tone) }
        }
    }
}
