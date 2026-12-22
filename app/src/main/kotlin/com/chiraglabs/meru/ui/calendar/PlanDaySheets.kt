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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.plan.DaySeen
import com.chiraglabs.meru.plan.Ending
import com.chiraglabs.meru.plan.Hours
import com.chiraglabs.meru.plan.PlanDraft
import com.chiraglabs.meru.plan.PlanLines
import com.chiraglabs.meru.plan.PlanWords
import com.chiraglabs.meru.plan.QUARTER
import com.chiraglabs.meru.plan.Thing
import com.chiraglabs.meru.plan.What
import com.chiraglabs.meru.ui.components.DialogAction
import com.chiraglabs.meru.ui.components.MeruStepper
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.components.SheetDialog
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.TimeOfDayDialog
import com.chiraglabs.meru.ui.theme.MeruMono
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** "Nothing" · "30 min" */
private fun freeWords(minutes: Int) = if (minutes == 0) "Nothing" else lengthWords(minutes)
private val FREE = listOf(0, 15, 30, 45, 60, 90, 120)
private fun nextFree(minutes: Int) = FREE.firstOrNull { it > minutes } ?: 0

/**
 * When they work and what stays free. The first time it asks, with nothing chosen for them except the two ends
 * they already gave in Your day. Later it is the same sheet with [onWorking] for a single day off.
 */
