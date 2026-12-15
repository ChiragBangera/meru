package com.chiraglabs.meru.ui.habits

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.NUDGE_FIRM
import com.chiraglabs.meru.data.NUDGE_NORMAL
import com.chiraglabs.meru.data.NUDGE_QUIET
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.meru.MeruPrefs
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.components.MeruSegmented
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme

/** Whether Meru has the reminders: then How Meru nudges stands in for Reminder. */
@Composable
fun rememberMeruOn(): Boolean {
    val context = LocalContext.current
    val on by remember { MeruPrefs(context).on }.collectAsState(initial = MeruPrefs.isOnNow(context))
    return on
}

/** Words for How Meru nudges (plan canvas HabitNudge). */
internal object NudgeWords {
    val options = listOf(NUDGE_QUIET, NUDGE_NORMAL, NUDGE_FIRM)

    fun title(n: Int) = when (n) {
        NUDGE_QUIET -> "Quiet"
        NUDGE_FIRM -> "Firm"
        else -> "Normal"
    }

    /** Paced habits never peek per dose; only when 2 behind. */
    private fun paced(d: HabitDraft) = d.reminder == ReminderStyle.PACED && d.canPace

    private fun notYet(d: HabitDraft) = if (d.isTime) "if not started" else "if not done"

    /** The row's line: "Peeks at 6:40 if not started · no sound". */
    fun row(d: HabitDraft, peek: Int, is24: Boolean): String = when (d.nudge) {
        NUDGE_QUIET -> "On the card, never peeks"
        NUDGE_FIRM -> if (paced(d)) "Peeks when 2 behind, even when Meru holds back · no sound"
        else "Peeks at ${clockWords(peek, is24)} even when Meru holds back · no sound"
        else -> if (paced(d)) "Peeks when 2 behind your pace · no sound"
        else "Peeks at ${clockWords(peek, is24)} ${notYet(d)} · no sound"
    }

    /** The sheet's three lines. */
    fun quiet() = "On the card, never peeks."

    fun normal(d: HabitDraft, peek: Int, is24: Boolean): String = when {
        paced(d) -> "Peeks only when you’re 2 or more behind your pace. Within your pace."
        d.planKind == PlanKind.ANYTIME -> "Peeks at ${clockWords(peek, is24)} ${notYet(d)}. Within your pace."
        d.planKind == PlanKind.CLOCK -> "Peeks at ${clockWords(peek, is24)}, as its window opens, ${notYet(d)}. Within your pace."
        else -> "Peeks at ${clockWords(peek, is24)}, ten minutes into its window, ${notYet(d)}. Within your pace."
    }

    fun firm() = "Peeks on time even when Meru is holding back, and leads the card until you act. For medicine."
}

/** When this draft peeks: its nudge time, as the old reminder would have rung. */
internal fun peekMinute(d: HabitDraft, base: HabitEntity, moments: List<MomentEntity>, others: List<HabitEntity>): Int =
    d.nudgeMinute(d.toHabit(base, moments, others), moments, others)

/** "MEDITATE · AFTER COFFEE, 6:30" */
internal fun nudgeKicker(d: HabitDraft, start: Int?, moments: List<MomentEntity>, others: List<HabitEntity>, is24: Boolean): String {
    val name = d.title.trim().ifEmpty { "This habit" }
    val whenWords = d.whenText(moments, others, is24)
    val at = if (start != null && d.planKind != PlanKind.CLOCK) ", " + clockWords(start, is24) else ""
    return "$name · $whenWords$at".uppercase()
}

/** Quiet, Normal, Firm: the segmented choice, then what each one does. */
@Composable
internal fun NudgeChoice(d: HabitDraft, onDraft: (HabitDraft) -> Unit, peek: Int, is24: Boolean, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        MeruSegmented(
            options = NudgeWords.options,
            selectedOption = d.nudge,
            onSelect = { onDraft(d.copy(nudge = it)) },
            labelProvider = NudgeWords::title,
            height = 52.dp,
            modifier = Modifier.fillMaxWidth(),
        )
        val shape = RoundedCornerShape(20.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .elevation(Elevation.E1, shape)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            NudgeLine("Quiet", NudgeWords.quiet())
            NudgeLine("Normal", NudgeWords.normal(d, peek, is24))
            NudgeLine("Firm", NudgeWords.firm())
        }
        Text(
            "None of them make a sound. With the card off, this row is Reminder again, as it was.",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NudgeLine(name: String, words: String) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            name,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.width(58.dp),
        )
        Text(
            words,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

/** Edit habit › How Meru nudges (plan canvas HabitNudge): a sheet over the page. */
@Composable
internal fun NudgeSheet(kicker: String, d: HabitDraft, onDraft: (HabitDraft) -> Unit, peek: Int, is24: Boolean, onDone: () -> Unit) {
    MeruSheet(onDismissRequest = onDone) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column {
                Text(
                    kicker,
                    style = MeruMono.kicker.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = if (isDarkScheme) InkSaffron.SaffronNowDark else InkSaffron.SaffronText,
                )
                Text(
                    "How Meru nudges it",
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 6.dp).semantics { heading() },
                )
            }
            NudgeChoice(d, onDraft, peek, is24)
            PrimaryButton("Done", onClick = onDone)
        }
    }
}
