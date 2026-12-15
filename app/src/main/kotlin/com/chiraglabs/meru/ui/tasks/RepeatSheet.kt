package com.chiraglabs.meru.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.text.KeyboardOptions
import com.chiraglabs.meru.data.RepeatParser
import com.chiraglabs.meru.data.TaskRepeat
import com.chiraglabs.meru.ui.components.DialogAction
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.components.MeruSegmented
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.MeruStepper
import com.chiraglabs.meru.ui.components.SheetDialog
import com.chiraglabs.meru.ui.components.TimeOfDayDialog
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// ── The form, pure ──────────────────────────────────────────────────────

enum class RepeatPreset(val label: String) {
    DAILY("Daily"), WEEKDAYS("Weekdays"), WEEKLY("Weekly"), MONTHLY("Monthly"), YEARLY("Yearly"), CUSTOM("Custom"),
}

enum class RepeatUnit(val one: String, val many: String) {
    DAYS("day", "days"), WEEKS("week", "weeks"), MONTHS("month", "months"), YEARS("year", "years");

    fun words(n: Int) = if (n == 1) one else many
}

enum class RepeatEnds { NEVER, ON_DATE, AFTER_TIMES }

/**
 * The REPEAT card's choices (Recurring board), turned into a [TaskRepeat]
 * and back. Pure and JVM-tested (RepeatFormTest).
 */
data class RepeatForm(
    val afterFinish: Boolean = false,
    val preset: RepeatPreset = RepeatPreset.WEEKLY,
    /** Custom's "Every N". */
    val interval: Int = 2,
    val unit: RepeatUnit = RepeatUnit.WEEKS,
    val days: List<DayOfWeek> = listOf(DayOfWeek.MONDAY),
    val monthDay: Int = 1,
    val month: Int = 1,
    val ends: RepeatEnds = RepeatEnds.NEVER,
    val until: LocalDate? = null,
    val count: Int = 10,
    /** After I finish: N days or weeks. */
    val afterN: Int = 3,
    val afterWeeks: Boolean = false,
) {
    fun toRepeat(): TaskRepeat {
        if (afterFinish) return TaskRepeat(TaskRepeat.Freq.AFTER, afterDays = afterN * if (afterWeeks) 7 else 1)
        val u = if (ends == RepeatEnds.ON_DATE) until else null
        val c = if (ends == RepeatEnds.AFTER_TIMES) count else null
        val r = when (preset) {
            RepeatPreset.DAILY -> TaskRepeat(TaskRepeat.Freq.DAILY)
            RepeatPreset.WEEKDAYS -> TaskRepeat(TaskRepeat.Freq.WEEKLY, days = TaskRepeat.WEEKDAYS)
            RepeatPreset.WEEKLY -> TaskRepeat(TaskRepeat.Freq.WEEKLY, days = days)
            RepeatPreset.MONTHLY -> TaskRepeat(TaskRepeat.Freq.MONTHLY, monthDay = monthDay)
            RepeatPreset.YEARLY -> TaskRepeat(TaskRepeat.Freq.YEARLY, month = month, monthDay = monthDay)
            RepeatPreset.CUSTOM -> when (unit) {
                RepeatUnit.DAYS -> TaskRepeat(TaskRepeat.Freq.DAILY, interval = interval)
                RepeatUnit.WEEKS -> TaskRepeat(TaskRepeat.Freq.WEEKLY, interval = interval, days = days)
                RepeatUnit.MONTHS -> TaskRepeat(TaskRepeat.Freq.MONTHLY, interval = interval, monthDay = monthDay)
                RepeatUnit.YEARS -> TaskRepeat(TaskRepeat.Freq.YEARLY, interval = interval, month = month, monthDay = monthDay)
            }
        }
        return r.copy(until = u, count = c)
    }

    companion object {
        /** [base] fills what the repeat leaves open: its weekday, day of the month, month. */
        fun of(r: TaskRepeat?, base: LocalDate): RepeatForm {
            val blank = RepeatForm(days = listOf(base.dayOfWeek), monthDay = base.dayOfMonth, month = base.monthValue)
            if (r == null) return blank
            val ends = blank.copy(
                ends = when {
                    r.until != null -> RepeatEnds.ON_DATE
                    r.count != null -> RepeatEnds.AFTER_TIMES
                    else -> RepeatEnds.NEVER
                },
                until = r.until,
                count = r.count ?: blank.count,
                days = r.days.ifEmpty { blank.days },
                monthDay = r.monthDay ?: blank.monthDay,
                month = r.month ?: blank.month,
            )
            return when (r.freq) {
                TaskRepeat.Freq.AFTER -> {
                    val n = r.afterDays ?: 1
                    val weeks = n >= 7 && n % 7 == 0
                    blank.copy(afterFinish = true, afterN = if (weeks) n / 7 else n, afterWeeks = weeks)
                }
                TaskRepeat.Freq.DAILY -> if (r.interval == 1) ends.copy(preset = RepeatPreset.DAILY)
                else ends.copy(preset = RepeatPreset.CUSTOM, interval = r.interval, unit = RepeatUnit.DAYS)
                TaskRepeat.Freq.WEEKLY -> when {
                    r.interval == 1 && r.days == TaskRepeat.WEEKDAYS -> ends.copy(preset = RepeatPreset.WEEKDAYS)
                    r.interval == 1 -> ends.copy(preset = RepeatPreset.WEEKLY)
                    else -> ends.copy(preset = RepeatPreset.CUSTOM, interval = r.interval, unit = RepeatUnit.WEEKS)
                }
                TaskRepeat.Freq.MONTHLY -> if (r.interval == 1) ends.copy(preset = RepeatPreset.MONTHLY)
                else ends.copy(preset = RepeatPreset.CUSTOM, interval = r.interval, unit = RepeatUnit.MONTHS)
                TaskRepeat.Freq.YEARLY -> if (r.interval == 1) ends.copy(preset = RepeatPreset.YEARLY)
                else ends.copy(preset = RepeatPreset.CUSTOM, interval = r.interval, unit = RepeatUnit.YEARS)
            }
        }
    }
}

