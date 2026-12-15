package com.chiraglabs.meru.share

import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.MainActivity
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.components.MeruSegmented
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.tasks.Chip
import com.chiraglabs.meru.ui.tasks.ChipGrid
import com.chiraglabs.meru.ui.tasks.TaskDraft
import com.chiraglabs.meru.ui.tasks.TaskIcons
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.HabitAccentPalette
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.MeruThemeFromSettings
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/**
 * Share to Meru (boards ShareSheet + ShareCapture). A see-through screen
 * over the app you shared from: the ADD TO MERU sheet, then a 5 s done
 * state with Undo, then you're back where you were.
 */
class ShareActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as MeruApp
        val shared = ShareText.read(
            subject = intent?.getStringExtra(Intent.EXTRA_SUBJECT) ?: intent?.getStringExtra(Intent.EXTRA_TITLE),
            text = intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(),
        )
        val shortcut = intent?.getStringExtra(androidx.core.content.pm.ShortcutManagerCompat.EXTRA_SHORTCUT_ID)
        setContent {
            MeruThemeFromSettings(app.settings) {
                CaptureScreen(
                    shared = shared,
                    shortcut = shortcut,
                    onFinish = { finish() },
                    onOpen = { intent -> startActivity(intent); finish() },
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

private enum class Mode(val label: String) { TASK("Task"), PRACTICE("For a practice") }

/** What the done state needs, including how to take it back. */
private data class Added(val title: String, val line: String, val undo: suspend () -> Unit, val open: Intent)

@Composable
private fun CaptureScreen(shared: Shared, shortcut: String?, onFinish: () -> Unit, onOpen: (Intent) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val app = ctx.applicationContext as MeruApp
    val repo = app.repository
    val scope = rememberCoroutineScope()
    val is24 = DateFormat.is24HourFormat(ctx)

    val habits by repo.habits.collectAsStateWithLifecycle(initialValue = null)
    val moments by repo.moments.collectAsStateWithLifecycle(initialValue = emptyList<MomentEntity>())
    var recent by remember { mutableStateOf<List<Long>>(emptyList()) }
    LaunchedEffect(Unit) { recent = repo.recentlySavedForHabitIds() }
    val practices = remember(habits, recent) { SharePractices.ordered(habits.orEmpty(), recent) }

    val fromShortcut = ShareShortcuts.habitIdOf(shortcut)
    var mode by remember { mutableStateOf(if (fromShortcut != null) Mode.PRACTICE else Mode.TASK) }
    var title by remember {
        mutableStateOf(TextFieldValue(shared.title, selection = if (shared.titleIsGuess) TextRange(0, shared.title.length) else TextRange(shared.title.length)))
    }
    var link by remember { mutableStateOf(shared.url) }
    var whenChoice by remember { mutableStateOf(ShareWhen.TONIGHT) }
    var practiceId by remember { mutableStateOf(fromShortcut) }
    var showAll by remember { mutableStateOf(false) }
    var added by remember { mutableStateOf<Added?>(null) }

    val practice = practices.firstOrNull { it.id == practiceId } ?: practices.firstOrNull()
    if (habits != null && practices.isEmpty() && mode == Mode.PRACTICE) mode = Mode.TASK

    MeruSheet(onDismissRequest = onFinish) {
        val done = added
        if (done == null) {
            Editing(
                title = title,
                onTitle = { title = it },
                link = link,
                onRemoveLink = { link = null },
                canSaveForPractice = practices.isNotEmpty(),
                mode = mode,
                onMode = { mode = it },
                whenChoice = whenChoice,
                onWhen = { whenChoice = it },
                whenLine = ShareWhens.line(whenChoice, moments, LocalDateTime.now(), is24),
                practices = if (showAll) practices else practices.take(SharePractices.SHOWN),
                hasMore = !showAll && practices.size > SharePractices.SHOWN,
                onMore = { showAll = true },
                practice = practice,
                onPractice = { practiceId = it.id },
                onClose = onFinish,
                onAdd = {
                    val name = title.text.trim().ifEmpty { link?.let(ShareText::siteAndPath).orEmpty() }
                    if (name.isEmpty()) return@Editing
                    scope.launch {
                        added = if (mode == Mode.TASK) {
                            val due = ShareWhens.due(whenChoice, moments, LocalDateTime.now())
                            val task = TaskDraft(title = name, notes = link.orEmpty(), day = due.day, minute = due.minute).toTask(null)
                            val id = repo.saveTask(task)
                            ShareShortcuts.reportUsed(ctx, null)
                            Added(
                                title = "Added to Tasks",
                                line = "${ShareWhens.short(whenChoice)} · $name",
                                undo = { repo.deleteTask(id) },
                                open = Intent(ctx, MainActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                    .putExtra(MainActivity.EXTRA_OPEN_TAB, "tasks"),
                            )
                        } else {
                            val h = practice ?: return@launch
                            val id = repo.saveLink(h.id, name, link.orEmpty())
                            ShareShortcuts.refresh(ctx)
                            ShareShortcuts.reportUsed(ctx, h.id)
                            Added(
                                title = "Saved for ${h.title}",
                                line = SharePractices.doneLine(h),
                                undo = { repo.deleteSavedLink(id); ShareShortcuts.refresh(ctx) },
                                open = Intent(ctx, MainActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                    .putExtra(MainActivity.EXTRA_HABIT_ID, h.id)
                                    .putExtra(MainActivity.EXTRA_HABIT_TITLE, h.title)
                                    .putExtra(MainActivity.EXTRA_HABIT_ICON, h.icon),
                            )
                        }
                    }
                },
            )
        } else {
            Done(
                added = done,
                onUndo = { scope.launch { done.undo(); added = null } },
                onOpen = { onOpen(done.open) },
                onTimeout = onFinish,
            )
        }
    }
}

@Composable
private fun ColumnScope.Editing(
    title: TextFieldValue,
    onTitle: (TextFieldValue) -> Unit,
    link: String?,
    onRemoveLink: () -> Unit,
    canSaveForPractice: Boolean,
    mode: Mode,
    onMode: (Mode) -> Unit,
    whenChoice: ShareWhen,
    onWhen: (ShareWhen) -> Unit,
    whenLine: String,
    practices: List<HabitEntity>,
    hasMore: Boolean,
    onMore: () -> Unit,
    practice: HabitEntity?,
    onPractice: (HabitEntity) -> Unit,
    onClose: () -> Unit,
    onAdd: () -> Unit,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 20.dp)) {
        Row(Modifier.fillMaxWidth().height(44.dp).padding(top = 0.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("ADD TO MERU", style = MeruMono.kicker, color = ink2, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose, modifier = Modifier.size(44.dp).padding(start = 0.dp)) {
                Icon(TaskIcons.Close, contentDescription = "Cancel", tint = ink, modifier = Modifier.size(20.dp))
            }
        }
        val fieldShape = RoundedCornerShape(14.dp)
        BasicTextField(
            value = title,
            onValueChange = onTitle,
            singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = ink),
            cursorBrush = SolidColor(ink),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier
                .padding(top = 4.dp)
                .fillMaxWidth()
                .height(52.dp)
                .elevation(Elevation.E2, fieldShape)
                .clip(fieldShape)
                .background(MaterialTheme.colorScheme.surface)
                .semantics { this.contentDescription = "Title" },
            decorationBox = { inner ->
                Box(Modifier.fillMaxHeight().padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                    if (title.text.isEmpty()) Text("Name it", style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.ExtraBold), color = com.chiraglabs.meru.ui.theme.Roles.ink3)
                    inner()
                }
            },
        )
        if (link != null) {
            Row(
                Modifier.padding(top = 8.dp).height(32.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(TaskIcons.Link, contentDescription = null, tint = ink2, modifier = Modifier.size(14.dp))
                Text(
                    ShareText.siteAndPath(link),
                    style = MeruMono.kicker.copy(fontSize = 11.5.sp),
                    color = ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                IconButton(onClick = onRemoveLink, modifier = Modifier.size(32.dp)) {
                    Icon(TaskIcons.Close, contentDescription = "Remove the link", tint = ink2, modifier = Modifier.size(14.dp))
                }
            }
        }

        if (canSaveForPractice) {
            Label("SAVE AS")
            MeruSegmented(
                options = Mode.entries.toList(),
                selectedOption = mode,
                onSelect = onMode,
                height = 44.dp,
                labelProvider = { it.label },
                modifier = Modifier.padding(top = 8.dp).fillMaxWidth(),
            )
        }

        if (mode == Mode.TASK) {
            Label("WHEN")
            Box(Modifier.padding(top = 8.dp)) {
                ChipGrid(ShareWhen.entries.toList(), columns = 3) { w ->
                    Chip(w.label, selected = w == whenChoice, role = Role.RadioButton, modifier = Modifier.weight(1f), side = 6.dp) { onWhen(w) }
                }
            }
            Note(whenLine)
        } else if (practice != null) {
            Label("WHICH PRACTICE")
            Box(Modifier.padding(top = 8.dp)) {
                ChipGrid(practices.map { it as Any } + if (hasMore) listOf<Any>(MORE) else emptyList(), columns = SharePractices.columns(practices, roomDp = androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp / it.fontScale })) { item ->
                    if (item is HabitEntity) {
                        PracticeChip(item, selected = item.id == practice.id, modifier = Modifier.weight(1f)) { onPractice(item) }
                    } else {
                        // Same height as the practice chips beside it, so the row stays in line.
                        Box(
                            Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = onMore),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("More", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Note(SharePractices.note(practice))
        }

        PrimaryButton(
            text = if (mode == Mode.TASK) "Add task" else "Save for ${practice?.title.orEmpty()}",
            onClick = onAdd,
            enabled = title.text.isNotBlank() || link != null,
            modifier = Modifier.padding(top = 20.dp).fillMaxWidth(),
        )
    }
}

private object MORE

@Composable
private fun Label(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp),
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 18.dp),
    )
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 10.dp, start = 2.dp, end = 2.dp),
    )
}

/** A practice in its hue: a ringed dot, white and lifted when picked (board ShareCapture). */
@Composable
private fun PracticeChip(habit: HabitEntity, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val hue = HabitAccentPalette.resolve(habit.colorKey, habit.id, isDarkScheme)
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier
            .height(40.dp)
            .then(if (selected) Modifier.elevation(Elevation.E1, shape) else Modifier)
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.surface else Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(start = 6.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(hue.container), contentAlignment = Alignment.Center) {
            Box(Modifier.size(14.dp).clip(CircleShape).background(hue.main))
        }
        Text(
            habit.title,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Added: a 5 s bar runs down, Undo or Open Meru, then it closes itself. */
@Composable
private fun Done(added: Added, onUndo: () -> Unit, onOpen: () -> Unit, onTimeout: () -> Unit) {
    val left = remember(added) { Animatable(1f) }
    LaunchedEffect(added) {
        left.animateTo(0f, tween(UNDO_MILLIS, easing = LinearEasing))
        delay(80)
        onTimeout()
    }
    val ink = MaterialTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 20.dp)) {
        Box(Modifier.fillMaxWidth().height(3.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            Box(Modifier.fillMaxWidth(left.value).height(3.dp).background(com.chiraglabs.meru.ui.theme.InkSaffron.SaffronDeep))
        }
        Row(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp).semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiaryContainer), contentAlignment = Alignment.Center) {
                Icon(TaskIcons.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(added.title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.ExtraBold), color = ink)
                Text(
                    added.line,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val shape = RoundedCornerShape(16.dp)
            Box(
                Modifier.weight(1f).height(48.dp).elevation(Elevation.E1, shape).clip(shape).background(MaterialTheme.colorScheme.surface)
                    .clickable(role = Role.Button, onClick = onUndo),
                contentAlignment = Alignment.Center,
            ) { Text("Undo", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold), color = ink) }
            Box(
                Modifier.weight(1f).height(48.dp).clip(shape).background(MaterialTheme.colorScheme.primary)
                    .clickable(role = Role.Button, onClick = onOpen),
                contentAlignment = Alignment.Center,
            ) { Text("Open Meru", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onPrimary) }
        }
        Text(
            "Closing in a moment. You’re back where you were.",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

private const val UNDO_MILLIS = 5_000
