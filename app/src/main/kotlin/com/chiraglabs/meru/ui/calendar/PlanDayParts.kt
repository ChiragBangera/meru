package com.chiraglabs.meru.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.clockRange
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.plan.PlanBar
import com.chiraglabs.meru.plan.PlanLine
import com.chiraglabs.meru.plan.What
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.habitAccent

/** What the planning page is made of (canvas "Meru plan a day"). Dashed means suggested, hatched means kept free. */

private const val EDGE = 1.5f

/** A dashed edge: not saved yet. */
internal fun DrawScope.dashedBox(color: Color, radius: Dp, at: Offset = Offset.Zero, box: Size = size, width: Dp = EDGE.dp) {
    val w = width.toPx()
    drawRoundRect(
        color, at + Offset(w / 2, w / 2), Size(box.width - w, box.height - w), CornerRadius(radius.toPx() - w / 2),
        Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
    )
}

/** Thin slanted lines: time kept free. */
internal fun DrawScope.hatch(color: Color, at: Offset = Offset.Zero, box: Size = size) = clipRect(at.x, at.y, at.x + box.width, at.y + box.height) {
    val gap = 7.dp.toPx()
    var x = at.x - box.height
    while (x < at.x + box.width) {
        drawLine(color, Offset(x, at.y + box.height), Offset(x + box.height, at.y), 2.dp.toPx(), StrokeCap.Butt)
        x += gap
    }
}

/** A filled dot for a habit, a square for a task; dashed while it's a suggestion. */
@Composable
internal fun PlanMark(habit: HabitEntity?, draft: Boolean = false, size: Dp = 12.dp) {
    val color = habit?.let { habitAccent(it).main } ?: MaterialTheme.colorScheme.onSurfaceVariant
    Box(Modifier.size(size).drawBehind {
        val w = 2.dp.toPx()
        val dash = if (draft) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 2.6.dp.toPx())) else null
        val r = this.size.minDimension / 2 - w / 2
        when {
            habit != null && !draft -> drawCircle(color)
            habit != null -> drawCircle(color, r, style = Stroke(w, pathEffect = dash))
            else -> drawRoundRect(color, Offset(w / 2, w / 2), Size(this.size.width - w, this.size.height - w), CornerRadius(2.dp.toPx()), Stroke(w, pathEffect = dash))
        }
    })
}

/** The day as a bar: hatched is kept free, dark is a meeting, dashed is the draft. */
@Composable
internal fun DayBar(bar: PlanBar, lines: List<PlanLine>, habits: Map<Long, HabitEntity>, is24: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val missed = CalColors.missed
    val ink2 = scheme.onSurfaceVariant
    val paper = scheme.background
    val span = (bar.to - bar.from).toFloat()
    val hues = lines.filter { it is PlanLine.There || it is PlanLine.Draft }.associate { l -> l.key to habits[l.habitId]?.let { habitAccent(it).main } }
    val meetings = lines.count { it is PlanLine.Event && it.busy }
    val drafts = lines.count { it is PlanLine.Draft }
    val words = "The day from ${clockWords(bar.from, is24)} to ${clockWords(bar.to, is24)}, " +
        listOfNotNull(
            lines.count { it is PlanLine.There }.let { if (it == 0) null else if (it == 1) "1 thing with a time" else "$it things with a time" },
            if (meetings == 0) null else if (meetings == 1) "1 event" else "$meetings events",
            if (drafts == 0) null else if (drafts == 1) "1 suggestion" else "$drafts suggestions",
        ).joinToString(", ").ifEmpty { "nothing in it" }
    Column(modifier) {
        Box(
            Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).background(CalColors.sunken).semantics { contentDescription = words }.drawBehind {
                fun x(minute: Int) = (minute.coerceIn(bar.from, bar.to) - bar.from) / span * size.width
                for (l in lines.sortedBy { if (it is PlanLine.Kept) 0 else if (it is PlanLine.Draft) 2 else 1 }) {
                    if (l is PlanLine.Event && !l.busy) continue
                    val at = Offset(x(l.from), 0f)
                    val box = Size((x(l.to) - at.x).coerceAtLeast(3.dp.toPx()), size.height)
                    if (l.to <= bar.from || l.from >= bar.to) continue
                    when (l) {
                        is PlanLine.Kept -> hatch(missed, at, box)
                        is PlanLine.Event -> drawRect(ink2, at, box)
                        is PlanLine.There -> drawRect(hues[l.key] ?: missed, at, box)
                        is PlanLine.Draft -> {
                            drawRoundRect(paper, at, box, CornerRadius(4.dp.toPx()))
                            dashedBox(hues[l.key] ?: ink2, 4.dp, at, box)
                        }
                    }
                }
            },
        )
        BarTimes(bar, is24, Modifier.fillMaxWidth().padding(top = 4.dp))
    }
}

