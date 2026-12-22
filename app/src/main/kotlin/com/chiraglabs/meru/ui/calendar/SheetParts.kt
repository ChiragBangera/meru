package com.chiraglabs.meru.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.ui.components.Radio
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation

/** What the add, edit and reminder sheets are made of (canvas "Meru one calendar, phase B"). */

internal object CalIcons {
    private fun stroke(name: String, path: String, width: Float) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
        addPathNodes(path), stroke = SolidColor(Color.White), strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    ).build()

    val Bell by lazy { stroke("CalBell", "M6 16V11a6 6 0 0 1 12 0v5l1.5 2h-15zM10 21h4", 1.8f) }
    val Cycle by lazy { stroke("CalCycle", "M4 11a8 8 0 0 1 14 -4.5L20 9M20 4v5h-5M20 13a8 8 0 0 1 -14 4.5L4 15M4 20v-5h5", 2f) }
    val Pin by lazy { stroke("CalPin", "M12 21s7 -6.5 7 -11.5a7 7 0 0 0 -14 0C5 14.5 12 21 12 21zM14.5 9.5a2.5 2.5 0 1 1 -5 0a2.5 2.5 0 1 1 5 0z", 1.8f) }
    val Send by lazy { stroke("CalSend", "M12 15V4M7.5 8.5L12 4l4.5 4.5M5 13v5a2 2 0 0 0 2 2h10a2 2 0 0 0 2 -2v-5", 1.8f) }
    val Copy by lazy {
        stroke("CalCopy", "M11.5 9h6a2.5 2.5 0 0 1 2.5 2.5v6a2.5 2.5 0 0 1 -2.5 2.5h-6a2.5 2.5 0 0 1 -2.5 -2.5v-6a2.5 2.5 0 0 1 2.5 -2.5zM5.5 15A1.5 1.5 0 0 1 4 13.5v-8A1.5 1.5 0 0 1 5.5 4h8A1.5 1.5 0 0 1 15 5.5", 1.8f)
    }
    val Lock by lazy { stroke("CalLock", "M7.5 11h9a2.5 2.5 0 0 1 2.5 2.5v4a2.5 2.5 0 0 1 -2.5 2.5h-9a2.5 2.5 0 0 1 -2.5 -2.5v-4a2.5 2.5 0 0 1 2.5 -2.5zM8 11V8a4 4 0 0 1 8 0v3", 2.2f) }
    val Plan by lazy { stroke("CalPlan", "M7 5h10a3 3 0 0 1 3 3v9a3 3 0 0 1 -3 3h-10a3 3 0 0 1 -3 -3v-9a3 3 0 0 1 3 -3zM4 10h16M8.5 3v4M15.5 3v4M9 15l2 2 4 -4", 2f) }
    val Right by lazy { stroke("CalRight", "M9.5 6L15 12l-5.5 6", 2f) }
}

/** Text so large that a row's button takes a line of its own. */
@Composable
internal fun largeText() = LocalDensity.current.fontScale >= 1.25f

@Composable
internal fun SheetTitle(text: String, modifier: Modifier = Modifier) = Text(
    text, style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold),
    modifier = modifier.semantics { heading() },
)

@Composable
internal fun SheetWords(text: String, modifier: Modifier = Modifier, size: Float = 13.5f) = Text(
    text, style = MaterialTheme.typography.bodyMedium.copy(fontSize = size.sp, lineHeight = (size * 1.42f).sp), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier,
)

/** A sheet's inside: what scrolls, and the buttons that stay in reach below it. */
@Composable
internal fun ColumnScope.SheetBody(buttons: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), content = content)
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = buttons)
}

@Composable
internal fun Card(modifier: Modifier = Modifier, radius: Dp = 20.dp, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(radius)
    Column(modifier.fillMaxWidth().elevation(Elevation.E1, shape).clip(shape).background(MaterialTheme.colorScheme.surface), content = content)
}

/** An icon, a name with a line under it, and what can be changed on the right (or below, in large text). */
@Composable
internal fun PartRow(
    name: String, line: String, divider: Boolean, onClick: (() -> Unit)? = null, clickLabel: String? = null,
    lead: @Composable (() -> Unit)? = null, wraps: Boolean = false, trailing: @Composable (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    if (divider) HorizontalDivider(color = scheme.outlineVariant)
    val below = wraps && trailing != null && largeText()
    Column(Modifier.then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = clickLabel, onClick = onClick) else Modifier).padding(start = 14.dp, end = if (below) 14.dp else 8.dp, top = 8.dp, bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            if (lead != null) { lead(); Spacer(Modifier.width(12.dp)) }
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold))
                if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = scheme.onSurfaceVariant)
            }
            if (!below) { Spacer(Modifier.width(12.dp)); trailing?.invoke() }
        }
        if (below) { Spacer(Modifier.height(10.dp)); Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) { trailing() } }
    }
}

