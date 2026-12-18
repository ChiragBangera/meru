package com.chiraglabs.meru.ui.focus

import com.chiraglabs.meru.ui.components.LiveButton
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import com.chiraglabs.meru.ui.theme.MotionTokens
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.graphicsLayer
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.EffortSessionEntity
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanScore
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.settings.SettingsStore
import com.chiraglabs.meru.settings.TimerChimeOption
import com.chiraglabs.meru.timer.SessionTimerService
import com.chiraglabs.meru.timer.TimerStateHolder
import com.chiraglabs.meru.ui.habits.HabitPlanInfo
import com.chiraglabs.meru.ui.habits.durationWords
import com.chiraglabs.meru.ui.theme.HabitAccentPalette
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.today.railClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Notes outlive the screen that writes them. */
private val appScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

/** What the focus screens say about the habit beyond the clock. */
data class FocusFacts(
    val habit: HabitEntity,
    /** "After coffee · on plan until 7:10 am", or the habit's why. */
    val planLine: String,
    val windowStart: Int?,
    val windowEnd: Int?,
    val strength: Int,
    /** Strength if today's goal is met. */
    val strengthIfKept: Int,
    val streakIfKept: Int,
    val sits: Int,
    val weekMinutes: Double,
    val weekGoal: Double,
    val goalMinutes: Double,
    /** Minutes already logged today, before the running session. */
    val todayMinutes: Double = 0.0,
)

/**
 * An open session's goal in seconds: what is left of today's (Goal mode counts
 * the same), or the whole goal again once today's is met, so the second round
 * starts when the day's goal does.
 */
fun FocusFacts.openGoalSeconds(): Int {
    val left = ((goalMinutes - todayMinutes) * 60).toInt()
    return if (left >= 60) left else (goalMinutes * 60).toInt().coerceAtLeast(60)
}

fun focusFacts(
    habit: HabitEntity,
    info: HabitPlanInfo?,
    book: PlanBook?,
    completions: List<CompletionEntity>,
    sessions: List<EffortSessionEntity>,
    goalMinutes: Double,
    is24: Boolean,
): FocusFacts {
    val today = Schedule.startOfDayMillis(System.currentTimeMillis())
    val start = info?.start
    val end = start?.let { it + habit.windowMinutes }
    val anchor = info?.anchor?.let { (if (info.anchorBefore) "before " else "after ") + it }
    val line = habit.why.ifBlank {
        listOfNotNull(anchor, end?.let { "on plan until " + clockWords(it, is24) }).joinToString(" · ").replaceFirstChar { it.uppercase() }
    }
    val mine = completions.filter { it.habitId == habit.id }
    val mySessions = sessions.filter { it.habitId == habit.id }
    val kept = if (book != null) {
        val todayValue = mine.firstOrNull { it.day == today }?.value ?: 0.0
        val withToday = mine.filter { it.day != today } + CompletionEntity(habitId = habit.id, day = today, value = maxOf(todayValue, goalMinutes, habit.target))
        PlanScore.score(habit, book, withToday, mySessions, today)
    } else {
        null
    }
    return FocusFacts(
        habit = habit,
        planLine = line,
        windowStart = start,
        windowEnd = end,
        strength = info?.strength ?: 0,
        strengthIfKept = kept?.let { Math.round(it.strength * 100).toInt() } ?: (info?.strength ?: 0),
        streakIfKept = kept?.streak ?: 0,
        sits = mySessions.size,
        weekMinutes = info?.weekAmount ?: 0.0,
        weekGoal = info?.weekGoal ?: 0.0,
        goalMinutes = goalMinutes,
        todayMinutes = mine.firstOrNull { it.day == today }?.value ?: 0.0,
    )
}

/**
 * The focus timer (boards TimerRun, TimerOpen, TimerLandscape, TimerDone).
 * The session itself runs in [SessionTimerService]; this is its window.
 * Turn the phone for the big clock. When the session is logged it becomes
 * the finish summary in place.
 */
