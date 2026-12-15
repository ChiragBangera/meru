package com.chiraglabs.meru.ui.habits

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.data.clockRange
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.TimeOfDayDialog
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale

/** Words for Log time (board TimerLog), apart from the composable so they can be tested. */
internal object LogTimeText {
    /**
     * The verdict card: bold title and the line after it. [window] is today's
     * on-plan window (start, end minutes); null for a habit with no set time.
     */
    fun verdict(whenAt: LogWhen, start: Int, window: Pair<Int, Int>?, is24: Boolean): Pair<String, String> = when {
        whenAt == LogWhen.YESTERDAY -> "Logged later." to
            "Yesterday gets the minutes and a small history mark, so the record stays honest. Strength updates for both days."
        window == null -> "On plan." to "This habit has no set time, so any time counts."
        start in window.first..window.second -> "On plan." to
            "${clockWords(start, is24)} is inside your ${clockRange(window.first, window.second, is24)} window."
        start > window.second -> "Off plan, still counts." to
            "${clockWords(start, is24)} is after your window. It adds to today's total and strength."
        else -> "Off plan, still counts." to
            "${clockWords(start, is24)} is before your window. It adds to today's total and strength."
    }

    /** Where Earlier today starts: inside the window when it has passed, else before now. */
    fun earlierStart(window: Pair<Int, Int>?, now: Int, minutes: Int): Int = when {
        window != null && window.first + 15 <= now -> window.first + 15
        else -> (now - minutes - 30).coerceAtLeast(0)
    }
}

/**
 * Log time by hand (board TimerLog): minutes with − and + in fives and five
 * quick picks, when it happened (Just now, Earlier today, Yesterday) with
 * its start time, a card saying whether that's on plan, a note, and
 * "Log N min".
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun LogTimeSheet(
    title: String,
    goalMinutes: Int,
    /** Today's on-plan window, start and end minutes; null for any time. */
    window: Pair<Int, Int>?,
    meditation: Boolean,
    /** Saves [minutes] for a day (0 today, 1 yesterday) starting at a minute of that day, with a note. */
    onLog: (minutes: Int, daysAgo: Int, startMinute: Int, note: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val is24 = rememberIs24Hour()
    val now = remember { LocalTime.now().let { it.hour * 60 + it.minute } }
    var mins by rememberSaveable { mutableIntStateOf(goalMinutes.coerceIn(1, 360)) }
    var whenAt by rememberSaveable { mutableStateOf(LogWhen.EARLIER) }
    var earlier by rememberSaveable { mutableIntStateOf(LogTimeText.earlierStart(window, now, goalMinutes)) }
    var yesterdayAt by rememberSaveable { mutableIntStateOf(window?.first ?: now) }
    var picking by remember { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf("") }
    val start = when (whenAt) {
        LogWhen.NOW -> (now - mins).coerceAtLeast(0)
        LogWhen.EARLIER -> earlier
        LogWhen.YESTERDAY -> yesterdayAt
    }
    val startWords = when (whenAt) {
        LogWhen.YESTERDAY -> LocalDate.now().minusDays(1).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()) + " " + clockWords(start, is24)
        else -> clockWords(start, is24)
    }
    val (verdictTitle, verdictLine) = LogTimeText.verdict(whenAt, start, window, is24)
    val later = whenAt == LogWhen.YESTERDAY
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant

    MeruSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().imePadding().padding(start = 16.dp, end = 16.dp, bottom = 28.dp)) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Log time · $title",
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, fontWeight = FontWeight.ExtraBold),
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.Close, "Close", modifier = Modifier.size(20.dp))
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SheetRoundStep("−", "Five minutes less", enabled = mins > 1) { mins = (mins - 5).coerceAtLeast(1) }
                Column(Modifier.widthIn(min = 130.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$mins", style = MeruMono.numeral(52).copy(fontWeight = FontWeight.SemiBold, lineHeight = 56.sp, letterSpacing = (-2).sp))
                    Text("minutes", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold), color = ink2)
                }
                SheetRoundStep("+", "Five minutes more", enabled = mins < 360) { mins = (mins + 5).coerceAtMost(360) }
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                listOf(5, 10, 15, 20, 30).forEach { m -> SheetChip("${m}m", selected = m == mins, mono = true) { mins = m } }
            }

            SectionLabel("When")
            // Wraps at a large font on a narrow phone instead of breaking "Yesterday".
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(LogWhen.NOW to "Just now", LogWhen.EARLIER to "Earlier today", LogWhen.YESTERDAY to "Yesterday").forEach { (w, label) ->
                    SheetChip(label, selected = whenAt == w) { whenAt = w }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Started at", style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold), color = ink2, modifier = Modifier.weight(1f))
                Box(
                    Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(enabled = whenAt != LogWhen.NOW, role = Role.Button, onClickLabel = "Change the start time") { picking = true }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(startWords, style = MeruMono.kicker.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp))
                }
            }
            val cardShape = RoundedCornerShape(16.dp)
            Row(
                Modifier
                    .padding(top = 12.dp)
                    .fillMaxWidth()
                    .elevation(Elevation.E1, cardShape)
                    .clip(cardShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .semantics(mergeDescendants = true) {},
            ) {
                Box(
                    Modifier
                        .padding(top = 1.dp)
                        .size(20.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (later) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.tertiaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (later) Icons.Rounded.History else Icons.Rounded.Check,
                        contentDescription = null,
                        tint = if (later) ink2 else if (isDarkScheme) InkSaffron.SaffronLight else InkSaffron.SaffronText,
                        modifier = Modifier.size(13.dp),
                    )
                }
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)) { append(verdictTitle) }
                        append(" ")
                        append(verdictLine)
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                    color = ink2,
                    modifier = Modifier.padding(start = 10.dp),
                )
            }

            SectionLabel("Note")
            SheetNoteField(note, onChange = { note = it }, placeholder = if (meditation) "Sat after breakfast, no timer" else "After work, no timer")

            PrimaryButton(
                text = "Log $mins min",
                onClick = { onLog(mins, if (later) 1 else 0, start, note.trim()); onDismiss() },
                modifier = Modifier.padding(top = 20.dp),
            )
        }
    }

    if (picking) {
        TimeOfDayDialog(
            title = if (whenAt == LogWhen.YESTERDAY) "Yesterday" else "Earlier today",
            initialMinutes = start,
            onConfirm = { m ->
                if (whenAt == LogWhen.YESTERDAY) yesterdayAt = m else earlier = m.coerceAtMost(now)
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp),
        modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 10.dp),
    )
}