@Composable
internal fun Chevron() = Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
    Icon(CalIcons.Right, null, tint = com.chiraglabs.meru.ui.theme.Roles.ink3, modifier = Modifier.size(18.dp))
}

/** A value that can be tapped: a time, or how long before. */
@Composable
internal fun ValueButton(value: String, label: String, icon: ImageVector? = null, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.heightIn(min = 44.dp).clip(shape).background(scheme.background).border(1.dp, scheme.outline, shape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 13.dp).semantics(mergeDescendants = true) { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(icon, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
        Text(value, style = MeruMono.kicker.copy(fontSize = 12.5.sp, letterSpacing = 0.sp), color = scheme.onSurface, maxLines = 1)
    }
}

/** One of several, inside a panel. */
@Composable
internal fun RadioRow(name: String, line: String, selected: Boolean, divider: Boolean, enabled: Boolean = true, lead: @Composable (() -> Unit)? = null, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    if (divider) HorizontalDivider(color = scheme.outlineVariant)
    Row(
        Modifier.fillMaxWidth().selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Radio(selected, Modifier.size(22.dp))
        lead?.invoke()
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold), color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant)
            if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = scheme.onSurfaceVariant)
        }
    }
}

/** Something to know before going on, in the same quiet grey as an event's block. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Note(title: String, words: String = "", action: Pair<String, () -> Unit>? = null) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(scheme.surfaceContainerHighest).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.ExtraBold))
        if (words.isNotEmpty()) SheetWords(words, Modifier.padding(top = 2.dp), size = 12.5f)
        if (action != null) FlowRow(Modifier.padding(top = 10.dp)) { SmallButton(action.first, filled = true, onClick = action.second) }
    }
}

/** The outlined second choice under a sheet's main button. */
@Composable
internal fun LineButton(label: String, icon: ImageVector? = null, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(shape).border(1.dp, scheme.outline, shape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = scheme.onSurface, modifier = Modifier.size(18.dp))
        Text(label, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold))
    }
}

/** The name on top, and when it is under a line. */
@Composable
internal fun TitleCard(title: String, onTitle: (String) -> Unit, hint: String, label: String, content: @Composable ColumnScope.() -> Unit) = Card(Modifier.padding(top = 12.dp), radius = 18.dp) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.padding(14.dp)) {
        val style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = scheme.onSurface)
        Box {
            if (title.isEmpty()) Text(hint, style = style.copy(color = com.chiraglabs.meru.ui.theme.Roles.ink3), maxLines = 1)
            BasicTextField(
                title, onTitle, textStyle = style, singleLine = true, cursorBrush = SolidColor(scheme.onSurface),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            )
        }
        HorizontalDivider(Modifier.padding(vertical = 10.dp), color = scheme.outlineVariant)
        content()
    }
}

/** "Today, Tue 22 December". */
@Composable
internal fun DateLine(day: Long, today: Long, more: String?, onClick: (() -> Unit)? = null) = Text(
    listOfNotNull(
        when (day) { today -> "Today"; CalendarModel.nextDay(today) -> "Tomorrow"; else -> null },
        CalendarModel.localDate(day).format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMMM", androidx.compose.ui.platform.LocalConfiguration.current.locales[0])), more,
    ).joinToString(", "),
    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold),
    modifier = Modifier.then(if (onClick != null) Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClickLabel = "Change the day", onClick = onClick).heightIn(min = 44.dp).wrapContentHeight() else Modifier.padding(bottom = 8.dp)),
)

/** "5 pm to 5:30 pm", each tapped to change, and the time it [was] struck through. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Times(from: String, to: String, was: String? = null, onStart: () -> Unit, onEnd: () -> Unit) = FlowRow(
    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically,
) {
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    ValueButton(from, "Starts $from", onClick = onStart)
    Text("to", style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = ink2)
    ValueButton(to, "Ends $to", onClick = onEnd)
    if (was != null) Text(was, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, textDecoration = TextDecoration.LineThrough), color = ink2, modifier = Modifier.semantics { contentDescription = "Was $was" })
}
