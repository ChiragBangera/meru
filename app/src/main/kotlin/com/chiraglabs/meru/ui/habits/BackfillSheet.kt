package com.chiraglabs.meru.ui.habits

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.DayState
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.PlanScore
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.ui.components.Hairline
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.components.formatDate
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.theme.habitAccent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.chiraglabs.meru.data.PlanWindow
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Log or fix a past day (board Backfill): the date with "N days ago · N of N
 * kept", an "It was a rest day" card, every habit planned that day with
 * Missed | Kept or an amount stepper, and a fixed footer with the
 * logged-later note and "Save <weekday>". Days are picked from the habit
 * page's calendar (later the Calendar tab), so the sheet has no day arrows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackfillSheet(startDay: Long, onDismiss: () -> Unit) {
    val repo = (LocalContext.current.applicationContext as? MeruApp)?.repository ?: return
    // Null until loaded: the rows wait for every source, so a slow load never
    // shows a logged day as empty (and Save never writes those zeros back).
    val habits by remember { repo.habits }.collectAsState(initial = null)
    val completions by remember { repo.completions }.collectAsState(initial = null)
    val book by remember { repo.planBook }.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val is24 = rememberIs24Hour()
    val zone = ZoneId.systemDefault()
    val today = Schedule.startOfDayMillis(System.currentTimeMillis())
    val day = remember(startDay) { minOf(startDay, today - 86_400_000L) }
    val date = Instant.ofEpochMilli(day).atZone(zone).toLocalDate()

    val rows = remember(habits, book, completions, day) {
        val habits = habits ?: return@remember emptyList()
        val completions = completions ?: return@remember emptyList()
        val book = book ?: return@remember emptyList()
        habits
            .filter { !it.isAccumulating && Schedule.startOfDayMillis(it.createdAt) <= day }
            .mapNotNull { h ->
                val score = PlanScore.score(h, book, completions.filter { it.habitId == h.id }, emptyList(), today)
                val d = score.days.firstOrNull { it.day == day } ?: return@mapNotNull null
                if (d.state == DayState.UNPLANNED && d.amount <= 0) null else Triple(h, d, book.windowFor(h, day))
            }
            .sortedWith(compareBy({ it.third?.startMinute ?: Int.MAX_VALUE }, { it.first.title.lowercase() }))
    }
    // Only what the person changes; every other row shows what's saved.
    val edits = remember(day) { mutableStateMapOf<Long, Double>() }
    var rest by remember(day) { mutableStateOf<Boolean?>(null) }
    // A whole-day rest is stored without a habit; any id asks for it.
    val isRest = rest ?: (book?.isRestDay(-1L, day) ?: false)
    val loaded = habits != null && completions != null && book != null
    val keptCount = rows.count { (h, d, _) -> PlanScore.isKept(h, edits[h.id] ?: d.amount) }
    val ago = ChronoUnit.DAYS.between(date, Instant.ofEpochMilli(today).atZone(zone).toLocalDate())
    val weekday = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val paper = MaterialTheme.colorScheme.background

    MeruSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            formatDate(day),
                            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold),
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            (if (ago == 1L) "Yesterday" else "$ago days ago") + " · " + if (isRest) "Rest day" else "$keptCount of ${rows.size} kept",
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                            color = ink2,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = ink2, modifier = Modifier.size(22.dp))
                    }
                }

                val cardShape = RoundedCornerShape(16.dp)
                Row(
                    Modifier
                        .padding(start = 16.dp, end = 16.dp, top = 14.dp)
                        .fillMaxWidth()
                        .elevation(Elevation.E1, cardShape)
                        .clip(cardShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .toggleable(value = isRest, role = Role.Switch, onValueChange = { rest = it })
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("It was a rest day", style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold))
                        Text(
                            "Planned rest never lowers strength",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                            color = ink2,
                            modifier = Modifier.padding(top = 1.dp),
                        )
                    }
                    MeruSwitch(checked = isRest, onCheckedChange = null)
                }

                if (!loaded) {
                    Spacer(Modifier.height(120.dp))
                } else if (rows.isEmpty()) {
                    Text(
                        "Nothing was planned that day.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ink2,
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 16.dp),
                    )
                } else {
                    val listShape = RoundedCornerShape(20.dp)
                    Column(
                        Modifier
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
                            .fillMaxWidth()
                            .alpha(if (isRest) 0.4f else 1f)
                            .elevation(Elevation.E1, listShape)
                            .clip(listShape)
                            .background(MaterialTheme.colorScheme.surface),
                    ) {
                        rows.forEach { (h, d, window) ->
                            BackfillRow(h, edits[h.id] ?: d.amount, d.amount, d.startedAt, window, is24) { edits[h.id] = it }
                            Hairline()
                        }
                    }
                }
            }

            // Fixed footer: paper with a soft shadow cast upward over the list.
            val shadow = InkSaffron.Ink.copy(alpha = if (isDarkScheme) 0.30f else 0.06f)
            Column(
                Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        val h = 24.dp.toPx()
                        drawRect(
                            Brush.verticalGradient(listOf(shadow.copy(alpha = 0f), shadow), startY = -h, endY = 0f),
                            topLeft = Offset(0f, -h),
                            size = Size(size.width, h),
                        )
                    }
                    .background(paper)
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp),
            ) {
                Text(
                    "Entries you add later carry a small “logged later” mark, so the record stays honest.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                    color = ink2,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp),
                )
                val buttonShape = RoundedCornerShape(16.dp)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(buttonShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(enabled = loaded, role = Role.Button) {
                            val changed = edits.toMap()
                            scope.launch {
                                repo.backfillDay(day, isRest, changed)
                                onDismiss()
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Save $weekday",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold),
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun BackfillRow(
    h: HabitEntity,
    amount: Double,
    savedAmount: Double,
    startedAt: Long?,
    window: PlanWindow?,
    is24: Boolean,
    onAmount: (Double) -> Unit,
) {
    val accent = habitAccent(h)
    val goal = maxOf(h.target, 1.0)
    val minutes = h.trackingMode == TrackingMode.MINUTES.ordinal
    val isCheck = h.trackingMode == TrackingMode.DONE.ordinal
    val unit = if (minutes) "min" else h.unit.ifBlank { "times" }
    val sub = if (isCheck) {
        if (amount > 0) {
            // The saved start shows only while the row still says what was saved.
            val start = startedAt?.takeIf { savedAmount > 0 }?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()) }
            if (start == null) {
                "Kept"
            } else {
                val m = start.hour * 60 + start.minute
                "Kept ${clockWords(m, is24)}" + if (window != null && m !in window.startMinute..window.endMinute) " · off plan" else ""
            }
        } else {
            window?.let { "Planned ${clockWords(it.startMinute, is24)} · not logged" } ?: "Not logged"
        }
    } else {
        when {
            PlanScore.isKept(h, amount) -> "Kept · ${Schedule.formatAmount(amount)} $unit"
            PlanScore.isPart(h, amount) -> "Part done · bad-day minimum met"
            amount <= 0 -> "Not logged"
            else -> "${Schedule.formatAmount(amount)} of ${Schedule.formatAmount(goal)} $unit"
        }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 14.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(accent.main))
        Column(Modifier.weight(1f)) {
            Text(h.title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold))
            Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (isCheck) {
            MissedKept(kept = amount > 0, name = h.title) { onAmount(if (it) goal else 0.0) }
        } else {
            val step = if (minutes) 5 else 1
            val max = (goal * 2).toInt()
            val value = amount.toInt()
            AmountStepper(
                label = if (minutes) "${value}m" else "$value/${goal.toInt()}",
                spoken = "${h.title}, ${Schedule.formatAmount(amount)} of ${Schedule.formatAmount(goal)} $unit",
                less = if (step == 1) "Remove one from ${h.title}" else "Remove $step $unit from ${h.title}",
                more = if (step == 1) "Add one to ${h.title}" else "Add $step $unit to ${h.title}",
                onLess = { onAmount((value - step).coerceIn(0, max).toDouble()) },
                onMore = { onAmount((value + step).coerceIn(0, max).toDouble()) },
            )
        }
    }
}

private val WellShape = RoundedCornerShape(12.dp)
private val ThumbShape = RoundedCornerShape(9.dp)

/** Missed | Kept, 150 × 40 in a sunken well: Kept on is ink, Missed on is a lifted card. */
@Composable
private fun MissedKept(kept: Boolean, name: String, onKept: (Boolean) -> Unit) {
    Row(
        Modifier
            .width(150.dp)
            .height(40.dp)
            .clip(WellShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(4.dp)
            .selectableGroup(),
    ) {
        listOf(false, true).forEach { option ->
            val on = option == kept
            val bg = when {
                !on -> Color.Transparent
                option -> MaterialTheme.colorScheme.primary
                // Same lift as the segmented control: in dark a thumb is lighter than its well.
                isDarkScheme -> MaterialTheme.colorScheme.surfaceContainerHighest
                else -> MaterialTheme.colorScheme.surface
            }
            val fg = when {
                !on -> MaterialTheme.colorScheme.onSurfaceVariant
                option -> MaterialTheme.colorScheme.onPrimary
                else -> MaterialTheme.colorScheme.onSurface
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(if (on && !option) Modifier.elevation(Elevation.E1, ThumbShape) else Modifier)
                    .clip(ThumbShape)
                    .background(bg)
                    .selectable(selected = on, role = Role.RadioButton) { onKept(option) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (option) "Kept" else "Missed",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold),
                    color = fg,
                    // Said once, with the habit: "Journal kept, selected".
                    modifier = Modifier.semantics { contentDescription = "$name ${if (option) "kept" else "missed"}" },
                )
            }
        }
    }
}

/** − value +, 40 tall in a sunken well, value in mono ("20m", "6/8"). */
@Composable
private fun AmountStepper(label: String, spoken: String, less: String, more: String, onLess: () -> Unit, onMore: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .height(40.dp)
            .clip(WellShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp, 40.dp).clickable(role = Role.Button, onClick = onLess), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Remove, contentDescription = less, tint = ink, modifier = Modifier.size(16.dp))
        }
        Text(
            label,
            style = MeruMono.kicker.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
            color = ink,
            textAlign = TextAlign.Center,
            // "20/20" or "12m" reads badly; TalkBack hears "Read, 20 of 20 pages".
            modifier = Modifier.widthIn(min = 48.dp).semantics { contentDescription = spoken },
        )
        Box(Modifier.size(44.dp, 40.dp).clickable(role = Role.Button, onClick = onMore), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Add, contentDescription = more, tint = ink, modifier = Modifier.size(16.dp))
        }
    }
}
