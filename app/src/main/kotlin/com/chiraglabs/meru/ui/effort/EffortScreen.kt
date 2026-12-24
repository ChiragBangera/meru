package com.chiraglabs.meru.ui.effort

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.ui.components.BottomButtons
import com.chiraglabs.meru.ui.components.HeaderTool
import com.chiraglabs.meru.ui.components.MeruScreenHeader
import com.chiraglabs.meru.ui.components.MeruSegmented
import com.chiraglabs.meru.ui.components.MeruSnackbarHost
import com.chiraglabs.meru.ui.components.offerUndo
import com.chiraglabs.meru.ui.habits.StrengthPage
import com.chiraglabs.meru.ui.navigation.MeruNavIcons
import com.chiraglabs.meru.ui.social.ShareCardSheet
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.HabitAccentPalette
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import com.chiraglabs.meru.ui.theme.settled

/**
 * Effort (board Effort): the span switch, on plan, this year (Year only), the
 * day's practices by how they're tracked, strength, the mala, the next
 * milestone, one drift fix, the weekly focus, and every practice with its
 * history. The Weekly review lives here now.
 */
@Composable
fun EffortScreen(
    vm: EffortViewModel,
    onHabitsChanged: () -> Unit = {},
    onOpenHistory: ((Long) -> Unit)? = null,
    onOpenSettings: () -> Unit = {},
    onLogReports: () -> Unit = {},
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    // Fully drawn once Effort is on screen (startup metrics, Play vitals).
    androidx.activity.compose.ReportDrawnWhen { ui != null }
    val span by vm.selectedSpan.collectAsStateWithLifecycle()
    val choice by vm.driftChoice.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val is24 = DateFormat.is24HourFormat(context)
    LaunchedEffect(is24) { vm.setIs24(is24) }

    val snackbar = remember { SnackbarHostState() }
    var kind by rememberSaveable { mutableStateOf(TrackKind.TIME) }
    var showStrength by rememberSaveable { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val scrolled by remember { derivedStateOf { scroll.value > 4 } }

    if (showStrength) {
        StrengthPage(onBack = { showStrength = false }, tab = true)
        return
    }

    val state = ui
    if (sharing && state != null) {
        // Effort shares its strongest practice (board ShareCard is one practice's moment).
        val top = state.strength.firstOrNull()?.habit ?: state.practices.firstOrNull()?.habit
        if (top != null) {
            ShareCardSheet(habitId = top.id, onDismiss = { sharing = false })
        } else {
            sharing = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            MeruScreenHeader(
                kicker = state?.rangeKicker.orEmpty(),
                title = "Effort",
                scrolled = scrolled,
                titleAction = {
                    androidx.compose.material3.FilledTonalButton(onClick = onLogReports) { Text("Log reports") }
                },
                tools = {
                    if (state != null && !state.isEmpty) HeaderTool(Icons.Outlined.IosShare, "Share") { sharing = true }
                    HeaderTool(MeruNavIcons.SettingsOutlined, "Settings", onOpenSettings)
                },
                below = {
                    MeruSegmented(
                        options = EffortSpan.entries,
                        selectedOption = span,
                        onSelect = vm::setSpan,
                        labelProvider = { it.label },
                    )
                },
            )
            if (state == null) return@Column
            if (state.isEmpty) {
                Empty()
                return@Column
            }
            Column(Modifier.weight(1f).verticalScroll(scroll)) {
                OnPlanCard(state.onPlan)
                state.year?.let { YearCard(it) }
                Label("By how you track")
                TrackCard(state.tracks.getValue(kind), state.spanKicker, kind) { kind = it }
                if (state.strength.isNotEmpty()) StrengthCard(state.strength) { showStrength = true }
                MalaCard(state.mala)
                state.milestone?.let { MilestoneCard(it) }
                state.drift?.let { d ->
                    DriftCard(
                        drift = d,
                        choice = choice?.takeIf { it.habitId == d.habit.id },
                        onMove = {
                            vm.moveDrift(d) { before ->
                                onHabitsChanged()
                                snackbar.offerUndo(d.movedText.removePrefix("Done. ")) {
                                    vm.undoMove(before, onHabitsChanged)
                                }
                            }
                        },
                        onKeep = { vm.keepDrift(d) },
                    )
                }
                FocusCard(state.focus, onSet = vm::setFocus)
                Label("Practices and history")
                PracticesCard(
                    state.practices,
                    onOpen = { onOpenHistory?.invoke(it) },
                    // One tap puts a habit back on Today and into reminders: offer the way back.
                    onRestore = { id ->
                        val title = state.practices.firstOrNull { it.habit.id == id }?.habit?.title
                        vm.restore(id)
                        snackbar.offerUndo(if (title != null) "$title restored" else "Habit restored", "Back on Today and Habits") { vm.archiveAgain(id) }
                    },
                )
                Spacer(Modifier.height(BottomButtons.Clear))
            }
        }
        MeruSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = BottomButtons.Clear).fillMaxWidth())
    }
}