@Composable
fun FocusScreen(
    habitId: Long,
    repository: Repository,
    settings: SettingsStore,
    plans: Map<Long, HabitPlanInfo>,
    dailyGoalMinutes: Double?,
    onClose: () -> Unit,
    onAgain: (HabitEntity) -> Unit,
) {
    val context = LocalContext.current
    val timer by TimerStateHolder.state.collectAsStateWithLifecycle()
    val finished by TimerStateHolder.finished.collectAsStateWithLifecycle()
    val tick by TimerStateHolder.tick.collectAsStateWithLifecycle()
    val habits by repository.watched.allHabits.collectAsStateWithLifecycle(initialValue = emptyList())
    val book by remember { repository.watched.planBook }.collectAsStateWithLifecycle(initialValue = null)
    // Null until loaded: facts (today's minutes, the open session's goal) wait for real data,
    // so a rotation never shows a moment of the wrong goal.
    val completions by repository.watched.completions.collectAsStateWithLifecycle(initialValue = null)
    val sessions by repository.watched.effortSessions.collectAsStateWithLifecycle(initialValue = emptyList())
    val chime by remember { settings.timerChimeOption }.collectAsStateWithLifecycle(initialValue = TimerChimeOption.SINGING_BOWL)
    val dndSetting by remember { settings.dndDuringFocus }.collectAsStateWithLifecycle(initialValue = false)
    val is24 = DateFormat.is24HourFormat(context)
    val habit = habits.firstOrNull { it.id == habitId }
    val session = timer?.takeIf { it.habitId == habitId }
    val done = finished?.takeIf { it.habitId == habitId && session == null }
    val goalMinutes = dailyGoalMinutes ?: habit?.target ?: 0.0

    val facts = remember(habit, plans, book, completions, sessions, goalMinutes) {
        habit?.let { h -> completions?.let { focusFacts(h, plans[h.id], book, it, sessions, goalMinutes, is24) } }
    }
    // The numbers before this session, for "86 → 87" and "41 → 42" on the finish screen.
    var before by rememberSaveable(habitId) { mutableStateOf<IntArray?>(null) }
    LaunchedEffect(session != null, facts) {
        if (session != null && facts != null && before == null) before = intArrayOf(facts.strength, facts.sits)
    }

    LaunchedEffect(session == null, done == null) {
        // Discarded, or opened with nothing running: back out. The wait lets a
        // just-finished session arrive (Finish from the bar or the shade).
        if (session == null && done == null) {
            delay(800)
            onClose()
        }
    }
    val dndOn = dndSetting && (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).isNotificationPolicyAccessGranted
    val view = LocalView.current
    DisposableEffect(session != null) {
        view.keepScreenOn = session != null
        onDispose { view.keepScreenOn = false }
    }

    val accent = habit?.let { HabitAccentPalette.resolve(it.colorKey, it.id, darkTheme = true).main } ?: Color(0xFFB0ADFB)
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val activity = context as? Activity
    val appDark = com.chiraglabs.meru.ui.theme.isDarkScheme
    DisposableEffect(Unit) {
        // Light bar icons over the dark focus screen; the app's own come back after.
        val bars = activity?.window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        bars?.isAppearanceLightStatusBars = false
        bars?.isAppearanceLightNavigationBars = false
        onDispose {
            // A rotation recreates the activity and disposes this too: keep the
            // orientation asked for then, and give it back only when leaving.
            if (activity?.isChangingConfigurations != true) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            bars?.isAppearanceLightStatusBars = !appDark
            bars?.isAppearanceLightNavigationBars = !appDark
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    0f to Color(0xFF2C251D),
                    0.62f to Color(0xFF171410),
                    1f to Color(0xFF120F0C),
                    radius = 1400f,
                    center = Offset(540f, 760f),
                ),
            ),
    ) {
        when {
            done != null && facts != null -> {
                fun save(note: String) {
                    if (note.isNotBlank()) {
                        val id = done.sessionId
                        appScope.launch { repository.addNoteToSession(id, note) }
                    }
                }
                FocusDone(done, facts, before, chime, dndOn, accent,
                    onMore = { note ->
                        save(note)
                        before = null
                        SessionTimerService.start(context, habitId = facts.habit.id, title = facts.habit.title, icon = facts.habit.icon, limitSeconds = 300)
                        TimerStateHolder.finished.value = null
                    },
                    onAgain = { note ->
                        save(note)
                        TimerStateHolder.finished.value = null
                        onAgain(facts.habit)
                    },
                    onDone = { note ->
                        save(note)
                        TimerStateHolder.finished.value = null
                        onClose()
                    },
                )
            }
            session != null && facts != null -> {
                @Suppress("UNUSED_EXPRESSION") tick
                val elapsed = session.elapsed() / 1000L
                if (landscape) {
                    FocusLandscape(session, elapsed, facts, accent,
                        onPortrait = { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT })
                } else {
                    FocusRun(session, elapsed, facts, accent, dndOn,
                        onMinimize = onClose,
                        onLandscape = { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE },
                        onDiscarded = onClose)
                }
            }
        }
    }
}

// ── Pieces shared by the focus screens ──────────────────────────────────

@Composable
private fun t(size: TextUnit, weight: FontWeight, color: Color = Focus.Ink, spacing: TextUnit = 0.sp, line: TextUnit = TextUnit.Unspecified) =
    androidx.compose.material3.MaterialTheme.typography.bodyMedium.copy(fontSize = size, fontWeight = weight, color = color, letterSpacing = spacing, lineHeight = line)

private fun mono(size: TextUnit, weight: FontWeight, color: Color = Focus.Ink, spacing: TextUnit = 0.sp) =
    MeruMono.kicker.copy(fontSize = size, fontWeight = weight, color = color, letterSpacing = spacing, lineHeight = size * 1.1f)

private fun DrawScope.chevronDown(color: Color, w: Float) {
    val p = Path().apply {
        moveTo(size.width * 0.25f, size.height * 0.375f)
        lineTo(size.width * 0.5f, size.height * 0.625f)
        lineTo(size.width * 0.75f, size.height * 0.375f)
    }
    drawPath(p, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.pauseBars(color: Color) {
    val s = size.width / 24f
    drawRoundRect(color, Offset(6f * s, 4.5f * s), Size(4f * s, 15f * s), CornerRadius(1.5f * s))
    drawRoundRect(color, Offset(14f * s, 4.5f * s), Size(4f * s, 15f * s), CornerRadius(1.5f * s))
}

private fun DrawScope.play(color: Color) {
    val s = size.width / 24f
    val p = Path().apply { moveTo(8f * s, 4.5f * s); lineTo(8f * s, 19.5f * s); lineTo(20f * s, 12f * s); close() }
    drawPath(p, color)
}

@Composable
private fun PauseButton(paused: Boolean, size: Dp, onClick: () -> Unit) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(Focus.Paper)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (paused) "Resume" else "Pause" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size * (if (paused) 0.36f else 0.33f))) { if (paused) play(Focus.InkOnPaper) else pauseBars(Focus.InkOnPaper) }
    }
}

