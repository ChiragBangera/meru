package com.chiraglabs.meru.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.plan.Hours
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.plan.Planning
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.TimeOfDayDialog
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle

/** "Nothing" · "30 min" */
private fun freeWords(minutes: Int) = if (minutes == 0) "Nothing" else lengthWords(minutes)
private val FREE = listOf(0, 15, 30, 45, 60, 90, 120)
private fun nextFree(minutes: Int) = FREE.firstOrNull { it > minutes } ?: 0

/**
 * When they work and what stays free, for when Meru plans. Nothing is chosen for them the first time except the
 * two ends they already gave in Your day. Later there is a switch for a day off [today] too.
 */
@Composable
internal fun HoursSheet(planning: Planning, moments: List<MomentEntity>, today: LocalDate, is24: Boolean, onSave: (Hours, works: Boolean?, remind: Boolean) -> Unit, onDismiss: () -> Unit) {
    val was = planning.hours
    val first = was == null
    fun moment(name: String) = moments.firstOrNull { it.name.trim().equals(name, ignoreCase = true) }
    val ends = moment("Work ends")
    val bed = moment("Bedtime")
    val known = was != null && was.start != was.end
    var days by rememberSaveable { mutableStateOf(was?.days.orEmpty().map { it.value }) }
    var start by rememberSaveable { mutableStateOf(was?.start?.takeIf { known }) }
    var end by rememberSaveable { mutableStateOf(if (known) was!!.end else ends?.minuteOfDay) }
    var after by rememberSaveable { mutableIntStateOf(was?.after ?: 0) }
    var until by rememberSaveable { mutableIntStateOf(was?.until ?: bed?.minuteOfDay ?: CalendarModel.bed(moments)) }
    var before by rememberSaveable { mutableIntStateOf(was?.before ?: 0) }
    var working by rememberSaveable { mutableStateOf(today !in planning.off) }
    var remind by rememberSaveable { mutableStateOf(planning.remind) }
    val (allowed, allow) = rememberMayRing()
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    val complete = days.isNotEmpty() && start != null && end != null && start != end
    fun hours(set: Boolean) = Hours(if (set) days.mapTo(HashSet()) { DayOfWeek.of(it) } else emptySet(), if (set) start!! else 0, if (set) end!! else 0, if (set) after else 0, until, before)

    MeruSheet(onDismissRequest = onDismiss) {
        SheetBody(
            buttons = {
                if (first) {
                    PrimaryButton("Save", { onSave(hours(true), null, remind) }, enabled = complete)
                    QuietButton("I don’t have set hours") { onSave(hours(false), null, remind) }
                } else {
                    // No work days left means no set hours.
                    PrimaryButton("Done", { onSave(hours(days.isNotEmpty()), working.takeIf { today.dayOfWeek.value in days }, remind) }, enabled = complete || days.isEmpty())
                }
            },
        ) {
            SheetTitle(if (first) "When do you work?" else "Your hours", Modifier.padding(top = 14.dp))
            if (first) SheetWords("Meru plans around it when you ask it to plan. You can change it any time, here or by telling Meru.", Modifier.padding(top = 4.dp))
            if (!first && today.dayOfWeek.value in days) Card(Modifier.padding(top = 12.dp)) {
                SwitchRow("Working today", "Turn off for a day off. Only for today.", working) { working = it }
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
            Card(Modifier.padding(top = 12.dp)) {
                PartRow("Your day ends", if (first && until == bed?.minuteOfDay) "From “${bed.name}” in Your day" else "", divider = false, wraps = true) { ValueButton(clockWords(until, is24), "Your day ends at ${clockWords(until, is24)}") { picking = "until" } }
                PartRow("Keep free before that", "", divider = true, wraps = true) { ValueButton(freeWords(before), "${freeWords(before)}, tap to change", CalIcons.Cycle) { before = nextFree(before) } }
            }
            Card(Modifier.padding(top = 12.dp, bottom = 2.dp)) {
                SwitchRow("Remind me when it starts", if (allowed) "For what Meru gives a time" else "Notifications are off. Tap to turn them on.", remind && allowed) { want -> if (allowed) remind = want else { remind = true; allow() } }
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
    val locale = LocalConfiguration.current.locales[0]
    val name = day.getDisplayName(TextStyle.FULL, locale)
    Box(
        modifier.height(44.dp).clip(shape).then(if (on) Modifier.background(scheme.primary) else Modifier.border(1.dp, scheme.outline, shape))
            .toggleable(on, role = Role.Checkbox, onValueChange = onChange).semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            day.getDisplayName(TextStyle.NARROW, locale), style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold), textAlign = TextAlign.Center,
            color = if (on) scheme.onPrimary else scheme.onSurface, maxLines = 1, modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/** A switch with its words, tapped anywhere. */
@Composable
private fun SwitchRow(name: String, line: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 60.dp).padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Column(Modifier.weight(1f)) {
        Text(name, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold))
        Text(line, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    MeruSwitch(on, null)
}