/** The times under the bar, each under its minute. One that would run into the next is left out. */
@Composable
private fun BarTimes(bar: PlanBar, is24: Boolean, modifier: Modifier) {
    val style = MeruMono.kicker.copy(fontSize = 10.5.sp, letterSpacing = 0.sp)
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Layout({ bar.labels.forEach { Text(clockWords(it, is24), style = style, color = color, maxLines = 1, softWrap = false) } }, modifier.semantics(mergeDescendants = true) {}) { all, c ->
        val put = all.map { it.measure(Constraints()) }
        val gap = 6.dp.roundToPx()
        layout(c.maxWidth, put.maxOf { it.height }) {
            val lefts = bar.labels.mapIndexed { i, m ->
                val at = (m - bar.from).toFloat() / (bar.to - bar.from) * c.maxWidth
                when (i) { 0 -> 0; bar.labels.lastIndex -> c.maxWidth - put[i].width; else -> (at - put[i].width / 2f).toInt() }
            }
            var end = 0
            put.forEachIndexed { i, p ->
                val last = i == put.lastIndex
                if (i > 0 && !last && (lefts[i] < end + gap || lefts[i] + p.width + gap > lefts.last())) return@forEachIndexed
                p.place(lefts[i], 0)
                end = lefts[i] + p.width
            }
        }
    }
}

internal val PlanLine.habitId: Long? get() = key.takeIf { it.startsWith("h:") }?.substringAfter(':')?.toLongOrNull()

/** The dashed swatch and "Not saved yet". */
@Composable
internal fun NotSavedYet() = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    val ink3 = Roles.ink3
    Box(Modifier.size(18.dp, 12.dp).drawBehind { dashedBox(ink3, 4.dp) })
    Text("Not saved yet", style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** One thing of the day. [grip]: it can be dragged, by this. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlanRow(
    title: String, sub: String, time: String, divider: Boolean, modifier: Modifier = Modifier, draft: Boolean = false, event: Boolean = false, strong: Boolean = false, subColor: Color? = null,
    was: String? = null, locked: Boolean = false, grip: Modifier? = null, mark: @Composable () -> Unit, rowModifier: Modifier = Modifier, actions: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val ink3 = Roles.ink3
    Column(modifier.fillMaxWidth()) {
        if (divider && !draft) Box(Modifier.fillMaxWidth().height(1.dp).background(CalColors.hairline))
        val shape = RoundedCornerShape(14.dp)
        Column(
            if (draft) Modifier.padding(horizontal = 6.dp, vertical = 4.dp).fillMaxWidth().clip(shape).background(scheme.background).drawBehind { dashedBox(ink3, 14.dp) }
            else Modifier.fillMaxWidth().then(if (event) Modifier.background(scheme.surfaceContainerHighest) else Modifier),
        ) {
            Row(
                rowModifier.fillMaxWidth().heightIn(min = if (draft) 57.dp else 52.dp).padding(start = if (draft) 1.5.dp else 7.dp, end = if (draft) 10.5.dp else 16.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box((grip ?: Modifier).width(20.dp).heightIn(min = 42.dp), contentAlignment = Alignment.Center) {
                    if (grip != null) Icon(Icons.Rounded.DragIndicator, null, tint = ink3, modifier = Modifier.size(16.dp))
                }
                mark()
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.ExtraBold))
                    if (sub.isNotEmpty()) Text(
                        sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = if (strong) FontWeight.Bold else FontWeight.Medium),
                        color = subColor ?: if (strong) scheme.onSurface else scheme.onSurfaceVariant,
                    )
                }
                if (locked) Icon(CalIcons.Lock, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(time, style = MeruMono.kicker.copy(fontSize = 12.5.sp, letterSpacing = 0.sp), color = scheme.onSurface, maxLines = 1)
                    if (was != null) Text(was, style = MeruMono.kicker.copy(fontSize = 11.sp, letterSpacing = 0.sp, textDecoration = TextDecoration.LineThrough), color = scheme.onSurfaceVariant, maxLines = 1)
                }
            }
            if (actions != null) FlowRow(
                Modifier.padding(start = if (draft) 43.5.dp else 59.dp, end = 10.dp, bottom = 11.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { actions() }
        }
    }
}

