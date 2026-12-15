package com.chiraglabs.meru.ui.focus

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.settings.SettingsStore
import com.chiraglabs.meru.settings.TimerChimeOption
import com.chiraglabs.meru.timer.TimerChimePlayer
import com.chiraglabs.meru.timer.TimerChoice
import com.chiraglabs.meru.timer.TimerChoiceStore
import com.chiraglabs.meru.ui.components.HabitIcon
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.habitAccent
import com.chiraglabs.meru.ui.theme.isDarkScheme
import kotlinx.coroutines.launch

/** The order the chime button steps through (TimerStart board). */
private val ChimeOrder = listOf(
    TimerChimeOption.ZEN_BELL,
    TimerChimeOption.SINGING_BOWL,
    TimerChimeOption.CALM_HARP,
    TimerChimeOption.SYSTEM,
    TimerChimeOption.NONE,
)

/**
 * Start options (TimerStart board): Goal, Open or Custom; chime, vibrate and
 * Do Not Disturb; log by hand or stretch today's goal; then Start. The choice
 * is remembered per habit, so the dial starts the same way next time.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TimerStartSheet(
    habit: HabitEntity,
    /** Today's goal in minutes, with any stretch. */
    goalMinutes: Double,
    doneMinutes: Double,
    /** "after coffee", or null. */
    planWords: String?,
    settings: SettingsStore,
    onStart: (limitSeconds: Int?) -> Unit,
    onLogByHand: () -> Unit,
    onExtendGoal: (newGoalMinutes: Double) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val choices = remember { TimerChoiceStore(context) }
    var mode by rememberSaveable { mutableStateOf(TimerChoice.Mode.GOAL) }
    var custom by rememberSaveable { mutableIntStateOf(25) }
    LaunchedEffect(habit.id) {
        choices.choiceFor(habit.id)?.let { c ->
            mode = c.mode
            c.presetMinutes?.let { custom = it }
        }
    }
    val chime by remember { settings.timerChimeOption }.collectAsStateWithLifecycle(initialValue = TimerChimeOption.SINGING_BOWL)
    val vibrate by remember { settings.timerChimeVibrate }.collectAsStateWithLifecycle(initialValue = true)
    val dnd by remember { settings.dndDuringFocus }.collectAsStateWithLifecycle(initialValue = false)
    val baseGoal = habit.target
    val extra = (goalMinutes - baseGoal).coerceAtLeast(0.0)
    val leftSeconds = ((goalMinutes - doneMinutes) * 60).toInt().coerceAtLeast(60)
    val accent = habitAccent(habit)

    MeruSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 28.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(accent.container), contentAlignment = Alignment.Center) {
                    HabitIcon(habit.icon, tint = accent.main, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(habit.title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.ExtraBold))
                    Text(
                        "Today ${Schedule.formatAmount(doneMinutes)} of ${Schedule.formatAmount(goalMinutes)} min" + (planWords?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onDismiss).semantics { contentDescription = "Close" },
                    contentAlignment = Alignment.Center,
                ) {
                    val ink = MaterialTheme.colorScheme.onSurface
                    Canvas(Modifier.size(20.dp)) {
                        val s = size.width / 24f
                        drawLine(ink, Offset(6f * s, 6f * s), Offset(18f * s, 18f * s), 2.2f * s, StrokeCap.Round)
                        drawLine(ink, Offset(18f * s, 6f * s), Offset(6f * s, 18f * s), 2.2f * s, StrokeCap.Round)
                    }
                }
            }

            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeCard(
                    "Goal", bigClock(leftSeconds.toLong()),
                    "Counts down what's left of today's ${Schedule.formatAmount(goalMinutes)} minutes.",
                    ModeIcon.GOAL, mode == TimerChoice.Mode.GOAL,
                    onPick = { mode = TimerChoice.Mode.GOAL },
                )
                ModeCard("Open", "0:00 →", "Counts up. Stop whenever you're done; all of it is logged.", ModeIcon.OPEN, mode == TimerChoice.Mode.SIMPLE, onPick = {
                    mode = TimerChoice.Mode.SIMPLE
                })
                ModeCard("Custom", "$custom:00", "A set length for this session only.", ModeIcon.CUSTOM, mode == TimerChoice.Mode.PRESET, {
                    mode = TimerChoice.Mode.PRESET
                }) {
                    Column(Modifier.padding(start = 68.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(listOf(5, 10, 15, 25), listOf(30, 45, 60)).forEach { rowValues ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                rowValues.forEach { v -> MinuteChip(v, v == custom) { custom = v } }
                                repeat(4 - rowValues.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }

            Column(
                Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 14.dp)
                    .fillMaxWidth()
                    .elevation(Elevation.E1, RoundedCornerShape(20.dp))
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surface),
            ) {
                SettingLine("Chime at the end", "Plays once, softly", divider = false) {
                    Row(
                        Modifier
                            .height(36.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable(role = Role.Button, onClickLabel = "Next chime") {
                                val next = ChimeOrder[(ChimeOrder.indexOf(chime) + 1) % ChimeOrder.size]
                                scope.launch { settings.setTimerChimeOption(next) }
                                TimerChimePlayer.play(context, next, vibrate = false)
                            }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val ink = MaterialTheme.colorScheme.onSurface
                        Canvas(Modifier.size(14.dp)) {
                            val s = size.width / 24f
                            drawPath(Path().apply { moveTo(7f * s, 4.5f * s); lineTo(7f * s, 19.5f * s); lineTo(19f * s, 12f * s); close() }, ink)
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(chimeWords(chime), style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold))
                    }
                }
                SettingLine("Vibrate at the end", "So you know without looking", onClick = { scope.launch { settings.setTimerChimeVibrate(!vibrate) } }) {
                    MeruSwitch(checked = vibrate, onCheckedChange = null)
                }
                SettingLine("Do Not Disturb while focusing", "Other alerts wait; your settings come back after", onClick = {
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    if (!dnd && !nm.isNotificationPolicyAccessGranted) {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    scope.launch { settings.setDndDuringFocus(!dnd) }
                }) {
                    MeruSwitch(checked = dnd, onCheckedChange = null)
                }
            }

            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LinkButton("Log time by hand", pencil = true, onClick = onLogByHand)
                LinkButton(
                    if (extra > 0) "Goal today: ${Schedule.formatAmount(goalMinutes)} min (+${Schedule.formatAmount(extra)})" else "Extend today's goal",
                    pencil = false,
                ) {
                    onExtendGoal(if (extra >= 15) baseGoal else goalMinutes + 5)
                }
            }

            val cta = when (mode) {
                TimerChoice.Mode.GOAL -> "Start " + bigClock(leftSeconds.toLong())
                TimerChoice.Mode.SIMPLE -> "Start open session"
                TimerChoice.Mode.PRESET -> "Start $custom:00"
            }
            Row(
                Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 20.dp)
                    .fillMaxWidth()
                    .height(60.dp)
                    .elevation(Elevation.E2, RoundedCornerShape(20.dp))
                    .clip(RoundedCornerShape(20.dp))
                    .background(InkSaffron.Saffron)
                    .clickable(role = Role.Button) {
                        val choice = when (mode) {
                            TimerChoice.Mode.GOAL -> TimerChoice.GOAL
                            TimerChoice.Mode.SIMPLE -> TimerChoice.SIMPLE
                            TimerChoice.Mode.PRESET -> TimerChoice(TimerChoice.Mode.PRESET, custom)
                        }
                        scope.launch { choices.save(habit.id, choice) }
                        onStart(
                            when (mode) {
                                TimerChoice.Mode.GOAL -> leftSeconds
                                TimerChoice.Mode.SIMPLE -> null
                                TimerChoice.Mode.PRESET -> custom * 60
                            },
                        )
                    },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(18.dp)) {
                    val s = size.width / 24f
                    drawPath(Path().apply { moveTo(7f * s, 4.5f * s); lineTo(7f * s, 19.5f * s); lineTo(19f * s, 12f * s); close() }, InkSaffron.Ink)
                }
                Spacer(Modifier.width(10.dp))
                Text(cta, style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.ExtraBold), color = InkSaffron.Ink)
            }
        }
    }
}

