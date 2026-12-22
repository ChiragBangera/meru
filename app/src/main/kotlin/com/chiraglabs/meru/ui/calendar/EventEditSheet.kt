package com.chiraglabs.meru.ui.calendar

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.calendar.EventEdit
import com.chiraglabs.meru.calendar.EventNow
import com.chiraglabs.meru.data.Lead
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.data.leadLine
import com.chiraglabs.meru.ui.components.DialogAction
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.components.SheetDialog
import com.chiraglabs.meru.ui.components.TimeOfDayDialog
import com.chiraglabs.meru.ui.tasks.TaskDatePicker
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/** What stops a save, shown inside the sheet it was asked from. */
internal sealed interface SaveProblem {
    data object NoAccess : SaveProblem
    data class Said(val title: String, val words: String) : SaveProblem
}

@Composable
private fun Problem(problem: SaveProblem?) {
    val context = LocalContext.current
    when (problem) {
        null -> Unit
        SaveProblem.NoAccess -> NoAccessNote("change") { context.openAppSettings() }
        is SaveProblem.Said -> Note(problem.title, problem.words)
    }
}

/** What's in the way at a time, looked up again whenever the time changes. */
@Composable
private fun OverlapNote(begin: Long, end: Long, is24: Boolean, canStill: Boolean, overlaps: suspend (Long, Long) -> List<DayBlock>) {
    val note by produceState<Pair<String, String>?>(null, begin, end) { value = overlapNote(overlaps(begin, end), is24) }
    note?.let { (title, whose) -> Note(title, if (canStill) "$whose. You can still save it." else whose) }
}

/**
 * Changes one event's name, time, place and reminder. [was] is what it held when it was opened; the old time
 * stays in sight. [meanwhile] is set when it changed elsewhere before Save: then nothing is saved until the person picks.
 */