@Composable
private fun Ghost(text: String, label: String, size: Dp, onClick: () -> Unit) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(Focus.Ghost)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { androidx.compose.material3.Text(text, style = mono(14.sp, FontWeight.Bold)) }
}

@Composable
private fun RowScope.FactChip(kicker: String, kickerColor: Color, value: String, small: String, padV: Dp = 9.dp, valueSize: TextUnit = 13.sp) {
    Column(
        Modifier
            .weight(1f)
            .clip(RoundedCornerShape(15.dp))
            .background(Focus.Chip)
            .padding(horizontal = 10.dp, vertical = padV)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        androidx.compose.material3.Text(kicker, style = t(10.5.sp, FontWeight.ExtraBold, kickerColor, 0.5.sp), maxLines = 1)
        androidx.compose.material3.Text(value, style = mono(valueSize, FontWeight.Bold), maxLines = 1)
        androidx.compose.material3.Text(small, style = t(10.5.sp, FontWeight.Normal, Focus.ink(0.55f)), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** ON PLAN · 6:42 · inside 6:30–7:10 (or OFF PLAN, or ANY TIME). */
private fun planChip(facts: FocusFacts, startedAt: Long, is24: Boolean): Triple<String, String, String> {
    val z = java.time.Instant.ofEpochMilli(startedAt).atZone(java.time.ZoneId.systemDefault())
    val m = z.hour * 60 + z.minute
    val s = facts.windowStart
    val e = facts.windowEnd
    return when {
        // The phone's clock, as on Today: the big figure bare, the window in words.
        s == null || e == null -> Triple("ANY TIME", railClock(m, is24, short = true), "no window today")
        m in s..e -> Triple("ON PLAN", railClock(m, is24, short = true), "inside ${com.chiraglabs.meru.data.clockRange(s, e, is24)}")
        else -> Triple("OFF PLAN", railClock(m, is24, short = true), "window ${com.chiraglabs.meru.data.clockRange(s, e, is24)}")
    }
}

// ── Portrait: run and open ──────────────────────────────────────────────

@Composable
private fun FocusRun(
    session: TimerStateHolder.TimerState,
    elapsed: Long,
    facts: FocusFacts,
    accent: Color,
    dndOn: Boolean,
    onMinimize: () -> Unit,
    onLandscape: () -> Unit,
    onDiscarded: () -> Unit,
) {
    val context = LocalContext.current
    val open = session.limitSeconds == null
    // Today's minutes exclude this run until it is logged, so this holds for the whole run.
    val limit = session.limitSeconds ?: facts.openGoalSeconds()
    val beads = BeadClock.state(limit, elapsed, open)
    var showSat by rememberSaveable { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val paused = session.paused
    val fraction = (elapsed.toFloat() / limit).coerceIn(0f, 1f)
    val is24Now = DateFormat.is24HourFormat(LocalContext.current)
    val (planKicker, planValue, planSmall) = planChip(facts, session.sessionStartedAt, is24Now)
    val pastGoal = open && beads.goalMet
    val timeAlpha by animateFloatAsState(if (paused) 0.45f else 1f, tween(240), label = "focus.dim")

    BackHandler(onBack = onMinimize)
    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
    // At least a screen tall, so an open session's Finish sits at the bottom (TimerOpen).
    val screen = maxHeight
    // The boards draw an 844-tall phone. On a taller one the bead clock grows
    // (up to the screen's width) and the rest of the room goes above the controls.
    val ringSize = minOf(maxWidth - 40.dp, 300.dp + (screen - 740.dp).coerceAtLeast(0.dp) * 0.6f)
    val k = ringSize / 300.dp
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = screen),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .height(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClickLabel = "Minimize, the timer keeps running", onClick = onMinimize)
                    .padding(start = 4.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(22.dp)) { chevronDown(Focus.ink(0.75f), 2.2.dp.toPx()) }
                Spacer(Modifier.width(2.dp))
                androidx.compose.material3.Text("Minimize", style = t(13.sp, FontWeight.Bold, Focus.ink(0.75f)))
            }
            Spacer(Modifier.weight(1f))
            LiveButton()
            if (open) {
                Pill("Open session")
            } else {
                if (dndOn) Pill("Do Not Disturb on", moon = true)
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Focus.Ghost)
                        .clickable(role = Role.Button, onClick = onLandscape)
                        .semantics { contentDescription = "Big clock, landscape" },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(18.dp)) {
                        val s = size.width / 24f
                        drawRoundRect(Focus.Ink, Offset(3f * s, 7f * s), Size(18f * s, 10f * s), CornerRadius(2f * s), style = Stroke(2f * s))
                        drawLine(Focus.Ink, Offset(7f * s, 4f * s), Offset(11f * s, 4f * s), 2f * s, StrokeCap.Round)
                        drawLine(Focus.Ink, Offset(13f * s, 20f * s), Offset(17f * s, 20f * s), 2f * s, StrokeCap.Round)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        androidx.compose.material3.Text(facts.habit.title, style = t(20.sp, FontWeight.ExtraBold, spacing = (-0.2).sp))
        if (facts.planLine.isNotBlank()) {
            androidx.compose.material3.Text(facts.planLine, style = t(13.sp, FontWeight.Normal, Focus.ink(0.6f)), modifier = Modifier.padding(top = 2.dp, start = 24.dp, end = 24.dp), textAlign = TextAlign.Center)
        }
        Spacer(Modifier.weight(0.3f))
        Box(Modifier.padding(top = 14.dp).size(ringSize), contentAlignment = Alignment.Center) {
            BeadRing(
                beads,
                size = ringSize,
                full = if (pastGoal) Focus.SaffronLight else accent,
                live = if (pastGoal) Focus.SaffronLight else accent,
                empty = if (pastGoal) accent else Focus.Empty,
                running = !paused,
                goalLit = pastGoal,
            )
            Column(
                Modifier
                    .size(width = 244.dp * k, height = 168.dp * k)
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(enabled = !open, role = Role.Button, onClickLabel = "Switch between time left and time sat") { showSat = !showSat },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                val phase = when {
                    pastGoal -> roundWord(beads.round)
                    else -> phaseWord(fraction, paused, false)
                }
                androidx.compose.material3.Text(phase.uppercase(), style = t(11.sp, FontWeight.ExtraBold, Focus.SaffronLight, 1.2.sp))
                val big = when {
                    open -> bigClock(elapsed)
                    showSat -> bigClock(elapsed)
                    else -> bigClock(limit - elapsed)
                }
                // The time fills the space inside the beads; hours step it down to fit.
                androidx.compose.foundation.text.BasicText(
                    big,
                    style = mono((84 * k).sp, FontWeight.Normal, Focus.Ink.copy(alpha = timeAlpha), (-0.042f).em).copy(lineHeight = 1.05.em, textAlign = TextAlign.Center),
                    maxLines = 1,
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = (40 * k).sp, maxFontSize = (84 * k).sp, stepSize = 2.sp),
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                )
                val sub = when {
                    pastGoal -> null
                    open -> "counting up · goal ${bigClock(limit.toLong())}"
                    showSat -> "sat of ${bigClock(limit.toLong())} · tap for time left"
                    else -> "left of ${bigClock(limit.toLong())} · tap for time sat"
                }
                if (sub != null) {
                    androidx.compose.material3.Text(sub, style = t(12.5.sp, FontWeight.Normal, Focus.ink(0.55f)), modifier = Modifier.padding(top = 2.dp))
                } else {
                    androidx.compose.material3.Text(
                        buildAnnotatedString {
                            append("counting up · ")
                            withStyle(SpanStyle(fontFamily = MeruMono.kicker.fontFamily, color = Focus.SaffronLight)) { append("+" + bigClock(elapsed - limit)) }
                            append(" past " + bigClock(limit.toLong()))
                        },
                        style = t(12.5.sp, FontWeight.Normal, Focus.ink(0.55f)),
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        val legend = if (pastGoal) {
            val metAt = session.sessionStartedAt + limit * 1000L + (session.elapsed() - elapsed * 1000L)
            val z = java.time.Instant.ofEpochMilli(metAt).atZone(java.time.ZoneId.systemDefault())
            "GOAL MET AT ${railClock(z.hour * 60 + z.minute, is24Now).uppercase()} · EXTRA MINUTES START A NEW ROUND"
        } else {
            beads.legend
        }
        androidx.compose.material3.Text(legend, style = mono(10.5.sp, FontWeight.SemiBold, Focus.ink(0.4f), 0.4.sp), modifier = Modifier.padding(top = 2.dp, start = 16.dp, end = 16.dp), textAlign = TextAlign.Center)

        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FactChip(planKicker, Focus.SaffronLight, planValue, planSmall)
            if (open) {
                // Whole minutes sat, as the board counts them (3:33 is 3 min).
                val week = kotlin.math.floor(facts.weekMinutes + elapsed / 60.0)
                FactChip("THIS WEEK", accent, durationWords(week), "of " + durationWords(facts.weekGoal))
                if (pastGoal) {
                    FactChip("EXTRA", Focus.Ink, "+" + durationWords(((elapsed - limit) / 60).toDouble()), "logged on top")
                } else {
                    FactChip("STRENGTH", accent, "${facts.strength} → ${facts.strengthIfKept}", "when you meet it")
                }
            } else {
                FactChip("STRENGTH", accent, "${facts.strength} → ${facts.strengthIfKept}", "when you finish")
                FactChip("MALA", Focus.Ink, "${facts.sits % 108} → ${facts.sits % 108 + 1}", "one bead each sit")
            }
        }

        Spacer(Modifier.weight(1f))
        if (open) {
            Spacer(Modifier.height(20.dp))
            PauseButton(paused, 84.dp) { if (paused) SessionTimerService.resume(context) else SessionTimerService.pause(context) }
        } else {
            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                Ghost("−5", "Five minutes less", 60.dp) {
                    val next = maxOf(elapsed.toInt() + 60, limit - 300)
                    SessionTimerService.adjustLimit(context, facts.habit.id, facts.habit.title, facts.habit.icon, next)
                }
                PauseButton(paused, 84.dp) { if (paused) SessionTimerService.resume(context) else SessionTimerService.pause(context) }
                Ghost("+5", "Five minutes more", 60.dp) {
                    SessionTimerService.adjustLimit(context, facts.habit.id, facts.habit.title, facts.habit.icon, limit + 300)
                }
            }
        }

        com.chiraglabs.meru.ui.components.SavedLinksCard(
            habitId = facts.habit.id,
            habitTitle = facts.habit.title,
            colors = com.chiraglabs.meru.ui.components.SavedCardColors(
                surface = Focus.Field,
                ink = Focus.Ink,
                ink2 = Focus.ink(0.6f),
                accent = accent,
                well = accent.copy(alpha = 0.16f),
                pill = Focus.Pill,
            ),
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp),
        )
        if (!open) {
            NoteField(note, { note = it }, "Add a note… what are you noticing?", Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp))
        }
        Spacer(Modifier.height(14.dp))
        if (confirm) {
            // The question above its buttons, so it never squeezes into a sliver on a narrow phone or large text.
            Column(
                Modifier
                    .padding(horizontal = 20.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0x2EB42F22))
                    .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 8.dp),
            ) {
                androidx.compose.material3.Text("Discard ${bigClock(elapsed)}? Nothing gets logged.", style = t(13.sp, FontWeight.Bold))
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    SmallButton("Keep going", Focus.Pill) { confirm = false }
                    SmallButton("Discard", Focus.Danger) {
                        SessionTimerService.cancel(context)
                        onDiscarded()
                    }
                }
            }
        } else if (open) {
            Column(Modifier.padding(horizontal = 20.dp).padding(top = 10.dp)) {
                BigButton("Finish and log ${bigClock(elapsed)}") { SessionTimerService.stop(context, note.trim()) }
                Box(
                    Modifier.fillMaxWidth().height(44.dp).padding(top = 6.dp).clickable(role = Role.Button) { confirm = true },
                    contentAlignment = Alignment.Center,
                ) { androidx.compose.material3.Text("Discard", style = t(14.sp, FontWeight.Bold, Focus.ink(0.55f))) }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.height(44.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { confirm = true }.padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) { androidx.compose.material3.Text("Discard", style = t(14.sp, FontWeight.Bold, Focus.ink(0.55f))) }
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Focus.Pill)
                        .clickable(role = Role.Button) { SessionTimerService.stop(context, note.trim()) }
                        .padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center,
                ) { androidx.compose.material3.Text("Finish and log ${bigClock(elapsed)}", style = t(14.sp, FontWeight.ExtraBold)) }
            }
        }
        Spacer(Modifier.height(if (open) 28.dp else 24.dp))
    }
    }
}