private enum class ModeIcon { GOAL, OPEN, CUSTOM }

@Composable
private fun ModeCard(
    title: String,
    time: String,
    sub: String,
    icon: ModeIcon,
    selected: Boolean,
    onPick: () -> Unit,
    below: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(20.dp)
    val ink = MaterialTheme.colorScheme.onSurface
    var m = Modifier.fillMaxWidth().elevation(if (selected) Elevation.E2 else Elevation.E1, shape).clip(shape).background(MaterialTheme.colorScheme.surface)
    if (selected) m = m.border(2.dp, ink, shape)
    Column(m.animateContentSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.RadioButton, onClick = onPick)
                .semantics { this.selected = selected }
                .padding(start = 12.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(22.dp)) {
                    val s = size.width / 24f
                    val st = Stroke(2f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    when (icon) {
                        ModeIcon.GOAL -> {
                            drawCircle(ink, 8f * s, Offset(12f * s, 12f * s), style = st)
                            drawArc(ink, -90f, 90f, true, Offset(4f * s, 4f * s), androidx.compose.ui.geometry.Size(16f * s, 16f * s))
                        }
                        ModeIcon.OPEN -> {
                            drawCircle(ink, 3.5f * s, Offset(7f * s, 12f * s), style = st)
                            drawCircle(ink, 3.5f * s, Offset(17f * s, 12f * s), style = st)
                            drawLine(ink, Offset(9.5f * s, 9.5f * s), Offset(14.5f * s, 14.5f * s), 2f * s, StrokeCap.Round)
                        }
                        ModeIcon.CUSTOM -> {
                            drawCircle(ink, 8f * s, Offset(12f * s, 13f * s), style = st)
                            drawLine(ink, Offset(12f * s, 9f * s), Offset(12f * s, 13f * s), 2f * s, StrokeCap.Round)
                            drawLine(ink, Offset(12f * s, 13f * s), Offset(14.5f * s, 14.5f * s), 2f * s, StrokeCap.Round)
                            drawLine(ink, Offset(9f * s, 2f * s), Offset(15f * s, 2f * s), 2f * s, StrokeCap.Round)
                        }
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        time,
                        style = MeruMono.kicker.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
                        color = if (isDarkScheme) InkSaffron.SaffronLight else InkSaffron.SaffronText,
                        modifier = Modifier.padding(bottom = 1.dp),
                    )
                }
                Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
            Spacer(Modifier.width(12.dp))
            Box(Modifier.size(22.dp).border(if (selected) 7.dp else 2.dp, if (selected) ink else Roles.ink3, CircleShape))
        }
        if (selected && below != null) below()
    }
}

