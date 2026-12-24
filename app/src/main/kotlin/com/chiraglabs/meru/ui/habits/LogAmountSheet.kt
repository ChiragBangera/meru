package com.chiraglabs.meru.ui.habits

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.chiraglabs.meru.ui.components.offerUndo
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.CountEventSource
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.pacedDoses
import com.chiraglabs.meru.ui.components.HabitIcon
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.components.MeruSegmented
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.TimeOfDayDialog
import com.chiraglabs.meru.ui.components.formatDate
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.habitAccent
import com.chiraglabs.meru.ui.theme.isDarkScheme
import kotlinx.coroutines.launch
import java.time.LocalTime

/**
 * Log an amount (board LogAmount), for count habits: Add or Deduct, the big
 * signed number with ±, four quick amounts, when it counts (Just now /
 * Earlier today / Yesterday), a note, and a way to an older day. A deduction
 * stays in the log as a correction.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogAmountSheet(
    habitId: Long,
    deduct: Boolean = false,
    onOlderDay: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val repo = (LocalContext.current.applicationContext as? MeruApp)?.repository ?: return
    val habits by remember { repo.habits }.collectAsState(initial = null)
    val completions by remember { repo.completions }.collectAsState(initial = emptyList())
    val events by remember { repo.countEvents }.collectAsState(initial = emptyList())
    val habit = habits?.firstOrNull { it.id == habitId } ?: return
    val scope = rememberCoroutineScope()
    val snackbar = com.chiraglabs.meru.ui.components.LocalSnackbarHost.current
    val is24 = rememberIs24Hour()
    val accent = habitAccent(habit)

    val today = Schedule.startOfDayMillis(System.currentTimeMillis())
    val yesterday = today - 86_400_000L
    val nowMinute = LocalTime.now().let { it.hour * 60 + it.minute }
    val accumulating = habit.isAccumulating
    val goal = maxOf(habit.target, 1.0)
    val unit = (if (accumulating) habit.unitLabel ?: habit.unit else habit.unit).trim()
    val doses = remember(habit) { pacedDoses(habit) }

    // Add starts on the next planned dose (or the pace step), Deduct on one.
    val addStart = LogAmountText.nextDose(doses, nowMinute)?.second
        ?: com.chiraglabs.meru.data.getHabitPaceStep(habit).toInt().coerceAtLeast(1)
    var add by rememberSaveable { mutableStateOf(!deduct) }
    var n by rememberSaveable { mutableIntStateOf(if (deduct) 1 else addStart) }
    var whenAt by rememberSaveable { mutableStateOf(LogWhen.NOW) }
    var earlierMinute by rememberSaveable { mutableIntStateOf(((nowMinute - 120) / 30 * 30).coerceAtLeast(0)) }
    var pickEarlier by remember { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf("") }

    // Now, after midnight, may still be last night.
    val now by androidx.compose.runtime.produceState(today, habit) { value = repo.logDay(habit).day }
    val day = when (whenAt) { LogWhen.NOW -> now; LogWhen.EARLIER -> today; LogWhen.YESTERDAY -> yesterday }
    val current = if (accumulating) {
        events.filter { it.habitId == habitId && it.day == day }.sumOf { it.amount }.coerceAtLeast(0.0)
    } else {
        completions.firstOrNull { it.habitId == habitId && it.day == day }?.value ?: 0.0
    }
    val max = if (add) 999 else current.toInt()
    val amount = n.coerceAtMost(max)
    val after = if (add) current + amount else (current - amount).coerceAtLeast(0.0)
    val yesterdayWords = formatDate(yesterday)

    fun save() {
        if (amount <= 0) return
        val at = when (whenAt) {
            LogWhen.NOW -> System.currentTimeMillis()
            LogWhen.EARLIER -> today + earlierMinute * 60_000L
            LogWhen.YESTERDAY -> yesterday + nowMinute * 60_000L
        }
        val v = amount.toDouble()
        val sign = if (add) "+" else "−"
        val message = "$sign${Schedule.formatAmount(v)} ${LogAmountText.unitWord(unit, amount)}".trimEnd() + (if (whenAt == LogWhen.NOW && day != today) " for yesterday" else "") +
            if (accumulating) " · ${habit.title}" else " · ${Schedule.formatAmount(after)} of ${Schedule.formatAmount(goal)}"
        scope.launch {
            when {
                add && accumulating -> repo.addCountEvent(habitId, v, CountEventSource.MANUAL, note, day, at = at)
                add -> repo.addEffort(habit, day, v, note, at)
                accumulating -> repo.logCountCorrection(habitId, -v, note, day)
                else -> repo.deductCount(habit, day, v, note)
            }
            snackbar.offerUndo(message) {
                when {
                    add && accumulating -> repo.logCountCorrection(habitId, -v, day = day)
                    add -> repo.removeEffort(habit, day, v)
                    accumulating -> repo.logCountCorrection(habitId, v, day = day)
                    else -> repo.addEffort(habit, day, v, source = CountEventSource.CORRECTION)
                }
            }
            onDismiss()
        }
    }

    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val numberColor = when {
        !add -> MaterialTheme.colorScheme.error
        isDarkScheme -> accent.main
        else -> accent.onContainer
    }

    MeruSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().imePadding().padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(accent.container), contentAlignment = Alignment.Center) {
                    HabitIcon(habit.icon, tint = accent.main, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        habit.title,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, fontWeight = FontWeight.ExtraBold),
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        LogAmountText.subtitle(current, goal.takeIf { !accumulating }, after, day != today),
                        style = MeruMono.kicker.copy(fontSize = 12.sp, letterSpacing = 0.sp),
                        color = ink2,
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(44.dp).padding(start = 0.dp)) {
                    Icon(Icons.Rounded.Close, "Close", modifier = Modifier.size(20.dp))
                }
            }

            MeruSegmented(
                options = listOf(true, false),
                selectedOption = add,
                onSelect = { a -> add = a; n = if (a) addStart else 1 },
                labelProvider = { if (it) "Add" else "Deduct" },
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            )

            Row(
                Modifier.fillMaxWidth().padding(top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SheetRoundStep("−", "One fewer", enabled = amount > 1) { n = (amount - 1).coerceAtLeast(1) }
                Column(
                    Modifier.widthIn(min = 110.dp).semantics(mergeDescendants = true) {},
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        (if (add) "+" else "−") + amount,
                        style = MeruMono.numeral(52).copy(fontWeight = FontWeight.SemiBold, lineHeight = 56.sp, letterSpacing = (-2).sp),
                        color = numberColor,
                    )
                    Text(
                        LogAmountText.unitWord(unit, amount),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                        color = ink2,
                    )
                }
                SheetRoundStep("+", "One more", enabled = amount < max) { n = (amount + 1).coerceAtMost(max) }
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            ) {
                LogAmountText.quickAmounts(goal, accumulating).forEach { v ->
                    SheetChip(
                        label = (if (add) "+" else "−") + v,
                        selected = v == amount,
                        enabled = v <= max,
                        mono = true,
                    ) { n = v }
                }
            }
            Text(
                LogAmountText.hint(add, accumulating, doses, current, goal, nowMinute, unit, is24, yesterday = day != today),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                color = ink2,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 34.dp),
            )

            // Wraps at a large font on a narrow phone instead of breaking "Yesterday".
            androidx.compose.foundation.layout.FlowRow(
                Modifier.fillMaxWidth().padding(top = 10.dp).semantics { contentDescription = "When" },
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(LogWhen.NOW to "Just now", LogWhen.EARLIER to "Earlier today", LogWhen.YESTERDAY to "Yesterday").forEach { (w, label) ->
                    SheetChip(label, selected = whenAt == w) {
                        if (w == LogWhen.EARLIER) pickEarlier = true
                        whenAt = w
                    }
                }
            }
            Text(
                LogAmountText.whenNote(add, whenAt, amount, after, doses, nowMinute, earlierMinute, yesterdayWords, is24, lastNight = whenAt == LogWhen.NOW && day != today),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = ink2,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )

            SheetNoteField(note, onChange = { note = it })

            PrimaryButton(
                text = LogAmountText.cta(add, amount, unit),
                onClick = ::save,
                enabled = amount > 0,
                modifier = Modifier.padding(top = 16.dp),
            )
            // Backfill has no lifetime counts, so they get no older-day link.
            if (onOlderDay != null && !accumulating) {
                Text(
                    "An older day? Fix it from history",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold),
                    color = ink2,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { onOlderDay() }
                        .padding(top = 11.dp),
                )
            }
        }
    }

    if (pickEarlier) {
        TimeOfDayDialog(
            title = "Earlier today",
            initialMinutes = earlierMinute,
            onConfirm = { m -> earlierMinute = m.coerceAtMost(nowMinute); pickEarlier = false },
            onDismiss = { pickEarlier = false },
        )
    }
}

@Composable
internal fun SheetRoundStep(symbol: String, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(56.dp)
            .elevation(Elevation.E1, CircleShape)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label }
            .alpha(if (enabled) 1f else 0.35f),
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp, fontWeight = FontWeight.ExtraBold))
    }
}

private val ChipShape = RoundedCornerShape(17.dp)

/** The sheet's chips: ink when picked, a white card when not. */
@Composable
internal fun SheetChip(label: String, selected: Boolean, enabled: Boolean = true, mono: Boolean = false, onClick: () -> Unit) {
    val base = if (mono) MeruMono.kicker.copy(letterSpacing = 0.sp) else MaterialTheme.typography.labelLarge
    Box(
        Modifier
            .alpha(if (enabled) 1f else 0.35f)
            .then(if (selected) Modifier else Modifier.elevation(Elevation.E1, ChipShape))
            .clip(ChipShape)
            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .height(34.dp)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = base.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold),
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
internal fun SheetNoteField(value: String, onChange: (String) -> Unit, placeholder: String = "Note, e.g. after the run") {
    val shape = RoundedCornerShape(16.dp)
    val style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
    BasicTextField(
        value = value,
        onValueChange = { onChange(it.take(120)) },
        singleLine = true,
        textStyle = style,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        modifier = Modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .semantics { contentDescription = "Note" },
        decorationBox = { inner ->
            Box(Modifier.height(48.dp).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(placeholder, style = style, color = com.chiraglabs.meru.ui.theme.Roles.ink3)
                inner()
            }
        },
    )
}