@Composable
private fun Pill(text: String, moon: Boolean = false) {
    Row(
        Modifier.height(30.dp).clip(RoundedCornerShape(15.dp)).background(Focus.Ghost).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(13.dp)) {
            val s = size.width / 24f
            if (moon) {
                val p = Path().apply {
                    moveTo(21f * s, 12.8f * s)
                    cubicTo(20.5f * s, 18f * s, 15f * s, 22f * s, 10f * s, 21f * s)
                    cubicTo(4f * s, 20f * s, 1.5f * s, 13f * s, 4f * s, 8f * s)
                    cubicTo(5.5f * s, 5f * s, 8f * s, 3.4f * s, 11.2f * s, 3f * s)
                    cubicTo(9f * s, 7f * s, 11f * s, 13f * s, 16f * s, 14f * s)
                    cubicTo(18f * s, 14.4f * s, 19.8f * s, 13.9f * s, 21f * s, 12.8f * s)
                    close()
                }
                drawPath(p, Focus.ink(0.8f))
            } else {
                val st = Stroke(2.2f * s, cap = StrokeCap.Round)
                drawCircle(Focus.ink(0.8f), 3.5f * s, Offset(7f * s, 12f * s), style = st)
                drawCircle(Focus.ink(0.8f), 3.5f * s, Offset(17f * s, 12f * s), style = st)
            }
        }
        Spacer(Modifier.width(6.dp))
        androidx.compose.material3.Text(text, style = t(11.5.sp, FontWeight.ExtraBold, Focus.ink(0.8f)))
    }
}