@Composable
private fun RowScope.MinuteChip(v: Int, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .weight(1f)
            .height(34.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { selected = on },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "${v}m",
            style = MeruMono.kicker.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
            color = if (on) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun SettingLine(title: String, sub: String, divider: Boolean = true, onClick: (() -> Unit)? = null, end: @Composable () -> Unit) {
    Column {
        if (divider) com.chiraglabs.meru.ui.components.Hairline()
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .let { if (onClick != null) it.clickable(role = Role.Switch, onClick = onClick) else it }
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold))
                Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            end()
        }
    }
}

@Composable
private fun RowScope.LinkButton(text: String, pencil: Boolean, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(16.dp)) {
            val s = size.width / 24f
            if (pencil) {
                drawPath(Path().apply { moveTo(4f * s, 20f * s); lineTo(8f * s, 20f * s); lineTo(19f * s, 9f * s); lineTo(15f * s, 5f * s); lineTo(4f * s, 16f * s); close() }, ink, style = Stroke(2.2f * s, join = StrokeJoin.Round))
            } else {
                drawLine(ink, Offset(12f * s, 5f * s), Offset(12f * s, 19f * s), 2.4f * s, StrokeCap.Round)
                drawLine(ink, Offset(5f * s, 12f * s), Offset(19f * s, 12f * s), 2.4f * s, StrokeCap.Round)
            }
        }
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold), maxLines = 1)
    }
}