@Composable
internal fun EventEditSheet(
    source: CalendarSource, was: EventNow, today: Long, is24: Boolean, saving: Boolean, problem: SaveProblem?, meanwhile: EventNow?,
    overlaps: suspend (Long, Long) -> List<DayBlock>, onSave: (EventEdit) -> Unit, onUsual: (Int) -> Unit, onDismiss: () -> Unit,
) {
    val zone = ZoneId.systemDefault()
    var title by remember { mutableStateOf(was.title) }
    var place by remember { mutableStateOf(was.place) }
    var begin by remember { mutableStateOf(was.begin) }
    var end by remember { mutableStateOf(was.end) }
    var leads by remember { mutableStateOf(emptyMap<Long, Int>()) }
    var extra by remember { mutableStateOf(Lead.NONE) }
    var placing by remember { mutableStateOf(false) }
    var pickDay by remember { mutableStateOf(false) }
    var pickStart by remember { mutableStateOf(false) }
    var pickEnd by remember { mutableStateOf(false) }
    // Which reminder's list is open: its number, or NEW for one the event doesn't have yet.
    var listFor by remember { mutableStateOf<Long?>(null) }
    var asking by remember { mutableStateOf(false) }

    val dateZone = if (was.allDay) ZoneOffset.UTC else zone
    val date = Instant.ofEpochMilli(begin).atZone(dateZone).toLocalDate()
    val day = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val minute = CalendarModel.minuteOf(begin, begin, zone)
    val length = end - begin
    val moved = begin != was.begin || end != was.end
    val ours = if (was.allDay) emptyList() else was.alerts.filter { it.ours }

    fun edit(): EventEdit {
        val now = System.currentTimeMillis()
        // A reminder that can't ring at the new time any more becomes the start.
        fun fits(lead: Int) = Lead.fit(lead, begin, now).let { if (it == Lead.NONE) lead else it }
        val changed = ours.mapNotNull { a ->
            val asked = leads[a.id] ?: a.minutes
            (if (moved || a.id in leads) fits(asked) else asked).takeIf { it != a.minutes }?.let { a.id to it }
        }.toMap()
        return EventEdit(title.trim(), place.trim(), begin, end, changed, fits(extra))
    }

    val change = edit()
    val dirty = change != EventEdit(was.title, was.place, was.begin, was.end) && !(change.title == was.title.trim() && change.place == was.place.trim() && !moved && change.leads.isEmpty() && extra == Lead.NONE)
    val canSave = dirty && !saving && (title.isNotBlank() || was.title.isBlank())
    val close = { if (dirty && meanwhile == null) asking = true else onDismiss() }

    MeruSheet(onDismissRequest = close, canSwipeAway = !dirty) {
        SheetBody(buttons = {
            if (meanwhile == null) PrimaryButton("Save to ${source.name}", { onSave(change) }, enabled = canSave) else {
                PrimaryButton(if (moved && !was.allDay) "Save " + rangeWords(begin, end, is24, zone) else "Save my change", { onSave(change) }, enabled = !saving)
                LineButton("Leave it as it is now", onClick = onDismiss)
            }
        }) {
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Kicker(listOf(source.name, source.account).distinct().joinToString(" · ").uppercase())
                    SheetTitle("Edit event")
                }
                IconButton(close, Modifier.size(44.dp)) { Icon(Icons.Rounded.Close, "Close", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (meanwhile != null) {
                fun time(at: Pair<Long, Long>) = if (was.allDay) "All day" else rangeWords(at.first, at.second, is24, zone)
                val mine = change.onto(was, meanwhile)
                Note(
                    "This event changed while you were editing",
                    (if (meanwhile.begin != was.begin || meanwhile.end != was.end) "It’s now ${time(meanwhile.begin to meanwhile.end)}. " else "") + "Nothing has been saved yet.",
                )
                Row(Modifier.padding(top = 12.dp).height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Cell("In ${source.name} now", time(meanwhile.begin to meanwhile.end), under(meanwhile.title, meanwhile.place, meanwhile.title != mine.title), strong = true)
                    Cell("Your change", time(mine.begin to mine.end), under(mine.title, mine.place, meanwhile.title != mine.title), strong = true)
                }
                Problem(problem)
                return@SheetBody
            }
            TitleCard(title, { title = it }, "Name it", "Event name") {
                val last = Instant.ofEpochMilli(end - 1).atZone(dateZone).toLocalDate()
                val more = when { !was.allDay -> null; last == date -> "all day"; else -> "to " + dayWords(last, CalendarModel.localDate(today)) }
                DateLine(day, today, more) { pickDay = true }
                if (!was.allDay) Times(
                    clockWords(minute, is24), clockWords(CalendarModel.minuteOf(end, end, zone), is24), was = if (moved) rangeWords(was.begin, was.end, is24, zone) else null,
                    onStart = { pickStart = true }, onEnd = { pickEnd = true },
                )
            }
            if (moved && !was.allDay) OverlapNote(begin, end, is24, canStill = true, overlaps)
            Problem(problem)
            Card(Modifier.padding(top = 10.dp)) {
                if (placing) PlaceField(place) { place = it } else PartRow(
                    "Where", place.ifBlank { "Add a place" }, divider = false, onClick = { placing = true }, clickLabel = "Change the place", lead = { PartIcon(CalIcons.Pin) },
                ) { Chevron() }
                if (!was.allDay) {
                    val now = System.currentTimeMillis()
                    fun line(lead: Int): String? = if (moved && lead != Lead.NONE && Lead.fit(lead, begin, now) == lead) leadLine(lead, begin, now, is24, "Google").replaceFirst("At ", "Moves to ").removeSuffix(", by Google") else null
                    ours.forEach { a ->
                        val lead = leads[a.id] ?: a.minutes
                        RemindRow(lead, begin, is24, "Google", divider = true, line = line(lead), onStep = { leads = leads + (a.id to it) }, onOpen = { listFor = a.id })
                    }
                    if (ours.isEmpty()) RemindRow(extra, begin, is24, "Google", divider = true, onStep = { extra = it }, onOpen = { listFor = NEW })
                }
                was.alerts.filter { it !in ours }.forEach { a -> leftAlone(a).let { (name, line) -> PartRow(name, line, divider = true, lead = { PartIcon(CalIcons.Bell) }) } }
            }
            SheetWords("Notes and everything else stay as they are.", Modifier.padding(horizontal = 2.dp, vertical = 12.dp), size = 12.5f)
        }
    }

    if (pickDay) TaskDatePicker(
        date,
        onPick = { d: LocalDate ->
            pickDay = false
            // All-day events are dates; the others keep their time on the clock and how long they last.
            if (was.allDay) { val days = ChronoUnit.DAYS.between(date, d); begin += days * DAY; end += days * DAY }
            else { begin = clockMoment(d.atStartOfDay(zone).toInstant().toEpochMilli(), minute, zone); end = begin + length }
        },
        onDismiss = { pickDay = false },
    )
    if (pickStart) TimeOfDayDialog("Starts at", minute, onConfirm = { pickStart = false; begin = clockMoment(day, it, zone); end = begin + length }, onDismiss = { pickStart = false })
    if (pickEnd) TimeOfDayDialog(
        "Ends at", CalendarModel.minuteOf(end, end, zone),
        onConfirm = { pickEnd = false; lengthTo(minute, it)?.let { d -> end = clockMoment(day, minute + d, zone) } }, onDismiss = { pickEnd = false },
    )
    listFor?.let { id ->
        ReminderSheet(
            listOf(title.trim(), clockWords(minute, is24)).filter { it.isNotEmpty() }.joinToString(", "), if (id == NEW) extra else leads[id] ?: ours.first { it.id == id }.minutes, begin, is24,
            onDone = { lead, usual -> if (id == NEW) extra = lead else leads = leads + (id to lead); if (usual) onUsual(lead); listFor = null },
            onDismiss = { listFor = null },
        )
    }
    if (asking) SheetDialog(
        title = "Save your changes?", message = "They’re not in ${source.name} yet.",
        onDismiss = { asking = false },
        primary = DialogAction("Save", { asking = false; onSave(change) }, enabled = canSave),
        secondary = DialogAction("Discard changes", { asking = false; onDismiss() }),
        dismissLabel = null,
    )
}

private const val NEW = -1L
private const val DAY = 86_400_000L

/** Under a time in the two boxes: the place, and the name too when that's what differs. */
private fun under(title: String, place: String, named: Boolean) = listOfNotNull(title.takeIf { named }, place.takeIf { it.isNotBlank() }).joinToString(" · ")

@Composable
private fun PartIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) = Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))