@Composable
private fun SmallButton(text: String, bg: Color, onClick: () -> Unit) {
    Box(
        Modifier.height(36.dp).clip(RoundedCornerShape(12.dp)).background(bg).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { androidx.compose.material3.Text(text, style = t(13.sp, FontWeight.ExtraBold, Color.White.takeIf { bg == Focus.Danger } ?: Focus.Ink)) }
}

@Composable
private fun BigButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(58.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Focus.Paper)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { androidx.compose.material3.Text(text, style = t(16.sp, FontWeight.ExtraBold, Focus.InkOnPaper)) }
}

@Composable
private fun NoteField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, pencil: Boolean = true) {
    Row(
        modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Focus.Field)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (pencil) {
            Canvas(Modifier.size(16.dp)) {
                val s = size.width / 24f
                val p = Path().apply { moveTo(4f * s, 20f * s); lineTo(8f * s, 20f * s); lineTo(19f * s, 9f * s); lineTo(15f * s, 5f * s); lineTo(4f * s, 16f * s); close() }
                drawPath(p, Focus.ink(0.5f), style = Stroke(2.2f * s, join = StrokeJoin.Round))
            }
            Spacer(Modifier.width(10.dp))
        }
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) androidx.compose.material3.Text(placeholder, style = t(14.sp, FontWeight.SemiBold, Focus.ink(0.45f)), maxLines = 1)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = t(14.sp, FontWeight.SemiBold),
                cursorBrush = SolidColor(Focus.SaffronLight),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
            )
        }
    }
}