@Composable
internal fun HoursSheet(seen: DaySeen, is24: Boolean, onSave: (Hours, works: Boolean?) -> Unit, onDismiss: () -> Unit) {
    val date = seen.facts.day.date
    val was = seen.planning.hours
    val first = was == null
    fun moment(name: String) = seen.moments.firstOrNull { it.name.trim().equals(name, ignoreCase = true) }
    val ends = moment("Work ends")
    val bed = moment("Bedtime")
    val known = was != null && was.start != was.end
    var days by rememberSaveable { mutableStateOf(was?.days.orEmpty().map { it.value }) }
    var start by rememberSaveable { mutableStateOf(was?.start?.takeIf { known }) }
    var end by rememberSaveable { mutableStateOf(if (known) was!!.end else ends?.minuteOfDay) }
    var after by rememberSaveable { mutableIntStateOf(was?.after ?: 0) }
    var until by rememberSaveable { mutableIntStateOf(was?.until ?: bed?.minuteOfDay ?: CalendarModel.bed(seen.moments)) }
    var before by rememberSaveable { mutableIntStateOf(was?.before ?: 0) }
    var working by rememberSaveable { mutableStateOf(date !in seen.planning.off) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    val complete = days.isNotEmpty() && start != null && end != null && start != end
    fun hours(set: Boolean) = Hours(if (set) days.mapTo(HashSet()) { DayOfWeek.of(it) } else emptySet(), if (set) start!! else 0, if (set) end!! else 0, if (set) after else 0, until, before)

    MeruSheet(onDismissRequest = onDismiss) {
        SheetBody(
            buttons = {
                if (first) {
                    PrimaryButton("Plan", { onSave(hours(true), null) }, enabled = complete)
                    QuietButton("I don’t have set hours") { onSave(hours(false), null) }
                } else {
                    // No work days left means no set hours.
                    PrimaryButton("Done", { onSave(hours(days.isNotEmpty()), working.takeIf { date.dayOfWeek.value in days }) }, enabled = complete || days.isEmpty())
                }
            },
        ) {
            SheetTitle(if (first) "When do you work?" else "Your hours", Modifier.padding(top = 14.dp))
            if (first) SheetWords("Meru plans around it. This stays on your phone, and you can change it any time.", Modifier.padding(top = 4.dp))
            if (!first && date.dayOfWeek.value in days) Card(Modifier.padding(top = 12.dp)) {
                SwitchRow("Working ${PlanWords.onDay(date, seen.now.toLocalDate())}", "Turn off for a day off. Only for this day.", working) { working = it }
            }
            Row(Modifier.padding(top = 12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DayOfWeek.entries.forEach { d -> DayChip(d, d.value in days, Modifier.weight(1f)) { days = if (it) days + d.value else days - d.value } }
            }
            // The first time these ask; later, without work days, there is nothing to say here.
            if (first || days.isNotEmpty()) Card(Modifier.padding(top = 14.dp)) {
                PartRow("Work starts", "", divider = false, wraps = true) { ValueButton(start?.let { clockWords(it, is24) } ?: "Choose", "Work starts" + (start?.let { " at ${clockWords(it, is24)}" } ?: ", choose a time")) { picking = "start" } }
                PartRow("Work ends", if (first && end != null && end == ends?.minuteOfDay) "From “${ends!!.name}” in Your day" else "", divider = true, wraps = true) { ValueButton(end?.let { clockWords(it, is24) } ?: "Choose", "Work ends" + (end?.let { " at ${clockWords(it, is24)}" } ?: ", choose a time")) { picking = "end" } }
                PartRow("Keep free after work", "", divider = true, wraps = true) { ValueButton(freeWords(after), "${freeWords(after)}, tap to change", CalIcons.Cycle) { after = nextFree(after) } }
            }
            Card(Modifier.padding(top = 12.dp, bottom = 2.dp)) {
                PartRow("Your day ends", if (first && until == bed?.minuteOfDay) "From “${bed.name}” in Your day" else "", divider = false, wraps = true) { ValueButton(clockWords(until, is24), "Your day ends at ${clockWords(until, is24)}") { picking = "until" } }
                PartRow("Keep free before that", "", divider = true, wraps = true) { ValueButton(freeWords(before), "${freeWords(before)}, tap to change", CalIcons.Cycle) { before = nextFree(before) } }
            }
        }
    }
    picking?.let { what ->
        TimeOfDayDialog(
            title = when (what) { "start" -> "Work starts at"; "end" -> "Work ends at"; else -> "Your day ends at" },
            initialMinutes = when (what) { "start" -> start; "end" -> end; else -> until },
            onConfirm = { m -> when (what) { "start" -> start = m; "end" -> end = m; else -> until = m }; picking = null },
            onDismiss = { picking = null },
        )
    }
}

@Composable
private fun DayChip(day: DayOfWeek, on: Boolean, modifier: Modifier, onChange: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    val name = day.getDisplayName(TextStyle.FULL, Locale.getDefault())
    Box(
        modifier.height(44.dp).clip(shape).then(if (on) Modifier.background(scheme.primary) else Modifier.border(1.dp, scheme.outline, shape))
            .toggleable(on, role = Role.Checkbox, onValueChange = onChange).semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            day.getDisplayName(TextStyle.NARROW, Locale.getDefault()), style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold), textAlign = TextAlign.Center,
            color = if (on) scheme.onPrimary else scheme.onSurface, maxLines = 1, modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/** A switch with its words, tapped anywhere. */
@Composable
internal fun SwitchRow(name: String, line: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 60.dp).padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Column(Modifier.weight(1f)) {
        Text(name, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold))
        Text(line, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    MeruSwitch(on, null)
}

/** One thing: when, how long, why there, and whether it stays there. Changes show on the page at once. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThingSheet(draft: PlanDraft, key: String, seen: DaySeen, is24: Boolean, onChange: ((PlanDraft) -> PlanDraft) -> Unit, onDismiss: () -> Unit) {
    val thing = draft.thing(key)
    val placed = draft.placed.firstOrNull { it.key == key }
    val from = placed?.from ?: thing?.at
    if (thing == null || from == null) {
        // Ticked or changed elsewhere while this was open.
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val today = seen.now.toLocalDate()
    val date = draft.day.date
    val minutes = placed?.minutes ?: draft.minutesOf(thing) ?: CalendarModel.DEFAULT_TASK_MINUTES
    var pickTime by rememberSaveable { mutableStateOf(false) }
    var pickLength by rememberSaveable { mutableStateOf(false) }
    val large = largeText()
    val steps: @Composable () -> Unit = {
        StepSquare(Icons.Rounded.Remove, "15 minutes earlier", from - QUARTER >= draft.day.earliest) { onChange { it.move(key, from - QUARTER) } }
        StepSquare(Icons.Rounded.Add, "15 minutes later", from + QUARTER + minutes <= com.chiraglabs.meru.plan.DAY) { onChange { it.move(key, from + QUARTER) } }
    }
    MeruSheet(onDismissRequest = onDismiss) {
        SheetBody(
            buttons = {
                PrimaryButton("Done", onDismiss)
                if (placed != null) QuietButton(placed.was?.let { "Put it back at ${clockWords(it, is24)}" } ?: "Leave it out") { onChange { it.leave(key) }; onDismiss() }
            },
        ) {
            Row(Modifier.padding(top = 12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("${PlanWords.label(date, seen.now, from)} · ${lengthWords(minutes).uppercase(Locale.getDefault())}", style = MeruMono.kicker.copy(fontSize = 11.sp, letterSpacing = 0.6.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SheetTitle(thing.title)
                }
                if (!large) steps()
            }
            FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                ValueButton(clockWords(from, is24), "Starts ${clockWords(from, is24)}") { pickTime = true }
                Text("to ${clockWords((from + minutes) % com.chiraglabs.meru.plan.DAY, is24)}", style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (large) steps()
            }
            if (placed != null) Column(Modifier.padding(start = 2.dp, end = 2.dp, top = 12.dp)) {
                Text("Why here", style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.ExtraBold))
                SheetWords(PlanWords.why(draft, placed, today, is24), Modifier.padding(top = 3.dp), size = 13f)
            }
            LengthChips(minutes, Modifier.padding(top = 10.dp), onOther = { pickLength = true }) { m -> onChange { it.move(key, from).length(key, m) } }
            if (placed != null) Card(Modifier.padding(top = 14.dp)) {
                SwitchRow("Keep it here", "Planning again won’t move it", placed.locked) { on -> onChange { it.keep(key, on) } }
            }
            val stays = if (thing.what == What.HABIT) "Its usual plan stays as it is." else if (thing.due != null) "Its due date stays as it is." else null
            if (stays != null) SheetWords("Only for ${if (date == today) "today" else PlanWords.name(date, today)}. $stays", Modifier.padding(start = 2.dp, end = 2.dp, top = 12.dp), size = 12.5f)
        }
    }
    if (pickTime) TimeOfDayDialog(title = "Starts at", initialMinutes = from, onConfirm = { m -> pickTime = false; onChange { it.move(key, m) } }, onDismiss = { pickTime = false })
    if (pickLength) LengthDialog(minutes, onPick = { m -> pickLength = false; onChange { it.move(key, from).length(key, m) } }, onDismiss = { pickLength = false })
}

@Composable
private fun StepSquare(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.size(44.dp).clip(shape).background(scheme.surface).border(1.dp, scheme.outline, shape).clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = scheme.onSurface.copy(alpha = if (enabled) 1f else 0.3f), modifier = Modifier.size(18.dp)) }
}

private val OTHER_LENGTHS = listOf(5, 10, 15, 20, 25, 30, 40, 45, 50, 60, 75, 90, 105, 120, 150, 180, 210, 240, 300, 360, 420, 480)

/** Any other length, a step at a time. */
@Composable
internal fun LengthDialog(minutes: Int?, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    var at by rememberSaveable { mutableIntStateOf(OTHER_LENGTHS.indexOfFirst { it >= (minutes ?: 90) }.coerceAtLeast(0)) }
    SheetDialog("How long does it take?", onDismiss, primary = DialogAction("Done", { onPick(OTHER_LENGTHS[at]) })) {
        Box(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
            MeruStepper(at, { at = it }, range = OTHER_LENGTHS.indices, display = { lengthWords(OTHER_LENGTHS[it]) })
        }
    }
}

/** Everything that has no time and that Meru didn't suggest. What is added stays in the list, with where it went. */
@Composable
internal fun AddSheet(draft: PlanDraft, seen: DaySeen, is24: Boolean, onAdd: (String) -> Unit, onNewTask: () -> Unit, onDismiss: () -> Unit) {
    val offered = remember { draft.more }
    MeruSheet(onDismissRequest = onDismiss) {
        SheetBody(buttons = { LineButton("New task", Icons.Rounded.Add, onNewTask); QuietButton("Close", onDismiss) }) {
            SheetTitle("Add something", Modifier.padding(top = 14.dp))
            SheetWords("What you add goes in first. Meru’s own picks make room for it.", Modifier.padding(top = 4.dp))
            if (offered.isEmpty()) SheetWords("Everything on your lists is on the page already.", Modifier.padding(top = 16.dp, bottom = 4.dp))
            for ((label, what) in listOf("TASKS WITHOUT A TIME" to What.TASK, "HABITS WITHOUT A TIME" to What.HABIT)) {
                val group = offered.filter { it.what == what }
                if (group.isEmpty()) continue
                PlanLabel(label, Modifier.padding(top = 16.dp, bottom = 8.dp))
                var all by rememberSaveable(label) { mutableStateOf(false) }
                val shown = if (all || group.size <= SHOWN + 1) group else group.take(SHOWN)
                Card {
                    shown.forEachIndexed { i, t -> AddRow(t, draft, seen, is24, divider = i > 0) { onAdd(t.key) } }
                    if (shown.size < group.size) MoreRow(group.size - shown.size) { all = true }
                }
            }
        }
    }
}

/** A long list starts with this many. */
internal const val SHOWN = 3

@Composable
private fun AddRow(t: Thing, draft: PlanDraft, seen: DaySeen, is24: Boolean, divider: Boolean, onAdd: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val habit = habitOf(t.key, seen.habits)
    val placed = draft.placed.firstOrNull { it.key == t.key }
    val added = t.key in draft.added || placed != null
    val sub = when {
        placed != null -> "Added at ${clockWords(placed.from, is24)}"
        added && draft.minutesOf(t) == null -> "Added. Say how long it takes on the page"
        added -> "No room for it. The page says why"
        else -> PlanWords.add(t, habit?.let(PlanLines::amount), seen.now.toLocalDate())
    }
    if (divider) HorizontalDivider(color = scheme.outlineVariant)
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PlanMark(habit)
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(t.title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold))
            Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = scheme.onSurfaceVariant)
        }
        val shape = RoundedCornerShape(14.dp)
        if (added) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Check, "Added", tint = scheme.onSurface, modifier = Modifier.size(20.dp)) }
        else Box(
            Modifier.size(44.dp).clip(shape).border(1.dp, scheme.outline, shape).clickable(role = Role.Button, onClick = onAdd).semantics { contentDescription = "Add ${t.title}" }, contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Add, null, tint = scheme.onSurface, modifier = Modifier.size(20.dp)) }
    }
}