// ── Pieces ───────────────────────────────────────────────────────────────

private val CardShape = RoundedCornerShape(22.dp)

private fun mono(size: Float, weight: FontWeight = FontWeight.SemiBold) =
    MeruMono.kicker.copy(fontSize = size.sp, fontWeight = weight, letterSpacing = 0.sp, lineHeight = (size * 1.35f).sp)

private val capsStyle = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp)

@Composable
private fun Card(modifier: Modifier = Modifier, padding: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
            .fillMaxWidth()
            .elevation(Elevation.E1, CardShape)
            .clip(CardShape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(padding),
        content = content,
    )
}

/** "BY HOW YOU TRACK": a label between cards. */
@Composable
private fun Label(text: String) {
    Text(
        text.uppercase(),
        style = capsStyle,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 22.dp).semantics { heading() },
    )
}

/** A card's heading row: caps on the left, a mono note on the right. */
@Composable
private fun Heading(text: String, note: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Text(text, style = capsStyle, maxLines = 1, softWrap = false, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.width(12.dp))
        // At large font the note shrinks to fit rather than pushing the heading onto two lines.
        androidx.compose.foundation.text.BasicText(
            note,
            style = mono(11f).copy(color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End),
            maxLines = 1,
            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = 11.sp),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun hue(habit: HabitEntity) = HabitAccentPalette.resolve(habit.colorKey, habit.id, isDarkScheme)

/** The practice mark: its tint as a ring round a dot of its hue. */
@Composable
private fun HueDot(habit: HabitEntity, size: Dp, dot: Dp, modifier: Modifier = Modifier) {
    val a = hue(habit)
    Box(modifier.size(size).clip(CircleShape).background(a.container), contentAlignment = Alignment.Center) {
        Box(Modifier.size(dot).clip(CircleShape).background(a.main))
    }
}

@Composable
private fun Bar(progress: Float, color: Color, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(modifier.fillMaxWidth().height(8.dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        if (progress > 0f) drawRoundRect(color, size = Size(size.width * progress.coerceIn(0f, 1f), size.height), cornerRadius = r)
    }
}

private val saffronDeep: Color
    @Composable get() = if (isDarkScheme) InkSaffron.SaffronLight else InkSaffron.SaffronDeep

// ── On plan ──────────────────────────────────────────────────────────────

@Composable
private fun OnPlanCard(ui: OnPlanUi) {
    val shape = RoundedCornerShape(24.dp)
    val deep = saffronDeep
    val sunken = MaterialTheme.colorScheme.surfaceContainerHigh
    Row(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 14.dp)
            .fillMaxWidth()
            .elevation(Elevation.E2, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(78.dp).semantics { contentDescription = ui.percent?.let { "$it percent on plan" } ?: "Nothing on plan yet" },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(78.dp)) {
                val u = size.width / 64f
                val sw = 7 * u
                drawCircle(sunken, 26 * u, style = Stroke(sw))
                val p = (ui.percent ?: 0) / 100f
                if (p > 0f) drawArc(deep, -90f, 360f * p, false, Offset(6 * u, 6 * u), Size(52 * u, 52 * u), style = Stroke(sw, cap = StrokeCap.Round))
            }
            Text(ui.percent?.let { "$it%" } ?: "—", style = mono(15f, FontWeight.Bold))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text("On plan", style = MaterialTheme.typography.titleSmall.copy(fontSize = 16.sp, fontWeight = FontWeight.ExtraBold))
            Text(
                ui.line,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
            val points = ui.spark.withIndex().filter { it.value != null }
            if (points.size >= 2) {
                Canvas(Modifier.padding(top = 8.dp).width(150.dp).height(30.dp)) {
                    val values = points.map { it.value!! }
                    val lo = (values.min() - 0.05f).coerceAtLeast(0f)
                    val hi = (values.max() + 0.05f).coerceAtMost(1f).coerceAtLeast(lo + 0.1f)
                    val path = Path()
                    points.forEachIndexed { i, (index, v) ->
                        val x = 4.dp.toPx() + index * (size.width - 8.dp.toPx()) / 7f
                        val y = size.height - 3.dp.toPx() - (v!! - lo) / (hi - lo) * (size.height - 6.dp.toPx())
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, deep, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
}

// ── This year ────────────────────────────────────────────────────────────

@Composable
private fun YearCard(ui: YearUi) {
    val dark = isDarkScheme
    val ramp = if (dark) {
        listOf(MaterialTheme.colorScheme.surfaceContainerHigh, Color(0xFF4A3A26), Color(0xFF9A6A30), InkSaffron.SaffronLight)
    } else {
        listOf(InkSaffron.Sunken, Color(0xFFF2D9B8), Color(0xFFE0A867), InkSaffron.SaffronDeep)
    }
    val ink = MaterialTheme.colorScheme.onSurface
    Card {
        Heading("THIS YEAR", "EVERY PRACTICE")
        Canvas(
            Modifier.padding(top = 12.dp).fillMaxWidth().height(43.dp)
                .semantics { contentDescription = "${ui.activeDays} active days this year" },
        ) {
            val gap = 1.3.dp.toPx()
            val w = (size.width - gap * 51) / 52f
            val h = (size.height - gap * 6) / 7f
            ui.cells.forEachIndexed { i, level ->
                if (level < 0) return@forEachIndexed
                val col = i / 7
                val row = i % 7
                drawRoundRect(
                    if (i == ui.todayIndex) ink else ramp[level],
                    topLeft = Offset(col * (w + gap), row * (h + gap)),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(1.5.dp.toPx()),
                )
            }
        }
        Row(Modifier.padding(top = 12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            YearStat("${ui.activeDays}", "Active days", Modifier.weight(1f))
            YearStat(ui.adherence, "Adherence", Modifier.weight(1f))
            YearStat(ui.peakWeek, "Peak week", Modifier.weight(1f))
            YearStat(ui.weeklyAvg, "Weekly avg", Modifier.weight(1f))
        }
    }
}

@Composable
private fun YearStat(big: String, label: String, modifier: Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(big, style = mono(15f, FontWeight.Bold), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        Text(label, style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ── By how you track ─────────────────────────────────────────────────────

@Composable
private fun TrackCard(ui: TrackUi, spanKicker: String, kind: TrackKind, onKind: (TrackKind) -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Card {
        MeruSegmented(
            options = TrackKind.entries,
            selectedOption = kind,
            onSelect = onKind,
            labelProvider = { it.label },
        )
        Row(Modifier.padding(top = 16.dp)) { Heading(spanKicker, ui.head.met) }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Bottom) {
            Text(ui.head.big, style = mono(26f, FontWeight.Bold))
            Spacer(Modifier.width(8.dp))
            Text(ui.head.sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 5.dp))
        }
        Bar(ui.head.progress, ink, Modifier.padding(top = 8.dp, bottom = 6.dp))
        if (ui.rows.isEmpty()) {
            Text(
                when (kind) {
                    TrackKind.TIME -> "No time habits yet."
                    TrackKind.COUNT -> "No count habits yet."
                    TrackKind.CHECK -> "No check-off habits yet."
                },
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        ui.rows.forEachIndexed { i, r ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(hairline()))
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                HueDot(r.habit, 34.dp, 16.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(r.habit.title, style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (kind != TrackKind.CHECK && r.met) {
                            Spacer(Modifier.width(6.dp))
                            GoalMet(withTick = kind == TrackKind.TIME)
                        }
                    }
                    if (kind == TrackKind.CHECK) {
                        r.line?.let { Text(it, style = TextStyle(fontSize = 12.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2) }
                    } else {
                        r.progress?.let { Bar(it, hue(r.habit).main, Modifier.padding(top = 6.dp)) }
                        r.line?.let { Text(it, style = TextStyle(fontSize = 12.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp)) }
                    }
                }
                if (kind == TrackKind.CHECK && r.dots.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Dots(r.dots, hue(r.habit).main)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    r.value,
                    style = mono(12f, FontWeight.Bold),
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    softWrap = false,
                    // A 104 dp column as drawn, growing rather than cutting a long count.
                    modifier = if (kind == TrackKind.CHECK) Modifier.width(34.dp) else Modifier.widthIn(min = 104.dp),
                )
            }
        }
    }
}

@Composable
private fun GoalMet(withTick: Boolean) {
    val shape = RoundedCornerShape(7.dp)
    Row(
        Modifier.height(20.dp).settled(shape).clip(shape).padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (withTick) {
            Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(11.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text("GOAL MET", style = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Dots(dots: List<DotState>, main: Color) {
    val missed = if (isDarkScheme) Color(0xFF3A3530) else Color(0xFFE3DFD7)
    val line = Roles.missed
    val open = if (isDarkScheme) Color(0xFF4E4840) else Color(0xFFDAD5CA)
    Canvas(
        Modifier.width((12 * 7 + 4 * 6).dp).height(12.dp)
            .semantics { contentDescription = "Last 7 days: " + dots.joinToString { it.name.lowercase() } },
    ) {
        val d = 12.dp.toPx()
        val gap = 4.dp.toPx()
        val sw = 1.5.dp.toPx()
        dots.forEachIndexed { i, s ->
            val c = Offset(i * (d + gap) + d / 2, d / 2)
            when (s) {
                DotState.KEPT -> drawCircle(main, d / 2, c)
                DotState.MISSED -> drawCircle(missed, d / 2, c)
                DotState.REST -> drawCircle(line, d / 2 - sw / 2, c, style = Stroke(sw, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.5f * sw, 1.6f * sw))))
                DotState.OPEN -> drawCircle(open, d / 2 - sw / 2, c, style = Stroke(sw))
            }
        }
    }
}

@Composable
private fun hairline() = if (isDarkScheme) InkSaffron.HairlineDark else InkSaffron.Hairline

// ── Strength ─────────────────────────────────────────────────────────────

@Composable
private fun StrengthCard(rows: List<StrengthRow>, onExplain: () -> Unit) {
    val kept = if (isDarkScheme) InkSaffron.KeptDark else InkSaffron.Kept
    Card {
        Heading("STRENGTH", "SLOW TO BUILD, SLOW TO FADE")
        rows.forEach { r ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 30.dp).semantics(mergeDescendants = true) {
                    contentDescription = "${r.habit.title}, strength ${r.value}, " +
                        if (r.trend > 0) "up ${r.trend} this week" else if (r.trend < 0) "down ${-r.trend} this week" else "same as last week"
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(r.habit.title, style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(96.dp))
                Spacer(Modifier.width(8.dp))
                Bar(r.value / 100f, hue(r.habit).main, Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text("${r.value}", style = mono(12f, FontWeight.Bold), textAlign = TextAlign.End, modifier = Modifier.width(30.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    when {
                        r.trend > 0 -> "+${r.trend}"
                        r.trend < 0 -> "−${-r.trend}"
                        else -> "0"
                    },
                    style = mono(11f, FontWeight.Bold),
                    // Kept green for a rise; a fall stays ink 2, since red means overdue (colour rules).
                    color = if (r.trend > 0) kept else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(30.dp),
                )
            }
        }
        val shape = RoundedCornerShape(14.dp)
        Row(
            Modifier
                .padding(top = 10.dp)
                .fillMaxWidth()
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(role = Role.Button, onClick = onExplain)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("How strength works", style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold))
                Text("Try it: tap days to miss or keep them", style = TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, modifier = Modifier.size(18.dp))
        }
    }
}

// ── Mala and milestone ───────────────────────────────────────────────────

@Composable
private fun MalaCard(ui: MalaUi) {
    val deep = saffronDeep
    val empty = Roles.missed
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(112.dp).semantics { contentDescription = "${ui.filled} of 108 beads" }, contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(112.dp)) {
                    val u = size.width / 112f
                    for (i in 0 until 108) {
                        val a = -Math.PI / 2 + i / 108.0 * Math.PI * 2
                        val c = Offset((56 + 48 * Math.cos(a)).toFloat() * u, (56 + 48 * Math.sin(a)).toFloat() * u)
                        drawCircle(if (i == 0 || i < ui.filled) deep else empty, (if (i == 0) 3.4f else 1.4f) * u, c)
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${ui.filled}", style = mono(22f, FontWeight.Bold))
                    Text("of 108", style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("MALA ${ui.number}", style = capsStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    "${ui.toGo} bead${if (ui.toGo == 1) "" else "s"} to go",
                    style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.ExtraBold),
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    "Every kept session adds a bead. Missing a day removes nothing.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun MilestoneCard(ui: MilestoneLine) {
    val dark = isDarkScheme
    Card {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics(mergeDescendants = true) {}) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(if (dark) InkSaffron.SaffronWashDark else InkSaffron.SaffronWash),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Star, null, tint = if (dark) InkSaffron.SaffronLight else InkSaffron.SaffronText, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("NEXT MILESTONE", style = capsStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(ui.title, style = TextStyle(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold))
                Text(ui.line, style = TextStyle(fontSize = 12.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ── What drifted ─────────────────────────────────────────────────────────

@Composable
private fun DriftCard(drift: DriftUi, choice: DriftChoice?, onMove: () -> Unit, onKeep: () -> Unit) {
    val a = hue(drift.habit)
    val surface = MaterialTheme.colorScheme.surface
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val ink = MaterialTheme.colorScheme.onSurface
    val kept = if (isDarkScheme) InkSaffron.KeptDark else InkSaffron.Kept
    // The dark tint all but vanishes on the card; the hue at a third reads as the same band.
    val band = if (isDarkScheme) a.main.copy(alpha = 0.32f) else a.container
    Card {
        Heading("WHAT DRIFTED", "ONE SUGGESTION")
        Text(
            androidx.compose.ui.text.buildAnnotatedString {
                pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.ExtraBold, color = ink))
                append(drift.headline)
                pop()
                append(" ")
                pushStyle(androidx.compose.ui.text.SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant))
                append(drift.detail)
                pop()
            },
            style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
            modifier = Modifier.padding(top = 10.dp),
        )
        val span = (drift.to - drift.from).coerceAtLeast(60).toFloat()
        Canvas(
            Modifier.padding(top = 10.dp).fillMaxWidth().height(30.dp)
                .semantics { contentDescription = drift.detail },
        ) {
            val w = size.width
            drawRoundRect(track, Offset(0f, 13.dp.toPx()), Size(w, 4.dp.toPx()), CornerRadius(2.dp.toPx()))
            val x0 = (drift.planStart - drift.from) / span * w
            val x1 = (drift.planEnd - drift.from) / span * w
            drawRoundRect(band, Offset(x0, 6.dp.toPx()), Size((x1 - x0).coerceAtLeast(6.dp.toPx()), 18.dp.toPx()), CornerRadius(6.dp.toPx()))
            drift.starts.forEach { m ->
                val c = Offset(((m - drift.from) / span * w).coerceIn(5.dp.toPx(), w - 5.dp.toPx()), 15.dp.toPx())
                drawCircle(surface, 7.dp.toPx(), c)
                drawCircle(a.main, 5.dp.toPx(), c)
            }
        }
        Row(Modifier.fillMaxWidth()) {
            drift.labels.forEachIndexed { i, (_, label) ->
                Text(
                    label,
                    style = mono(10f),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = when (i) {
                        0 -> TextAlign.Start
                        drift.labels.lastIndex -> TextAlign.End
                        else -> TextAlign.Center
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Row(Modifier.padding(top = 12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FixChip(drift.moveLabel, choice?.moved == true, Modifier.weight(1f), onMove.takeIf { choice == null })
            FixChip(drift.keepLabel, choice?.moved == false, Modifier.weight(1f), onKeep.takeIf { choice == null })
        }
        choice?.let {
            Text(
                it.text,
                style = TextStyle(fontSize = 12.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold),
                color = kept,
                modifier = Modifier.padding(top = 10.dp, start = 2.dp, end = 2.dp),
            )
        }
    }
}

@Composable
private fun FixChip(label: String, on: Boolean, modifier: Modifier, onClick: (() -> Unit)?) {
    val shape = RoundedCornerShape(14.dp)
    val ink = MaterialTheme.colorScheme.onSurface
    Box(
        modifier
            .heightIn(min = 44.dp)
            .then(if (on) Modifier else Modifier.elevation(Elevation.E1, shape))
            .clip(shape)
            .background(if (on) ink else MaterialTheme.colorScheme.surface)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 17.sp),
            color = if (on) MaterialTheme.colorScheme.background else ink,
            textAlign = TextAlign.Center,
        )
    }
}

// ── Weekly focus ─────────────────────────────────────────────────────────

@Composable
private fun FocusCard(ui: FocusUi, onSet: (Long, String) -> Unit) {
    val dark = isDarkScheme
    // An ink card in light; in dark a lifted surface, so it never turns into a pale slab.
    val bg = if (dark) InkSaffron.LiftedDark else InkSaffron.Ink
    val text = if (dark) InkSaffron.InkDark else InkSaffron.Paper
    val soft = if (dark) InkSaffron.Ink2Dark else Color(0xFFCFC8BC)
    val faint = if (dark) InkSaffron.Ink2Dark else Color(0xFFA8A298)
    val glass = text.copy(alpha = 0.10f)
    val focusManager = LocalFocusManager.current
    var editing by rememberSaveable(ui.targetWeek) { mutableStateOf(false) }
    var draft by rememberSaveable(ui.targetWeek) { mutableStateOf("") }
    val shape = RoundedCornerShape(22.dp)
    val weekWord = if (ui.forNextWeek) "NEXT WEEK’S FOCUS" else "THIS WEEK’S FOCUS"

    Column(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
            .fillMaxWidth()
            .elevation(Elevation.E2, shape)
            .clip(shape)
            .background(bg)
            .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(weekWord, style = capsStyle, color = InkSaffron.SaffronLight, modifier = Modifier.weight(1f).semantics { heading() })
            val label = when {
                editing -> "Cancel"
                ui.text.isBlank() -> "Set"
                else -> "Change"
            }
            Box(
                Modifier
                    .heightIn(min = 32.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(glass)
                    .clickable(role = Role.Button) {
                        if (!editing) draft = ui.text
                        editing = !editing
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold), color = text)
            }
        }
        if (!editing) {
            Text(
                if (ui.text.isBlank()) "No focus set yet." else "“${ui.text}”",
                style = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.ExtraBold),
                color = text,
                modifier = Modifier.padding(top = 8.dp),
            )
            ui.soFar?.let {
                Text(it, style = TextStyle(fontSize = 12.5.sp, lineHeight = 18.sp), color = soft, modifier = Modifier.padding(top = 8.dp))
            }
        } else {
            ui.before?.let {
                Text(it, style = TextStyle(fontSize = 12.5.sp, lineHeight = 18.sp), color = soft, modifier = Modifier.padding(top = 8.dp))
            }
            val fieldShape = RoundedCornerShape(15.dp)
            val save = {
                if (draft.isNotBlank()) {
                    onSet(ui.targetWeek, draft)
                    editing = false
                    focusManager.clearFocus()
                }
            }
            Box(
                Modifier
                    .padding(top = 10.dp)
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(fieldShape)
                    .background(text.copy(alpha = 0.08f))
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (draft.isEmpty()) {
                    Text("One line for ${if (ui.forNextWeek) "next" else "this"} week", style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold), color = faint)
                }
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it.take(80) },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = text),
                    cursorBrush = SolidColor(InkSaffron.SaffronLight),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Focus for the week" },
                )
            }
            Row(Modifier.padding(top = 10.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EffortModel.FOCUS_IDEAS.forEach { idea ->
                    Box(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 32.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(glass)
                            .clickable(role = Role.Button) { draft = idea }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(idea, style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 15.sp), color = text, textAlign = TextAlign.Center)
                    }
                }
            }
            Box(
                Modifier
                    .padding(top = 12.dp)
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(text)
                    .clickable(role = Role.Button, onClick = save)
                    .alpha(if (draft.isBlank()) 0.6f else 1f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (ui.forNextWeek) "Set for next week" else "Set for this week",
                    style = TextStyle(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold),
                    color = bg,
                )
            }
        }
        Text(
            "On Sunday at 6 pm this card opens for next week, with last week's result. Share it from the share button above.",
            style = TextStyle(fontSize = 11.5.sp, lineHeight = 16.sp),
            color = faint,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

// ── Practices and history ────────────────────────────────────────────────

@Composable
private fun PracticesCard(rows: List<PracticeRow>, onOpen: (Long) -> Unit, onRestore: (Long) -> Unit) {
    Card(padding = 0.dp) {
        Column(Modifier.padding(vertical = 6.dp)) {
            rows.forEachIndexed { i, r ->
                val archived = r.state == PracticeState.ARCHIVED
                if (i > 0) Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(hairline()))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .then(if (!archived) Modifier.clickable(role = Role.Button) { onOpen(r.habit.id) } else Modifier)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HueDot(r.habit, 28.dp, 14.dp, Modifier.alpha(if (archived) 0.55f else 1f))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            r.habit.title,
                            style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold),
                            color = if (archived) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(r.line.wholeDurations(), style = TextStyle(fontSize = 11.5.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                    if (archived) {
                        Box(
                            Modifier
                                .heightIn(min = 32.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable(role = Role.Button) { onRestore(r.habit.id) }
                                .semantics { contentDescription = "Restore ${r.habit.title}" }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Restore", style = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold))
                        }
                    } else {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Roles.ink3, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

/** "6 h 53 m" never breaks across lines: its spaces become no-break spaces. */
private fun String.wholeDurations(): String =
    replace(Regex("\\d+ h \\d+ m|\\d+ h|\\d+ min|\\d+ m\\b")) { it.value.replace(' ', '\u00A0') }

@Composable
private fun Empty() {
    Column(
        Modifier.fillMaxSize().padding(40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Your effort gathers here", style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.ExtraBold), textAlign = TextAlign.Center)
        Text(
            "Add a habit and log it. On plan, strength and your history fill in from the first day.",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