// ── Landscape ───────────────────────────────────────────────────────────

@Composable
private fun FocusLandscape(
    session: TimerStateHolder.TimerState,
    elapsed: Long,
    facts: FocusFacts,
    accent: Color,
    onPortrait: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val open = session.limitSeconds == null
    // Today's minutes exclude this run until it is logged, so this holds for the whole run.
    val limit = session.limitSeconds ?: facts.openGoalSeconds()
    val beads = BeadClock.state(limit, elapsed, open)
    val paused = session.paused
    var chrome by rememberSaveable { mutableStateOf(true) }
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // Screen stays on; after a minute without a touch it dims.
    LaunchedEffect(lastTouch) {
        activity?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = -1f } }
        delay(60_000L)
        activity?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = 0.08f } }
    }
    DisposableEffect(Unit) {
        onDispose { activity?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = -1f } } }
    }
    val fraction = (elapsed.toFloat() / limit).coerceIn(0f, 1f)
    val chromeAlpha by animateFloatAsState(if (chrome) 1f else 0f, tween(280), label = "land.chrome")
    // The board draws no system bars here: hide them while landscape is up (a swipe brings them back).
    val view = LocalView.current
    DisposableEffect(Unit) {
        val bars = activity?.window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        onDispose { bars?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
    }
    BackHandler(onBack = onPortrait)
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                chrome = !chrome
                lastTouch = System.currentTimeMillis()
            },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 56.dp).padding(top = 24.dp).alpha(chromeAlpha),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.Text(facts.habit.title, style = t(17.sp, FontWeight.ExtraBold))
            Spacer(Modifier.width(10.dp))
            val phase = if (open && beads.goalMet) roundWord(beads.round) else phaseWord(fraction, paused, false)
            androidx.compose.material3.Text(phase, style = t(13.sp, FontWeight.ExtraBold, Focus.SaffronLight))
            Spacer(Modifier.weight(1f))
            Box(Modifier.height(28.dp).clip(RoundedCornerShape(14.dp)).background(Focus.Ghost).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Text("Screen stays on · dims after 1 min", style = t(11.5.sp, FontWeight.ExtraBold, Focus.ink(0.75f)))
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(Focus.Ghost).clickable(enabled = chrome, role = Role.Button, onClick = onPortrait)
                    .semantics { contentDescription = "Back to portrait" },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(18.dp)) {
                    val s = size.width / 24f
                    // Collapse arrows: M4 14v6h6 M20 10V4h-6 M4 20l6-6 M20 4l-6 6
                    val p = Path().apply {
                        moveTo(4f * s, 14f * s); lineTo(4f * s, 20f * s); lineTo(10f * s, 20f * s)
                        moveTo(20f * s, 10f * s); lineTo(20f * s, 4f * s); lineTo(14f * s, 4f * s)
                        moveTo(4f * s, 20f * s); lineTo(10f * s, 14f * s)
                        moveTo(20f * s, 4f * s); lineTo(14f * s, 10f * s)
                    }
                    drawPath(p, Focus.Ink, style = Stroke(2f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
        if (!chrome) {
            androidx.compose.material3.Text("TAP ANYWHERE FOR CONTROLS", style = mono(11.sp, FontWeight.SemiBold, Focus.ink(0.35f)), modifier = Modifier.padding(start = 56.dp, top = 30.dp))
        }
        // Header, then the clock in all the room left, then the controls, then the beads:
        // stacked, so the digits grow to fill any phone and never run under the controls.
        // The header's room shrinks as it fades, so the clock stays centred with the controls hidden too.
        val headerRoom by animateDpAsState(if (chrome) 68.dp else 30.dp, tween(280), label = "land.header")
        Column(Modifier.fillMaxSize().padding(top = headerRoom, bottom = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                // Five mono characters are about 3 em wide; the line under them takes 26 dp.
                val fit = minOf(maxHeight - 26.dp, (maxWidth - 112.dp) / 3.1f).coerceAtLeast(48.dp)
                val digits by animateDpAsState(fit, tween(280), label = "land.digits")
                val bigSize = with(LocalDensity.current) { digits.toSp() }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val big = if (open) bigClock(elapsed) else bigClock(limit - elapsed)
                    androidx.compose.material3.Text(
                        big,
                        style = mono(bigSize, FontWeight.Normal, Focus.Ink.copy(alpha = if (paused) 0.45f else 1f), bigSize * (-8f / 184f)).copy(
                            lineHeight = bigSize,
                            lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
                                androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
                                androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
                            ),
                        ),
                        maxLines = 1,
                        // Takes exactly its size in the layout, so the line under it always shows.
                        modifier = Modifier.height(digits).wrapContentHeight(unbounded = true),
                    )
                    val unitWord = if (beads.unitSeconds == 60) "minute" else "five minutes"
                    val sub = if (open) "counting up · goal ${bigClock(limit.toLong())} · each bead one $unitWord"
                    else "left of ${bigClock(limit.toLong())} · ${bigClock(elapsed)} sat · each bead one $unitWord"
                    androidx.compose.material3.Text(sub, style = t(14.sp, FontWeight.Bold, Focus.ink(0.55f)), maxLines = 1, modifier = Modifier.padding(top = 4.dp).alpha(if (chrome) 1f else 0.6f))
                }
            }
            AnimatedVisibility(visible = chrome, enter = expandVertically(MotionTokens.enterTween()) + fadeIn(MotionTokens.enterTween()), exit = shrinkVertically(MotionTokens.exitTween(160)) + fadeOut(MotionTokens.exitTween())) {
                Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp)) {
                    Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!open) Ghost("−5", "Five minutes less", 56.dp) {
                            SessionTimerService.adjustLimit(context, facts.habit.id, facts.habit.title, facts.habit.icon, maxOf(elapsed.toInt() + 60, limit - 300))
                        }
                        PauseButton(paused, 68.dp) { if (paused) SessionTimerService.resume(context) else SessionTimerService.pause(context) }
                        if (!open) Ghost("+5", "Five minutes more", 56.dp) {
                            SessionTimerService.adjustLimit(context, facts.habit.id, facts.habit.title, facts.habit.icon, limit + 300)
                        }
                    }
                    Box(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 56.dp)
                            .height(44.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(Focus.Pill)
                            .clickable(role = Role.Button) { SessionTimerService.stop(context) }
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) { androidx.compose.material3.Text("Finish and log", style = t(14.sp, FontWeight.ExtraBold)) }
                }
            }
            BeadStrip(
                beads,
                full = if (open && beads.goalMet) Focus.SaffronLight else accent,
                running = !paused,
                goalLit = beads.goalMet,
                modifier = Modifier.padding(start = 56.dp, end = 56.dp),
            )
        }
    }
}