/** Work, or a stretch kept free: quieter than what's planned. */
@Composable
internal fun KeptRow(line: PlanLine.Kept, is24: Boolean, divider: Boolean) = Column {
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val missed = CalColors.missed
    if (divider) Box(Modifier.fillMaxWidth().height(1.dp).background(CalColors.hairline))
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.heightIn(min = 36.dp).padding(start = 37.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).drawBehind { hatch(missed) })
        Text(line.title, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold), color = ink2, modifier = Modifier.weight(1f))
        Text(clockRange(line.from, line.to, is24), style = MeruMono.kicker.copy(fontSize = 12.sp, letterSpacing = 0.sp), color = ink2, maxLines = 1)
    }
}

/** Small capitals over a group. */
@Composable
internal fun PlanLabel(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp), modifier = modifier)

/** 44 dp buttons in a row's own actions. */
@Composable
internal fun RowButton(label: String, filled: Boolean = false, onClick: () -> Unit) = SmallButton(label, filled, radius = 14.dp, side = 14.dp, size = 12.5f, onClick = onClick)

internal val LENGTHS = listOf(15, 30, 45, 60)

/** "15 m" to "1 h", and any other length. In large text, three to a line. */
@Composable
internal fun LengthChips(selected: Int?, modifier: Modifier = Modifier, onOther: () -> Unit, onPick: (Int) -> Unit) {
    val all: List<Triple<String, Boolean, () -> Unit>> = LENGTHS.map { m -> Triple(if (m < 60) "$m m" else "1 h", m == selected) { onPick(m) } } +
        (selected != null && selected !in LENGTHS).let { own -> Triple(if (own) lengthWords(selected!!).replace(" min", " m") else "Other", own, onOther) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val per = if (largeText()) 3 else all.size
        all.chunked(per).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { (label, on, go) -> LengthChip(label, on, Modifier.weight(1f), go) }
                repeat(per - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun LengthChip(label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier.heightIn(min = 44.dp).clip(shape).then(if (on) Modifier.background(scheme.primary) else Modifier.border(1.dp, scheme.outline, shape)).selectable(on, role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            label, style = MeruMono.kicker.copy(fontSize = 12.sp, letterSpacing = 0.sp, color = if (on) scheme.onPrimary else scheme.onSurface), maxLines = 1, softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.sp), modifier = Modifier.padding(horizontal = 3.dp),
        )
    }
}

/** "Three more", under a long list. */
@Composable
internal fun MoreRow(count: Int, onClick: () -> Unit) = Column {
    Box(Modifier.fillMaxWidth().height(1.dp).background(CalColors.hairline))
    Box(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        Text("Show $count more", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold))
    }
}

/** For the small lines in capitals. */
internal fun String.capitals(): String = uppercase(java.util.Locale.getDefault())

/** "Monday", or "M". */
internal fun java.time.DayOfWeek.words(style: java.time.format.TextStyle): String = getDisplayName(style, java.util.Locale.getDefault())
