package com.chiraglabs.meru.ui.meru

import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.chiraglabs.meru.meru.MeruQuick
import com.chiraglabs.meru.meru.QuickPick
import java.time.LocalDateTime
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chiraglabs.meru.meru.MeruAction
import com.chiraglabs.meru.meru.MeruButton
import com.chiraglabs.meru.meru.TaskGroup
import com.chiraglabs.meru.meru.TaskLine
import com.chiraglabs.meru.meru.TasksFrame
import com.chiraglabs.meru.ui.meru.glass.GlassKind
import com.chiraglabs.meru.ui.meru.glass.GlassLens
import com.chiraglabs.meru.ui.meru.glass.GlassPiece

/*
 * 5 Nov, Tasks in Meru (canvas "Meru in the app's theme", Prototype board): the
 * card's second page. Header piece with the add field, the list piece (scrolls,
 * fades at the foot), the footer capsules and the snackbar. CSS px are dp.
 */

/**
 * The Tasks page. [rev] changes whenever [ui] changes, so it redraws. [tuck] is
 * the habits card's footer button (Tuck away for 1 hour, or Wake now).
 */
@Composable
fun TasksPageView(
    frame: TasksFrame,
    ui: CardUi,
    rev: Int,
    dark: Boolean,
    tuck: MeruButton,
    act: (CardAct) -> Unit,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 576.dp,
    width: Dp = 358.dp,
    snack: (@Composable () -> Unit)? = null,
) {
    val k = textScale()
    @Suppress("UNUSED_EXPRESSION") rev
    val kind = if (dark) GlassKind.SKY_DARK else GlassKind.SKY_LIGHT
    val ink = remember(kind) { CardInk(kind) }
    val sections = ui.tasksWithJustDone(frame)
    // Prototype `.tm`: 44 wide; a 12-hour phone's "6:00 pm" needs more.
    val timeColumn = (if (frame.is24) 44.dp else 58.dp) * k
    androidx.compose.runtime.CompositionLocalProvider(LocalCardInk provides ink) {
        Column(
            modifier.width(width).heightIn(max = maxHeight).semantics { contentDescription = "Tasks, from Meru" },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassPiece(kind, 32.dp, GlassLens.Card, Modifier.fillMaxWidth()) {
                Column {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(frame.title, style = cardText(19f, 24f, FontWeight.ExtraBold, ink.ink, manrope(), k), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                            Text(frame.stamp, style = cardText(11.5f, 15f, FontWeight.SemiBold, ink.ink2, mono(), k), maxLines = 1, softWrap = false)
                        }
                        CloseButton(k) { act(CardAct.Close) }
                    }
                    QuickAdd(ui, frame.is24, k, act)
                }
            }
            // Focused, the list and the footer step aside for the chips (and the keyboard).
            val focused = ui.addFocused
            if (focused) snack?.invoke()
            if (!focused && (sections.isNotEmpty() || frame.finishedWords.isNotEmpty())) {
                GlassPiece(kind, 32.dp, GlassLens.Card, Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    ScrollList(ui.taskScroll, Modifier) {
                        Column(Modifier.padding(bottom = 8.dp)) {
                            sections.forEach { g -> Group(g, ui, timeColumn, k, act) }
                            if (frame.finishedWords.isNotEmpty()) Finished(frame.finishedWords, k)
                        }
                    }
                }
            }
            if (!focused) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Capsule(tuck.label, k, Modifier.weight(1f), null) { act(CardAct.Button(tuck, "")) }
                    Capsule("Open the app", k, Modifier.weight(1f), null) { act(CardAct.OpenApp("tasks")) }
                }
                snack?.invoke()
            }
        }
    }
}