// ── Finish ──────────────────────────────────────────────────────────────

private val Moods = listOf("Calm", "Restless", "Sleepy", "Focused")

@Composable
private fun FocusDone(
    done: TimerStateHolder.Finished,
    facts: FocusFacts,
    before: IntArray?,
    chime: TimerChimeOption,
    dndOn: Boolean,
    accent: Color,
    onMore: (String) -> Unit,
    onAgain: (String) -> Unit,
    onDone: (String) -> Unit,
) {
    var mood by rememberSaveable { mutableStateOf<String?>(null) }
    var line by rememberSaveable { mutableStateOf("") }
    fun note() = listOfNotNull(mood, line.trim().takeIf { it.isNotEmpty() }).joinToString(" · ")
    BackHandler { onDone(note()) }
    val (planKicker, planValue, planSmall) = planChip(facts, done.startedAt, DateFormat.is24HourFormat(LocalContext.current))
    val beads = BeadClock.state(done.seconds.toInt().coerceAtLeast(60), done.seconds.toInt().coerceAtLeast(60).toLong())
    // TimerDone board motion, on one clock in ms: beads pop 18 ms apart, the
    // burst pops at 60–260 ms over 720 ms, the check, title and chips rise at 0, 120, 220 ms.
    val reduce = com.chiraglabs.meru.ui.theme.rememberReduceMotion()
    val clock = remember(done.sessionId) { Animatable(0f) }
    LaunchedEffect(done.sessionId) { if (reduce) clock.snapTo(1200f) else clock.animateTo(1200f, tween(1200, easing = LinearEasing)) }
    val ms = clock.value
    // Taller than the board's 844: the ring grows with the room (230 up to 310).
    val ringK = (1f + (LocalConfiguration.current.screenHeightDp - 800).coerceAtLeast(0) / 400f).coerceAtMost(1.35f)
    val ring = 230.dp * ringK
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            val top = listOfNotNull(
                if (done.reachedGoal) chimeWords(chime) else null,
                if (dndOn) "Do Not Disturb restored" else null,
            ).joinToString(" · ")
            if (top.isNotEmpty()) {
                androidx.compose.material3.Text(top, style = t(12.sp, FontWeight.Bold, Focus.ink(0.6f)), modifier = Modifier.padding(top = 34.dp))
            } else {
                Spacer(Modifier.height(48.dp))
            }
            Box(Modifier.padding(top = 22.dp).size(ring), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(ring)) {
                    val s = size.width / 230f
                    val n = beads.count
                    // A long session's many beads pop over the same ~780 ms as the board's 20.
                    val step = if (n > 20) 360f / n else 18f
                    for (i in 0 until n) {
                        val a = -Math.PI / 2 + (i + 1) * (2 * Math.PI / (n + 1))
                        val p = Offset(115f * s + 96f * s * kotlin.math.cos(a).toFloat(), 115f * s + 96f * s * kotlin.math.sin(a).toFloat())
                        val (sc, al) = popAt(ms, i * step, 420f)
                        if (al > 0f) drawCircle(accent.copy(alpha = al), (if (n > 40) 4f else 7f) * s * sc, p)
                    }
                    val topBead = Offset(115f * s, 19f * s)
                    drawCircle(Focus.SaffronLight.copy(alpha = 0.3f), 18f * s, topBead)
                    drawCircle(Focus.SaffronLight, 10f * s, topBead)
                    if (done.reachedGoal) {
                        val colors = listOf(Focus.SaffronLight, accent, Focus.Ink, Color(0xFF82CB92))
                        for (i in 0 until 18) {
                            val a = i / 18.0 * Math.PI * 2 + 0.2
                            val rad = (105f + (i % 3) * 4f) * s
                            val (sc, al) = popAt(ms, 60f + (i % 6) * 40f, 720f)
                            if (al > 0f) drawCircle(colors[i % 4].copy(alpha = al), (if (i % 3 == 0) 3f else 2f) * s * sc, Offset(115f * s + rad * kotlin.math.cos(a).toFloat(), 115f * s + rad * kotlin.math.sin(a).toFloat()))
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(Modifier.size(40.dp).rise(ms, 0f)) {
                        val sc = size.width / 24f
                        val p = Path().apply { moveTo(20f * sc, 6f * sc); lineTo(9f * sc, 17f * sc); lineTo(4f * sc, 12f * sc) }
                        drawPath(p, Focus.SaffronLight, style = Stroke(2.6f * sc, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    androidx.compose.material3.Text(bigClock(done.seconds), style = mono(40.sp, FontWeight.Medium, spacing = (-1).sp).copy(lineHeight = 44.sp), modifier = Modifier.padding(top = 4.dp))
                }
            }
            androidx.compose.material3.Text(
                if (done.reachedGoal) "Complete. Well done." else "Logged. Well done.",
                style = t(24.sp, FontWeight.ExtraBold, spacing = (-0.4).sp, line = 30.sp),
                modifier = Modifier.padding(top = 18.dp).rise(ms, 120f),
            )
            androidx.compose.material3.Text(
                "+${durationWords(done.seconds / 60.0)} logged to ${facts.habit.title}",
                style = mono(13.sp, FontWeight.Medium, Focus.ink(0.7f)),
                modifier = Modifier.padding(top = 4.dp).rise(ms, 120f),
            )
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 18.dp).rise(ms, 220f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FactChip(planKicker, Focus.SaffronLight, planValue, planSmall, padV = 10.dp, valueSize = 14.sp)
                val streak = facts.streakIfKept
                FactChip(
                    "STRENGTH", accent,
                    (before?.get(0)?.let { "$it → " } ?: "") + facts.strength,
                    if (streak > 0) "$streak-day streak" else "keeps building",
                    padV = 10.dp, valueSize = 14.sp,
                )
                val bead = (facts.sits - 1).mod(108) + 1
                FactChip("MALA", Focus.Ink, "$bead / 108", if (bead == 108) "a full round" else "one more bead", padV = 10.dp, valueSize = 14.sp)
            }
            Column(
                Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 20.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Focus.Field)
                    .padding(14.dp),
            ) {
                androidx.compose.material3.Text("What did you notice?", style = t(13.sp, FontWeight.ExtraBold))
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Moods.forEach { m ->
                        val on = mood == m
                        Box(
                            Modifier
                                .height(34.dp)
                                .clip(RoundedCornerShape(17.dp))
                                .background(if (on) Focus.Paper else Focus.Pill)
                                .clickable(role = Role.RadioButton) { mood = if (on) null else m }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) { androidx.compose.material3.Text(m, style = t(12.5.sp, FontWeight.ExtraBold, if (on) Focus.InkOnPaper else Focus.Ink)) }
                    }
                }
                Box(Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(min = 40.dp), contentAlignment = Alignment.CenterStart) {
                    if (line.isEmpty()) androidx.compose.material3.Text("A line for the timeline (optional)", style = t(14.sp, FontWeight.SemiBold, Focus.ink(0.45f)))
                    BasicTextField(
                        value = line,
                        onValueChange = { line = it },
                        singleLine = true,
                        textStyle = t(14.sp, FontWeight.SemiBold),
                        cursorBrush = SolidColor(Focus.SaffronLight),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "A line for the timeline" },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 28.dp)) {
            Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DoneSecondary("+5 min") { onMore(note()) }
                DoneSecondary("Again") { onAgain(note()) }
            }
            BigButton("Done") { onDone(note()) }
        }
    }
}