internal fun habitOf(key: String, habits: Map<Long, HabitEntity>): HabitEntity? = if (key.startsWith("h:")) habits[key.substringAfter(':').toLongOrNull()] else null

/** Something changed right before saving: what is set, what isn't, and why. */
@Composable
internal fun PartlySheet(end: Ending.Partly, is24: Boolean, onAnother: () -> Unit, onUndo: () -> Unit, onLeave: () -> Unit, onDismiss: () -> Unit) {
    val (title, words) = PlanWords.partly(end)
    val set = end.set?.items.orEmpty()
    MeruSheet(onDismissRequest = onDismiss) {
        SheetBody(
            buttons = {
                if (end.canMove) PrimaryButton("Look for another time", onAnother) else PrimaryButton("OK", onLeave)
                if (set.isNotEmpty()) LineButton(if (set.size == 1) "Undo the other one" else "Undo the other ${set.size}", onClick = onUndo)
                if (end.canMove) QuietButton(if (end.held.size == 1) "Leave it out" else "Leave them out", onLeave)
            },
        ) {
            SheetTitle(title, Modifier.padding(top = 14.dp))
            SheetWords(words, Modifier.padding(top = 4.dp, bottom = 14.dp))
            Card {
                set.sortedBy { it.minute }.forEachIndexed { i, item ->
                    EndRow(Icons.Rounded.Check, end.draft.thing(item.key)?.title.orEmpty(), "", divider = i > 0) { Text(clockWords(item.minute, is24), style = MeruMono.kicker.copy(fontSize = 12.5.sp, letterSpacing = 0.sp)) }
                }
                end.held.forEachIndexed { i, h ->
                    EndRow(Icons.Rounded.Close, h.title, PlanWords.held(h, is24), divider = i > 0 || set.isNotEmpty()) { Text("Not set", style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold)) }
                }
            }
        }
    }
}

@Composable
private fun EndRow(icon: ImageVector, name: String, line: String, divider: Boolean, trailing: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    if (divider) HorizontalDivider(color = scheme.outlineVariant)
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.heightIn(min = if (line.isEmpty()) 54.dp else 60.dp).padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, if (line.isEmpty()) "Set" else null, tint = if (line.isEmpty()) scheme.onSurface else scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold))
            if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = scheme.onSurfaceVariant)
        }
        trailing()
    }
}

/** The phone couldn't save it. */
@Composable
internal fun NotSavedSheet(onAgain: () -> Unit, onDismiss: () -> Unit) = MeruSheet(onDismissRequest = onDismiss) {
    SheetBody(buttons = { PrimaryButton("Try again", onAgain); QuietButton("Back to the draft", onDismiss) }) {
        SheetTitle("The plan isn’t set", Modifier.padding(top = 14.dp))
        SheetWords("Your phone couldn’t save it, so nothing changed. Your draft is still here.", Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(4.dp))
    }
}