@Composable
private fun PlaceField(place: String, onPlace: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    // Typing goes on from the end of what's there.
    var field by remember { mutableStateOf(TextFieldValue(place, TextRange(place.length))) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        PartIcon(CalIcons.Pin)
        Spacer(Modifier.width(12.dp))
        val style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Box(Modifier.weight(1f).height(44.dp), contentAlignment = Alignment.CenterStart) {
            if (place.isEmpty()) Text("Add a place", style = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))
            BasicTextField(
                field, { field = it; onPlace(it.text) }, singleLine = true, textStyle = style, cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Where" },
            )
        }
    }
}

/** One of two times side by side: outlined in ink when it counts, struck through when it's the old one. */
@Composable
private fun RowScope.Cell(name: String, time: String, line: String, strong: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.weight(1f).fillMaxHeight().clip(shape)
            .then(if (strong) Modifier.background(scheme.surface).border(1.5.dp, scheme.onSurface, shape) else Modifier.border(1.dp, scheme.outline, shape))
            .semantics(mergeDescendants = true) {}.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(name, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold), color = scheme.onSurfaceVariant)
        Text(
            time, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold, textDecoration = if (strong) null else TextDecoration.LineThrough),
            color = if (strong) scheme.onSurface else scheme.onSurfaceVariant,
        )
        if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = scheme.onSurfaceVariant)
    }
}

/** After dragging an event: events can be shared, so one tap confirms. */
@Composable
internal fun MoveEventSheet(
    source: CalendarSource, now: EventNow, day: Long, minute: Int, is24: Boolean, saving: Boolean, problem: SaveProblem?,
    overlaps: suspend (Long, Long) -> List<DayBlock>, onMove: (EventEdit) -> Unit, onDismiss: () -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val (begin, end) = movedTo(now, day, minute, zone)
    val present = remember { System.currentTimeMillis() }
    fun fits(lead: Int) = Lead.fit(lead, begin, present).let { if (it == Lead.NONE) lead else it }
    val leads = now.alerts.filter { it.ours && fits(it.minutes) != it.minutes }.associate { it.id to fits(it.minutes) }
    MeruSheet(onDismissRequest = onDismiss) {
        SheetBody(buttons = {
            PrimaryButton("Move to ${clockWords(minute, is24)}", { onMove(EventEdit(now.title, now.place, begin, end, leads)) }, enabled = !saving)
            QuietButton("Keep it at ${clockWords(CalendarModel.minuteOf(now.begin, now.begin, zone), is24)}", onDismiss)
        }) {
            Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                EventMark(source.color, 14.dp)
                Spacer(Modifier.width(8.dp))
                Text(source.name, style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SheetTitle("Move ${now.title.ifBlank { "this event" }}?", Modifier.padding(top = 4.dp, bottom = 14.dp))
            Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Cell("Now", rangeWords(now.begin, now.end, is24, zone), reminderAt(now.lead, now.begin, is24, zone), strong = false)
                Cell("New", rangeWords(begin, end, is24, zone), if (begin <= present) "It has already started" else reminderAt(fits(now.lead), begin, is24, zone), strong = true)
            }
            OverlapNote(begin, end, is24, canStill = false, overlaps)
            Problem(problem)
        }
    }
}