@Composable
private fun RowScope.DoneSecondary(text: String, onClick: () -> Unit) {
    Box(
        Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(16.dp)).background(Focus.Pill).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { androidx.compose.material3.Text(text, style = t(14.sp, FontWeight.ExtraBold)) }
}

/** "Zen bell", "Singing bowl": the chime's name in sentence case. */
fun chimeWords(option: TimerChimeOption): String = when (option) {
    TimerChimeOption.SINGING_BOWL -> "Singing bowl"
    TimerChimeOption.ZEN_BELL -> "Zen bell"
    TimerChimeOption.CALM_HARP -> "Calm harp"
    TimerChimeOption.SYSTEM -> "System sound"
    TimerChimeOption.NONE -> "Silent"
}

/** The board's "pop" keyframes (0.6 → 1.15 → 1, fading in to 0.9) at [ms], starting at [delay] for [dur]. */
private fun popAt(ms: Float, delay: Float, dur: Float): Pair<Float, Float> {
    val p = ((ms - delay) / dur).coerceIn(0f, 1f)
    if (p <= 0f) return 0.6f to 0f
    val e = MotionTokens.StandardEasing.transform(p)
    return if (e < 0.6f) {
        val q = e / 0.6f
        (0.6f + 0.55f * q) to q
    } else {
        val q = (e - 0.6f) / 0.4f
        (1.15f - 0.15f * q) to (1f - 0.1f * q)
    }
}

/** The board's "rise": up 8 dp and in over 420 ms, starting at [delay] on the [ms] clock. */
private fun Modifier.rise(ms: Float, delay: Float): Modifier = graphicsLayer {
    val e = MotionTokens.StandardEasing.transform(((ms - delay) / 420f).coerceIn(0f, 1f))
    alpha = e
    translationY = (1f - e) * 8.dp.toPx()
}