/**
 * `.add` and `.opts`: the quick-add field, a Settled well with the ink add button
 * (off while empty, "+ Add" while focused). Focused, it rings in ink and shows
 * what was read (Keep as text), the day chips with Remind and High, and
 * "Notes, checklist and more in Meru" · Done. Enter or Add saves and stays.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickAdd(ui: CardUi, is24: Boolean, k: Float, act: (CardAct) -> Unit) {
    val ink = LocalCardInk.current
    val q = ui.quick
    val focused = ui.addFocused
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    // Done, Back or a swipe to Habits let go of the field: the keyboard goes too.
    LaunchedEffect(focused) { if (!focused) { focusManager.clearFocus(); keyboard?.hide() } }
    // Back closes the keyboard first (the keyboard takes it): the chips go with it.
    val imeUp = WindowInsets.isImeVisible
    val wasUp = remember { booleanArrayOf(false) }
    LaunchedEffect(imeUp) {
        if (wasUp[0] && !imeUp && ui.addFocused) act(CardAct.AddFocus(false))
        wasUp[0] = imeUp
    }
    val shape = RoundedCornerShape(26.dp)
    val textStyle = cardText(14.5f, null, FontWeight.SemiBold, ink.ink, manrope(), k)
    Row(
        Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 14.dp).fillMaxWidth().height(52.dp)
            .clip(shape).background(ink.open)
            .then(if (focused) Modifier.border(2.dp, ink.ink, shape) else Modifier)
            .padding(start = 18.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicTextField(
            value = q.text,
            onValueChange = { act(CardAct.Quick(q.copy(text = it.replace("\n", " "), keep = false))) },
            singleLine = true,
            textStyle = textStyle,
            cursorBrush = SolidColor(ink.ink),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { act(CardAct.AddSave) }),
            modifier = Modifier.weight(1f).height(44.dp).focusRequester(focus)
                .onFocusChanged { if (it.isFocused && !ui.addFocused) act(CardAct.AddFocus(true)) }
                .semantics { contentDescription = "Add a task" },
            decorationBox = { field ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                    if (q.text.isEmpty()) Text("Add a task", style = textStyle.copy(color = ink.ink3), maxLines = 1)
                    field()
                }
            },
        )
        val on = q.hasText
        Row(
            Modifier.height(40.dp).widthIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).background(if (on) ink.priBack else ink.fill)
                .clickable(role = Role.Button, onClickLabel = null) { if (!focused) focus.requestFocus() else act(CardAct.AddSave) }
                .semantics { contentDescription = "Add task" }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            val c = if (on) ink.priInk else ink.ink3
            Canvas(Modifier.size(15.dp)) { drawBoardIcon(Icons.Plus, 15f, stroke = 3f, color = c) }
            if (focused) Text("Add", style = cardText(13.5f, null, FontWeight.ExtraBold, c, manrope(), k), maxLines = 1, modifier = Modifier.clearAndSetSemantics { })
        }
    }
    if (!focused) return
    val now = remember(q) { LocalDateTime.now() }
    val draft = remember(q, now) { q.draft(now) }
    val read = remember(q, now) { q.read(now) }
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (read != null) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(ink.open).padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Canvas(Modifier.size(16.dp)) { drawBoardIcon(Icons.Calendar, 16f, stroke = 2.2f, color = ink.now) }
                Text(
                    buildAnnotatedString {
                        append("Read “")
                        withStyle(SpanStyle(color = ink.now, fontWeight = FontWeight.ExtraBold)) { append(read.phrase) }
                        append("” as ")
                        withStyle(SpanStyle(color = ink.ink, fontWeight = FontWeight.ExtraBold)) { append(MeruQuick.whenWords(draft, now.toLocalDate(), is24)) }
                    },
                    style = cardText(13f, 17f, FontWeight.Bold, ink.ink2, manrope(), k),
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier.height(32.dp).clip(RoundedCornerShape(10.dp)).background(ink.fill)
                        .clickable(role = Role.Button) { act(CardAct.Quick(q.copy(keep = true))) }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Keep as text", style = cardText(12f, null, FontWeight.ExtraBold, ink.ink, manrope(), k), maxLines = 1)
                }
            }
        }
        val lit = remember(q, now) { q.litDay(now) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            QuickPick.entries.forEach { p ->
                QuickChip(p.words, null, lit == p, Role.RadioButton, k) { act(CardAct.Quick(q.tap(p))) }
            }
            QuickChip("Remind", Icons.Bell, q.remindOn(now), Role.Switch, k) { act(CardAct.Quick(q.tapRemind(now))) }
            QuickChip("High", Icons.Flag, q.high, Role.Switch, k) { act(CardAct.Quick(q.copy(high = !q.high))) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            MoreButton("Notes, checklist and more in the app", ink.ink2, k, Modifier.weight(1f, fill = false)) { act(CardAct.AddMore) }
            MoreButton("Done", ink.ink, k, Modifier) { act(CardAct.AddFocus(false)) }
        }
    }
}

/** `.chp` in Quick add, `.sel` in ink when on; Remind and High carry their icon. */
@Composable
private fun QuickChip(words: String, icon: androidx.compose.ui.graphics.Path?, on: Boolean, role: Role, k: Float, onClick: () -> Unit) {
    val ink = LocalCardInk.current
    val c = if (on) ink.priInk else ink.ink
    Row(
        Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(if (on) ink.priBack else ink.fill)
            .selectable(selected = on, role = role, onClick = onClick)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Canvas(Modifier.size(14.dp)) { drawBoardIcon(icon, 14f, stroke = 2.2f, color = c) }
        Text(words, style = cardText(13f, null, FontWeight.ExtraBold, c, manrope(), k), maxLines = 1)
    }
}