// ── The sheet ───────────────────────────────────────────────────────────

/**
 * Recurring board. From Quick add ([typed] set) it is "New task": the typed
 * line on top, what was understood under it with Keep as text, the REPEAT
 * card and "Add repeating task". From Edit task it is "Repeat", returns the
 * repeat to the editor with Done, and can stop the task repeating.
 */
@Composable
fun RepeatSheet(
    draft: TaskDraft,
    typed: String? = null,
    onDone: (TaskDraft) -> Unit,
    onDismiss: () -> Unit,
) {
    val is24 = rememberIs24Hour()
    val today = LocalDate.now()
    val base = draft.day ?: today
    var text by remember { mutableStateOf(typed.orEmpty()) }
    var keep by remember { mutableStateOf(false) }
    var form by remember { mutableStateOf(RepeatForm.of(draft.repeat, base)) }
    var minute by remember { mutableStateOf(draft.minute) }
    var touched by remember { mutableStateOf(draft.repeat == null) }
    val read = if (typed != null && !keep) remember(text) { RepeatParser.parse(text) } else null

    // A repeat typed into the line fills the card.
    LaunchedEffect(read?.repeat, read?.minute) {
        if (read != null) {
            form = RepeatForm.of(read.repeat, base)
            read.minute?.let { minute = it }
            touched = true
        }
    }

    val repeat = form.toRepeat()
    val first = if (touched) QuickRead.firstDue(repeat, minute, LocalDateTime.now()) else base

    fun result() = draft.copy(
        title = if (typed != null) read?.title ?: (if (text == typed) draft.title else text.trim()) else draft.title,
        repeat = repeat,
        minute = minute,
        day = if (repeat.freq == TaskRepeat.Freq.AFTER) draft.day ?: today else first,
    )

    var pickTime by remember { mutableStateOf(false) }
    var pickUntil by remember { mutableStateOf(false) }
    var pickCount by remember { mutableStateOf(false) }
    var pickYearly by remember { mutableStateOf(false) }

    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val saffronText = if (isDarkScheme) InkSaffron.SaffronLight else InkSaffron.SaffronText
    val paper = MaterialTheme.colorScheme.background

    MeruSheet(onDismissRequest = onDismiss) {
        Box(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 100.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (typed != null) "New task" else "Repeat",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.ExtraBold),
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = ink2, modifier = Modifier.size(22.dp))
                    }
                }

                if (typed != null) {
                    val shape = RoundedCornerShape(16.dp)
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it; keep = false },
                        textStyle = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier
                            .padding(start = 16.dp, end = 16.dp, top = 8.dp)
                            .fillMaxWidth()
                            .elevation(Elevation.E2, shape)
                            .clip(shape)
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .semantics { contentDescription = "Task" },
                    )
                    if (read != null) {
                        Row(
                            Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(TaskIcons.Repeat, null, tint = saffronText, modifier = Modifier.size(14.dp))
                            Text(
                                "Understood: " + TaskWords.understood(read.repeat, read.minute, is24),
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                                color = saffronText,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                Modifier
                                    .heightIn(min = 32.dp)
                                    .clickable(role = Role.Button) { keep = true }
                                    .padding(horizontal = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "Keep as text",
                                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline),
                                )
                            }
                        }
                    }
                }

                Text(
                    "REPEAT",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp),
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
                )
                val card = RoundedCornerShape(20.dp)
                Column(
                    Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxWidth()
                        .elevation(Elevation.E1, card)
                        .clip(card)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(14.dp),
                ) {
                    MeruSegmented(
                        options = listOf(false, true),
                        selectedOption = form.afterFinish,
                        onSelect = { form = form.copy(afterFinish = it); touched = true },
                        labelProvider = { if (it) "After I finish" else "On a schedule" },
                        height = 42.dp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!form.afterFinish) {
                        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            RepeatPreset.entries.chunked(3).forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    row.forEach { p ->
                                        SunkenChip(p.label, form.preset == p, Modifier.weight(1f)) { form = form.copy(preset = p); touched = true }
                                    }
                                }
                            }
                        }
                    }
                    Column(Modifier.padding(top = 12.dp)) {
                        com.chiraglabs.meru.ui.components.Hairline()
                        if (form.afterFinish) {
                            FormRow("Every") {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    MeruStepper(form.afterN, { form = form.copy(afterN = it); touched = true }, range = 1..99, modifier = Modifier.width(120.dp))
                                    ValuePill(
                                        value = if (form.afterWeeks) RepeatUnit.WEEKS.words(form.afterN) else RepeatUnit.DAYS.words(form.afterN),
                                        contentLabel = "Change unit",
                                        mono = false,
                                        options = listOf(false, true),
                                        optionLabel = { if (it) "weeks" else "days" },
                                        onOption = { form = form.copy(afterWeeks = it); touched = true },
                                    )
                                }
                            }
                        } else {
                            val p = form.preset
                            if (p == RepeatPreset.CUSTOM) {
                                FormRow("Every") {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        MeruStepper(form.interval, { form = form.copy(interval = it); touched = true }, range = 1..99, modifier = Modifier.width(120.dp))
                                        ValuePill(
                                            value = form.unit.words(form.interval),
                                            contentLabel = "Change unit",
                                            mono = false,
                                            options = RepeatUnit.entries,
                                            optionLabel = { it.many },
                                            onOption = { form = form.copy(unit = it); touched = true },
                                        )
                                    }
                                }
                            }
                            val unit = when (p) {
                                RepeatPreset.WEEKLY -> RepeatUnit.WEEKS
                                RepeatPreset.MONTHLY -> RepeatUnit.MONTHS
                                RepeatPreset.YEARLY -> RepeatUnit.YEARS
                                RepeatPreset.CUSTOM -> form.unit
                                else -> null
                            }
                            when (unit) {
                                RepeatUnit.WEEKS -> FormRow("On") {
                                    DayToggles(form.days) { form = form.copy(days = it); touched = true }
                                }
                                RepeatUnit.MONTHS -> FormRow("On day") {
                                    ValuePill(
                                        value = "${form.monthDay}",
                                        contentLabel = "Change day of the month",
                                        options = (1..31).toList(),
                                        optionLabel = { if (it >= 29) "$it (or the month's last day)" else "$it" },
                                        onOption = { form = form.copy(monthDay = it); touched = true },
                                    )
                                }
                                RepeatUnit.YEARS -> FormRow("On") {
                                    ValuePill<Unit>(
                                        value = java.time.Month.of(form.month).getDisplayName(java.time.format.TextStyle.SHORT, Locale.US) + " ${form.monthDay}",
                                        contentLabel = "Change date",
                                        onClick = { pickYearly = true },
                                    )
                                }
                                else -> Unit
                            }
                        }
                        FormRow("At", last = form.afterFinish) {
                            ValuePill(
                                value = minute?.let { TaskWords.clock(it, is24) } ?: "All day",
                                contentLabel = "Change time",
                                options = listOf<Int?>(null) + TaskWords.TIMES + listOf(-1),
                                optionLabel = { m -> when (m) { null -> "All day"; -1 -> "Other time…"; else -> TaskWords.clock(m, is24) } },
                                onOption = { m -> if (m == -1) pickTime = true else { minute = m; touched = true } },
                            )
                        }
                        if (!form.afterFinish) {
                            FormRow("Ends", last = true) {
                                ValuePill(
                                    value = when (form.ends) {
                                        RepeatEnds.NEVER -> "Keeps coming back"
                                        RepeatEnds.ON_DATE -> form.until?.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)) ?: "Keeps coming back"
                                        RepeatEnds.AFTER_TIMES -> "After ${form.count} times"
                                    },
                                    contentLabel = "Change when it ends",
                                    mono = false,
                                    options = RepeatEnds.entries,
                                    optionLabel = { when (it) { RepeatEnds.NEVER -> "Keeps coming back"; RepeatEnds.ON_DATE -> "On a date…"; RepeatEnds.AFTER_TIMES -> "After a number of times…" } },
                                    onOption = {
                                        when (it) {
                                            RepeatEnds.NEVER -> form = form.copy(ends = RepeatEnds.NEVER)
                                            RepeatEnds.ON_DATE -> pickUntil = true
                                            RepeatEnds.AFTER_TIMES -> pickCount = true
                                        }
                                    },
                                )
                            }
                        }
                    }
                    val note = RoundedCornerShape(12.dp)
                    Box(
                        Modifier
                            .padding(top = 8.dp)
                            .fillMaxWidth()
                            .clip(note)
                            .background(paper)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        val small = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp)
                        Text(
                            buildAnnotatedString {
                                if (form.afterFinish) {
                                    withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)) { append("Next one: ") }
                                    append(repeat.words().removeSuffix(" after I finish") + " after you tick it off")
                                } else {
                                    val next = repeat.upcoming(first, maxOf(first, today), 3)
                                    withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)) {
                                        append(if (next.size == 1) "Next one: " else "Next ${listOf("", "one", "two", "three")[next.size.coerceIn(1, 3)]}: ")
                                    }
                                    withStyle(SpanStyle(fontFamily = com.chiraglabs.meru.ui.theme.MeruMono.kicker.fontFamily, fontWeight = FontWeight.SemiBold)) {
                                        append(if (next.isEmpty()) "none, it has ended" else TaskWords.nextThree(next))
                                    }
                                }
                            },
                            style = small,
                            color = ink2,
                        )
                    }
                }

                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)) { append("After I finish") }
                        append(" counts from the day you tick it off, for things like watering plants or a haircut every six weeks.")
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                    color = ink2,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
                )
                if (typed == null && draft.repeat != null) {
                    Box(
                        Modifier
                            .padding(top = 12.dp)
                            .fillMaxWidth()
                            .height(48.dp)
                            .clickable(role = Role.Button) { onDone(draft.copy(repeat = null)) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "Stop repeating",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold),
                            color = if (isDarkScheme) InkSaffron.DangerDark else InkSaffron.Danger,
                        )
                    }
                }
            }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(0f to paper.copy(alpha = 0f), 0.3f to paper))
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
            ) {
                val title = result().title
                PrimaryButton(
                    if (typed != null) "Add repeating task" else "Done",
                    { onDone(result()) },
                    enabled = typed == null || title.isNotBlank(),
                )
            }
        }
    }

    if (pickTime) {
        TimeOfDayDialog(
            title = "At",
            initialMinutes = minute ?: 18 * 60,
            onConfirm = { minute = it; touched = true; pickTime = false },
            onDismiss = { pickTime = false },
        )
    }
    if (pickUntil) {
        TaskDatePicker(form.until ?: first.plusMonths(3), { form = form.copy(ends = RepeatEnds.ON_DATE, until = it); touched = true }, { pickUntil = false })
    }
    if (pickYearly) {
        TaskDatePicker(LocalDate.of(today.year, form.month, form.monthDay.coerceAtMost(28)), {
            form = form.copy(month = it.monthValue, monthDay = it.dayOfMonth)
            touched = true
        }, { pickYearly = false })
    }
    if (pickCount) {
        var n by remember { mutableStateOf(form.count) }
        SheetDialog(
            title = "Ends after",
            onDismiss = { pickCount = false },
            primary = DialogAction("Set", {
                form = form.copy(ends = RepeatEnds.AFTER_TIMES, count = n)
                touched = true
                pickCount = false
            }),
        ) {
            MeruStepper(n, { n = it }, range = 1..365, unitLabel = if (n == 1) "time" else "times", modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Recurring's choice chip: sunken when off, ink when on, 36 dp, 18 radius. */
@Composable
private fun SunkenChip(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .height(36.dp)
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        val style = MaterialTheme.typography.labelLarge.copy(
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Bold,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        )
        BasicText(label, style = style, maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = style.fontSize))
    }
}

/** M T W T F S S; one always stays on. */
@Composable
private fun DayToggles(days: List<DayOfWeek>, onChange: (List<DayOfWeek>) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        DayOfWeek.entries.forEach { d ->
            val on = d in days
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .toggleable(value = on, role = Role.Checkbox) {
                        val next = if (on) days - d else days + d
                        if (next.isNotEmpty()) onChange(next.sortedBy { it.value })
                    }
                    .semantics { contentDescription = d.getDisplayName(java.time.format.TextStyle.FULL, Locale.US) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    d.getDisplayName(java.time.format.TextStyle.NARROW, Locale.US),
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold),
                    color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}