/** `.more`: a plain 40 tall word button. */
@Composable
private fun MoreButton(words: String, color: Color, k: Float, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.defaultMinSize(minHeight = 44.dp).clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(words, style = cardText(13f, null, FontWeight.ExtraBold, color, manrope(), k), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** `.sh` and its rows. Due now's head is in saffron. */
@Composable
private fun Group(g: TaskGroup, ui: CardUi, timeColumn: Dp, k: Float, act: (CardAct) -> Unit) {
    val ink = LocalCardInk.current
    Text(
        g.title.uppercase(),
        style = cardText(11f, 15f, FontWeight.ExtraBold, if (g.now) ink.now else ink.section, manrope(), k, letter = .7f),
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 2.dp).semantics { heading() },
    )
    g.rows.forEach { TaskRow(it, ui, timeColumn, k, act) }
}

/** `.rw`: the square, the time, the name (and HIGH); open, `.on` with Done, Tomorrow and Open in Meru. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskRow(t: TaskLine, ui: CardUi, timeColumn: Dp, k: Float, act: (CardAct) -> Unit) {
    val ink = LocalCardInk.current
    val open = ui.taskOpenRow == t.key
    val tick = if (t.done) MeruButton("Not done", MeruAction.TASK_NOT_DONE, t.key) else MeruButton("Done", MeruAction.TASK_DONE, t.key)
    // `.rw.new`: the task just added flashes the wash once (1.6 s, ease-out), when its row first shows.
    val fresh = ui.freshTask == t.key
    val wash = remember(t.key) { Animatable(if (fresh) 1f else 0f) }
    LaunchedEffect(fresh) {
        if (!fresh) return@LaunchedEffect
        wash.snapTo(1f)
        wash.animateTo(0f, tween(1600, easing = CubicBezierEasing(0f, 0f, .58f, 1f)))
        if (ui.freshTask == t.key) ui.freshTask = null
    }
    val flash = Color(ink.colors.flash)
    Column(if (open) Modifier.padding(horizontal = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ink.open) else Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().drawBehind { if (wash.value > 0f) drawRect(flash.copy(alpha = flash.alpha * wash.value)) }
                .defaultMinSize(minHeight = 48.dp).padding(start = 8.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { act(CardAct.Task(tick, t.name)) }
                    .semantics { contentDescription = (if (t.done) "Mark not done: " else "Mark done: ") + t.name },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(18.dp)) {
                    val ring = 2.dp.toPx()
                    val r = 5.dp.toPx()
                    if (t.done) {
                        drawRoundRect(ink.ink, cornerRadius = CornerRadius(r))
                        drawBoardIcon(Icons.Check, 12f, stroke = 3.4f, color = ink.onFill)
                    } else {
                        drawRoundRect(
                            if (t.overdue) Color(ink.overdue) else ink.ink, Offset(ring / 2, ring / 2), Size(size.width - ring, size.height - ring),
                            CornerRadius(r - ring / 2), style = Stroke(ring),
                        )
                    }
                }
            }
            Text(t.time, style = cardText(11.5f, null, FontWeight.SemiBold, ink.ink2, mono(), k), maxLines = 1, softWrap = false, modifier = Modifier.width(timeColumn).clearAndSetSemantics {})
            Row(
                Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    .clickable(role = Role.Button, onClickLabel = if (open) "hide choices" else "show choices") { act(CardAct.ToggleTask(t.key)) }
                    // TalkBack reads the row as one: "Pay rent, 9 am", "Low task, overdue, Thu".
                    .clearAndSetSemantics { contentDescription = taskWords(t) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    buildAnnotatedString {
                        append(t.name)
                        if (t.note.isNotEmpty()) withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = if (t.done) ink.ink3 else ink.ink2)) { append(" ${t.note}") }
                    },
                    style = cardText(13.5f, null, FontWeight.Bold, if (t.done) ink.ink3 else ink.ink, manrope(), k)
                        .let { if (t.done) it.copy(textDecoration = TextDecoration.LineThrough) else it },
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                if (t.high) Text("HIGH", style = cardText(10.5f, null, FontWeight.ExtraBold, Color(ink.overdue), manrope(), k, letter = .4f), maxLines = 1)
            }
        }
        if (open) {
            FlowRow(
                Modifier.padding(start = 52.dp, end = 12.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TaskChip(if (t.done) "Not done" else "Done", k) { act(CardAct.Task(tick, t.name)) }
                TaskChip("Tomorrow", k) { act(CardAct.Task(MeruButton("Tomorrow", MeruAction.TASK_TOMORROW, t.key), t.name)) }
                TaskChip("Open in the app", k) { act(CardAct.OpenApp(t.key)) }
            }
        }
    }
}

/** `.chp`: 40 tall, Sunken. */
@Composable
private fun TaskChip(words: String, k: Float, onClick: () -> Unit) {
    val ink = LocalCardInk.current
    Box(
        Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(ink.fill).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(words, style = cardText(13f, null, FontWeight.ExtraBold, ink.ink, manrope(), k), maxLines = 1)
    }
}

/** `.fin`: Finished today, one line under a hairline. */
@Composable
private fun Finished(words: String, k: Float) {
    val ink = LocalCardInk.current
    Row(
        Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp).fillMaxWidth()
            .drawBehind { drawLine(ink.line, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
            .defaultMinSize(minHeight = 44.dp).padding(horizontal = 8.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("FINISHED TODAY", style = cardText(11f, null, FontWeight.ExtraBold, ink.section, manrope(), k, letter = .7f), maxLines = 1)
        Text(words, style = cardText(12.5f, null, FontWeight.Normal, ink.ink2, manrope(), k), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

/** A task row for TalkBack: name, note, when, and High or done. */
internal fun taskWords(t: TaskLine): String = listOfNotNull(
    t.name,
    t.note.takeIf { it.isNotEmpty() },
    if (t.overdue) "overdue" else null,
    t.time.takeIf { it.isNotEmpty() },
    if (t.high) "high priority" else null,
    if (t.done) "done" else null,
).joinToString(", ")
