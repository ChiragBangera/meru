package com.chiraglabs.meru.ui.meru

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.DEFAULT_MOMENTS
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.clockRange
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.meru.Meru
import com.chiraglabs.meru.meru.MeruHandover
import com.chiraglabs.meru.meru.MeruLevel
import com.chiraglabs.meru.meru.MeruPrefs
import com.chiraglabs.meru.notifications.NotifKind
import com.chiraglabs.meru.notifications.NotifPrefs
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.HabitAccentPalette
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Meru setup (0.3 plan canvas: Meet, Over other apps, Hand over, Your pace). */
enum class MeruStep { MEET, OVER_APPS, HANDOVER, PACE }

/** The words each level shows: Your pace, and Settings › Meru. */
internal object LevelWords {
    fun title(l: MeruLevel) = when (l) {
        MeruLevel.LIGHT -> "Light touch"
        MeruLevel.BALANCED -> "Balanced"
        MeruLevel.ON_TRACK -> "Keep me on track"
    }

    fun line(l: MeruLevel) = when (l) {
        MeruLevel.LIGHT -> "At most once an hour. Things due within half an hour come as one. No evening check-in."
        MeruLevel.BALANCED -> "At most once every 20 minutes. Things due close together come as one. Morning and evening."
        MeruLevel.ON_TRACK -> "Up to every 10 minutes, plus one last call before a window closes."
    }

    /** Settings › Meru's How often row (Screens04 board 1: the cadence alone). */
    fun short(l: MeruLevel) = when (l) {
        MeruLevel.LIGHT -> "At most once an hour"
        MeruLevel.BALANCED -> "At most once every 20 minutes"
        MeruLevel.ON_TRACK -> "Up to every 10 minutes"
    }

    /** Where the peeks fall on the little line (dp from its left). */
    fun dots(l: MeruLevel) = when (l) {
        MeruLevel.LIGHT -> listOf(6, 50)
        MeruLevel.BALANCED -> listOf(2, 18, 36, 54)
        MeruLevel.ON_TRACK -> listOf(0, 11, 22, 33, 44, 55)
    }
}

/** Meru's card and its peeks need notifications allowed. */
internal fun notificationsOn(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

internal fun openAppNotificationSettings(context: Context) {
    context.startActivity(
        Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

/**
 * Asks for notifications, then [onAllowed]. Refused: [onRefused] (the setup
 * ends and today's reminders stay). Once Android has stopped asking, its own
 * settings page opens instead, so the button never goes dead.
 */
@Composable
internal fun rememberNotificationAsk(onAllowed: () -> Unit, onRefused: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        when {
            granted -> onAllowed()
            activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS) ->
                openAppNotificationSettings(context)
            else -> onRefused()
        }
    }
    return {
        when {
            notificationsOn(context) -> onAllowed()
            Build.VERSION.SDK_INT >= 33 -> launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            // Before Android 13 there's no dialog: only its settings page can turn them on.
            else -> openAppNotificationSettings(context)
        }
    }
}

/** Start Meru: the hand-over choices written, then every reminder moves to the card. */
object MeruSetup {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun start(
        context: Context,
        level: MeruLevel,
        summariesOn: Boolean,
        habitNudges: Map<Long, Int>,
        taskNudges: Map<Long, Int>,
        done: () -> Unit,
    ) {
        val app = context.applicationContext as MeruApp
        scope.launch {
            runCatching {
                if (habitNudges.isNotEmpty() || taskNudges.isNotEmpty()) app.repository.setNudges(habitNudges, taskNudges)
                turnOn(app, level, summariesOn)
            }
            withContext(Dispatchers.Main) { done() }
        }
    }

    /** The level and summaries chosen, then Meru on. */
    suspend fun turnOn(context: Context, level: MeruLevel, summariesOn: Boolean) {
        val app = context.applicationContext
        val prefs = MeruPrefs(app)
        prefs.setLevel(level)
        prefs.setMorningOn(summariesOn)
        prefs.setEveningOn(summariesOn)
        prefs.setMeetShown()
        Meru.setOn(app, true)
    }

    fun markMeetShown(context: Context) {
        val app = context.applicationContext
        scope.launch { MeruPrefs(app).setMeetShown() }
    }
}

/**
 * The setup from Settings › Meru or What's new: Meet, Hand over, Your pace.
 * Back works on each step; leaving early changes nothing. [onStarted] after
 * Start Meru, [onLeave] for Not now, back from Meet, or notifications refused.
 */
@Composable
fun MeruSetupFlow(onStarted: () -> Unit, onLeave: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as MeruApp
    val notif = remember { NotifPrefs(context) }
    val meru = remember { MeruPrefs(context) }
    val habits by app.repository.allHabits.collectAsState(initial = null)
    val tasks by app.repository.tasks.collectAsState(initial = null)
    val moments by app.repository.moments.collectAsState(initial = DEFAULT_MOMENTS)
    val kinds by notif.all.collectAsState(initial = emptyMap())
    val quietOn by notif.quiet.collectAsState(initial = true)
    val savedLevel by meru.level.collectAsState(initial = MeruLevel.BALANCED)
    val is24 = rememberIs24Hour()

    var step by rememberSaveable { mutableStateOf(MeruStep.MEET) }
    var level by rememberSaveable { mutableStateOf<MeruLevel?>(null) }
    val on = remember { mutableStateMapOf<String, Boolean>() }
    var starting by remember { mutableStateOf(false) }

    val summaries = listOf(NotifKind.OVERDUE, NotifKind.MORNING, NotifKind.EVENING_PLAN).count { kinds[it] != false }
    val plan = remember(habits, tasks, moments, summaries, is24) {
        val h = habits ?: return@remember null
        val t = tasks ?: return@remember null
        MeruHandover.build(h, t, moments, Schedule.startOfDayMillis(System.currentTimeMillis()), summaries, summariesOn = true, is24 = is24)
    }

    // Phones that can show the bead get the Over other apps step; already allowed, it passes by itself.
    val bead = remember { OverApps.offerable(context) }
    val steps = if (bead) 4 else 3
    val afterMeet = {
        when {
            !bead -> step = MeruStep.HANDOVER
            OverApps.allowed(context) -> {
                OverApps.choose(context, true)
                step = MeruStep.HANDOVER
            }
            else -> step = MeruStep.OVER_APPS
        }
    }
    val ask = rememberNotificationAsk(onAllowed = afterMeet, onRefused = onLeave)
    val openOverApps = rememberOverAppsAsk(onAllowed = { step = MeruStep.HANDOVER })
    BackHandler {
        when (step) {
            MeruStep.MEET -> onLeave()
            MeruStep.OVER_APPS -> step = MeruStep.MEET
            MeruStep.HANDOVER -> step = if (bead && !OverApps.allowed(context)) MeruStep.OVER_APPS else MeruStep.MEET
            MeruStep.PACE -> step = MeruStep.HANDOVER
        }
    }

    MeruSteps(step) { s ->
        when (s) {
            MeruStep.MEET -> MeruMeetScreen(
                insets = false,
                bead = bead,
                onSetUp = ask,
                onNotNow = {
                    MeruSetup.markMeetShown(context)
                    onLeave()
                },
            )
            MeruStep.OVER_APPS -> MeruOverAppsScreen(
                kicker = "2 OF 4 · ONE PERMISSION",
                insets = false,
                onOpen = openOverApps,
                onSkip = {
                    OverApps.choose(context, false)
                    step = MeruStep.HANDOVER
                },
            )
            MeruStep.HANDOVER -> MeruHandoverScreen(
                plan = plan,
                on = on,
                onToggle = { key, v -> on[key] = v },
                insets = false,
                steps = steps,
                onNext = { step = MeruStep.PACE },
            )
            MeruStep.PACE -> MeruPaceScreen(
                level = level ?: savedLevel,
                onLevel = { level = it },
                quiet = if (quietOn) quietRange(moments, is24) else "Off",
                morning = if (plan?.let { on[MeruHandover.SUMMARIES] ?: it.summaries.on } != false) wakeWords(moments, is24) else "Off",
                insets = false,
                steps = steps,
                onStart = start@{
                    if (starting) return@start
                    val p = plan ?: return@start
                    starting = true
                    val (h, t) = MeruHandover.nudges(p, on, habits.orEmpty(), tasks.orEmpty())
                    MeruSetup.start(
                        context,
                        level = level ?: savedLevel,
                        summariesOn = on[MeruHandover.SUMMARIES] ?: p.summaries.on,
                        habitNudges = h,
                        taskNudges = t,
                        done = onStarted,
                    )
                },
            )
        }
    }
}

/** The three steps slide like onboarding: forward from the right, back from the left. */
@Composable
internal fun MeruSteps(step: MeruStep, content: @Composable (MeruStep) -> Unit) {
    AnimatedContent(
        targetState = step,
        transitionSpec = {
            val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
            (slideInHorizontally(MotionTokens.sheetIn()) { it / 4 * dir } + fadeIn(MotionTokens.sheetIn()))
                .togetherWith(slideOutHorizontally(MotionTokens.sheetOut()) { -it / 4 * dir } + fadeOut(MotionTokens.sheetOut()))
        },
        label = "meruSetup",
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
    ) { content(it) }
}

/** "22:30–6:15": Bedtime to Waking up. */
internal fun quietRange(moments: List<MomentEntity>, is24: Boolean): String {
    val sorted = moments.sortedBy { it.minuteOfDay }
    val wake = sorted.firstOrNull()?.minuteOfDay ?: (7 * 60)
    val bed = sorted.lastOrNull()?.minuteOfDay ?: (22 * 60 + 30)
    return clockRange(bed, wake, is24)
}

internal fun wakeWords(moments: List<MomentEntity>, is24: Boolean): String =
    clockWords(moments.minByOrNull { it.minuteOfDay }?.minuteOfDay ?: (7 * 60), is24)

/** A setup page: content that scrolls, and the button pinned at the foot. */
@Composable
private fun SetupPage(insets: Boolean, bottom: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .then(if (insets) Modifier.statusBarsPadding().navigationBarsPadding() else Modifier),
    ) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), content = content)
        Column(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = bottom,
        )
    }
}

@Composable
private fun SetupTitle(kicker: String, title: String, size: Float = 28f, line: Float = 34f, spacing: Float = -0.5f) {
    MeruKicker(kicker)
    Text(
        title,
        style = text(size, line, FontWeight.ExtraBold, spacing),
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.semantics { heading() },
    )
}

// ── 1 · Meet Meru ───────────────────────────────────────────────────────

/**
 * Meet Meru. [bead]: this phone can show the bead (0.3, Meet03 board: 1 of 4);
 * otherwise 0.2's Meet with the card peeking (1 of 3), as Android Go keeps.
 */
@Composable
fun MeruMeetScreen(insets: Boolean, onSetUp: () -> Unit, onNotNow: () -> Unit, bead: Boolean = OverApps.offerable(LocalContext.current)) {
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    SetupPage(
        insets = insets,
        bottom = {
            MeruPrimary(if (bead) "Set up the bead" else "Set up the card", onClick = onSetUp)
            MeruQuiet("Not now, keep notifications", onClick = onNotNow)
        },
    ) {
        val top = if (insets) 16.dp else 8.dp
        if (bead) MeetBeadHero(Modifier.padding(start = 16.dp, end = 16.dp, top = top))
        else MeetHero(Modifier.padding(start = 16.dp, end = 16.dp, top = top))
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (bead) {
                SetupTitle("NEW · 1 OF 4", "Meet the bead. It blooms when it is time.", size = 30f, line = 36f, spacing = -0.6f)
                Text(
                    "It rests at the edge of your screen, over any app, holding what is left today. When something is due it opens like a lotus and shows you what to do.",
                    style = text(15f, 23f),
                    color = ink2,
                )
            } else {
                SetupTitle("NEW · 1 OF 3", "Meet the card, one quiet place that knows your day.", size = 30f, line = 36f, spacing = -0.6f)
                Text(
                    "It sits in your notifications holding what is left today. When something is due it shows itself for a moment, without a sound, with what to do.",
                    style = text(15f, 23f),
                    color = ink2,
                )
            }
        }
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Feature(MutedIcon, "Your phone goes silent", "No more pings. Not even timers chime.", ink, ink2)
            if (bead) Feature(TickIcon, "One tap from anywhere", "Start, finish or move things without opening the app.", ink, ink2)
            else Feature(TickIcon, "One tap from the card", "Start, finish or move things without opening the app.", ink, ink2)
        }
    }
}

@Composable
private fun Feature(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, line: String, ink: Color, ink2: Color) {
    Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(
            Modifier.size(36.dp).elevation(Elevation.E1, CircleShape).clip(CircleShape).background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = ink, modifier = Modifier.size(17.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = text(15f, 20f, FontWeight.ExtraBold), color = ink)
            Text(line, style = text(13f, 19f), color = ink2)
        }
    }
}

/** The board's picture: the card peeking over an app, today's mala, "One card · any app · no sound". */
@Composable
private fun MeetHero(modifier: Modifier) {
    val shape = RoundedCornerShape(32.dp)
    Box(
        modifier
            .fillMaxWidth()
            .height(270.dp)
            .meruHero(shape, glowX = 0.7f, glowY = 0.4f)
            .semantics(mergeDescendants = true) {
                contentDescription = "Meru’s card peeking at the top of the screen: Read, after lunch, until 14:00. 20 min, 5 left today. Start Read, Later, Not today."
            },
    ) {
        // The app behind, faint.
        Column(
            Modifier.padding(start = 22.dp, end = 22.dp, top = 140.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val faint = HeroInk.copy(alpha = 0.2f)
            Box(Modifier.fillMaxWidth(0.64f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(faint))
            Box(Modifier.fillMaxWidth(0.92f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(faint))
            Box(Modifier.fillMaxWidth(0.84f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(faint))
            Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(40.dp).clip(RoundedCornerShape(12.dp)).background(faint))
        }
        PeekMock(Modifier.padding(start = 14.dp, end = 14.dp, top = 16.dp))
        Row(Modifier.padding(start = 22.dp, top = 200.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf(0xFFB0ADFB, 0xFFDF9ED9, 0xFF82CB92, 0xFF71C1F7).forEach { Box(Modifier.size(10.dp).clip(CircleShape).background(Color(it))) }
            listOf(0xFF4FCDCD, 0xFFDCAF61).forEach { Box(Modifier.size(10.dp).border(2.dp, Color(it), CircleShape)) }
            repeat(2) { Box(Modifier.size(10.dp).border(2.dp, HeroInk, RoundedCornerShape(3.dp))) }
            Box(Modifier.size(10.dp).border(2.dp, Color(0xFFBEB6AC), CircleShape))
        }
        Text(
            "ONE CARD · ANY APP · NO SOUND",
            style = MeruMono.kicker.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
            color = HeroInk.copy(alpha = 0.6f),
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 22.dp, bottom = 18.dp),
        )
    }
}

/** A peek as Android shows it, drawn in the theme's own shade colours. */
@Composable
private fun PeekMock(modifier: Modifier) {
    val dark = isDarkScheme
    val shape = RoundedCornerShape(20.dp)
    val bg = if (dark) InkSaffron.LiftedDark else Color.White
    val title = if (dark) InkSaffron.InkDark else Color(0xFF1F1F1F)
    val body = if (dark) InkSaffron.Ink2Dark else Color(0xFF4A4A4A)
    val head = if (dark) InkSaffron.Ink2Dark else Color(0xFF5E5E5E)
    Column(
        modifier
            .fillMaxWidth()
            .dropShadow(shape, Shadow(radius = 30.dp, color = Color.Black.copy(alpha = 0.45f), offset = DpOffset(0.dp, 12.dp)))
            .clip(shape)
            .background(bg)
            .padding(start = 13.dp, end = 13.dp, top = 11.dp, bottom = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.size(18.dp).clip(CircleShape).background(if (dark) InkSaffron.InkDark else InkSaffron.Ink), contentAlignment = Alignment.Center) {
                Icon(MeruMark, null, tint = InkSaffron.Saffron, modifier = Modifier.size(11.dp))
            }
            Text("Meru · now", style = text(11f, 14f, FontWeight.SemiBold), color = head)
        }
        Text("Read · after lunch, until 14:00", style = text(13.5f, 18f, FontWeight.ExtraBold), color = title, modifier = Modifier.padding(top = 5.dp))
        Text("20 min · 5 left today", style = text(12f, 17f, FontWeight.Medium), color = body)
        Row(Modifier.padding(top = 2.dp).offset(x = (-9).dp)) {
            listOf("Start Read" to kickerColor(), "Later" to head, "Not today" to head).forEach { (label, color) ->
                Box(Modifier.height(34.dp).padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
                    Text(label, style = text(12f, 16f, FontWeight.ExtraBold), color = color)
                }
            }
        }
    }
}

// ── 2 · Hand over ───────────────────────────────────────────────────────

@Composable
fun MeruHandoverScreen(
    plan: MeruHandover.Plan?,
    on: Map<String, Boolean>,
    onToggle: (String, Boolean) -> Unit,
    insets: Boolean,
    steps: Int = 3,
    onNext: () -> Unit,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val total = plan?.total ?: 0
    SetupPage(
        insets = insets,
        bottom = {
            MeruPrimary(
                when (total) {
                    0 -> "Continue"
                    1 -> "Hand over 1 reminder"
                    else -> "Hand over $total reminders"
                },
                onClick = { if (plan != null) onNext() },
            )
        },
    ) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = if (insets) 28.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SetupTitle("${steps - 1} OF $steps · HAND OVER", "Your reminders, handed to Meru")
            Text(
                if (total == 0) {
                    buildAnnotatedString { append("Nothing reminds you yet. Meru holds your day on one quiet card and shows itself only when it helps.") }
                } else {
                    buildAnnotatedString {
                        append("These send up to ")
                        withStyle(SpanStyle(fontFamily = MeruMono.kicker.fontFamily, fontWeight = FontWeight.Bold, color = ink)) { append("$total") }
                        append(if (total == 1) " notification" else " notifications")
                        append(" on a full day. Meru takes them all, silently, and shows itself only when it helps.")
                    }
                },
                style = text(14.5f, 22f),
                color = ink2,
            )
        }
        if (plan == null) return@SetupPage
        if (plan.habits.isNotEmpty()) {
            MeruCap("HABITS", Modifier.padding(top = 0.dp))
            MeruPanel {
                plan.habits.forEachIndexed { i, row -> HandoverRow(row, on[row.key] ?: row.on, divider = i > 0, onToggle) }
            }
        }
        MeruCap(if (plan.tasks != null) "TASKS AND SUMMARIES" else "SUMMARIES")
        MeruPanel {
            plan.tasks?.let { HandoverRow(it, on[it.key] ?: it.on, divider = false, onToggle) }
            HandoverRow(plan.summaries, on[plan.summaries.key] ?: plan.summaries.on, divider = plan.tasks != null, onToggle)
        }
        Text(
            "Switched off, a habit or task is Quiet: it stays on the card and never peeks.",
            style = text(12f, 17f),
            color = ink2,
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 8.dp),
        )
        Text(
            buildAnnotatedString {
                append("Something you must not miss, like medicine? Mark it ")
                withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold)) { append("Firm") }
                append(" in its habit: it peeks even when Meru is holding back, and leads the card until you act. Still no sound.")
            },
            style = text(13f, 19f),
            color = ink,
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(if (isDarkScheme) InkSaffron.SaffronWashDark else InkSaffron.SaffronWash)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun HandoverRow(row: MeruHandover.Row, checked: Boolean, divider: Boolean, onToggle: (String, Boolean) -> Unit) {
    val dark = isDarkScheme
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val sunken = MaterialTheme.colorScheme.surfaceContainerHigh
    val (disc, dot, square) = when {
        row.key == MeruHandover.TASKS -> Triple(sunken, ink, true)
        row.key == MeruHandover.SUMMARIES -> Triple(sunken, ink2, false)
        row.colorKey != null -> HabitAccentPalette.resolve(row.colorKey, row.habitId, dark).let { Triple(it.container, it.main, false) }
        else -> Triple(if (dark) InkSaffron.LiftedDark else Color(0xFFF0EEEB), if (dark) InkSaffron.Ink2Dark else Color(0xFF7E766C), false)
    }
    Column(Modifier.fillMaxWidth()) {
        if (divider) Box(Modifier.fillMaxWidth().height(1.dp).background(hairlineColor()))
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(value = checked, role = Role.Switch) { onToggle(row.key, it) }
                .semantics(mergeDescendants = true) { stateDescription = if (checked) "Handed to Meru" else "Quiet" }
                .heightIn(min = 52.dp)
                .padding(start = 16.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(30.dp).clip(CircleShape).background(disc), contentAlignment = Alignment.Center) {
                Box(Modifier.size(9.dp).clip(if (square) RoundedCornerShape(2.dp) else CircleShape).background(dot))
            }
            Column(Modifier.weight(1f)) {
                Text(row.title, style = text(14f, 19f, FontWeight.Bold), color = ink)
                Text(row.line, style = text(12f, 16f, FontWeight.Medium), color = ink2)
            }
            if (row.count > 0) Text(
                "${row.count}",
                style = MeruMono.kicker.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp, textDecoration = TextDecoration.LineThrough),
                color = ink2,
                modifier = Modifier.semantics { contentDescription = if (row.count == 1) "1 a day" else "${row.count} a day" },
            )
            MeruSwitch(checked = checked, onCheckedChange = null)
        }
    }
}

// ── 3 · Your pace ───────────────────────────────────────────────────────

@Composable
fun MeruPaceScreen(level: MeruLevel, onLevel: (MeruLevel) -> Unit, quiet: String, morning: String, insets: Boolean, steps: Int = 3, onStart: () -> Unit) {
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    // 0.4 Pace04 board: the bead's words once Over other apps is allowed; skipped, the 0.2 words stay.
    val context = LocalContext.current
    val bead = OverApps.allowed(context) && com.chiraglabs.meru.meru.MeruPrefs.beadOnNow(context)
    SetupPage(insets = insets, bottom = { MeruPrimary("Start", onClick = onStart) }) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = if (insets) 28.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SetupTitle("$steps OF $steps · YOUR PACE", "How often may Meru show itself?")
            Text(
                if (bead) "The bead rests at the edge of your screen. When something is due it opens like a lotus for a few seconds, then folds back. It never makes a sound."
                else "When something is due, the card shows at the top of your screen for a few seconds. It never makes a sound.",
                style = text(14f, 21f),
                color = ink2,
            )
        }
        LevelCards(level, onLevel, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp))
        MeruPanel(Modifier.padding(top = 16.dp), radius = 20.dp) {
            MeruRow("Quiet hours", if (bead) "Bedtime to Waking up · the bead turns to night and nothing opens" else "Bedtime to Waking up · no peeks, the card still updates", divider = false, minHeight = 58.dp) { MeruValue(quiet, mono = true, color = MaterialTheme.colorScheme.onSurface) }
            MeruRow("Morning summary", if (bead) "First unlock after Waking up: the day, last night, anything overdue" else "At Waking up: the day, last night, anything overdue", divider = true, minHeight = 58.dp) { MeruValue(morning, mono = true, color = MaterialTheme.colorScheme.onSurface) }
        }
        Text(
            "Any single habit can be set lighter or firmer on its own screen.",
            style = text(12f, 17f),
            color = ink2,
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 8.dp),
        )
    }
}

/** Light touch, Balanced (suggested), Keep me on track: radio cards with where the peeks fall. */
@Composable
internal fun LevelCards(level: MeruLevel, onLevel: (MeruLevel) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MeruLevel.entries.forEach { l -> LevelCard(l, l == level) { onLevel(l) } }
    }
}

@Composable
private fun LevelCard(level: MeruLevel, selected: Boolean, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(2.dp, if (selected) ink else Color.Transparent, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            // Unselected: the board's stone ring; in dark the app's radio grey, which reads on the dark card.
            Modifier.size(22.dp).border(2.dp, if (selected) ink else if (isDarkScheme) com.chiraglabs.meru.ui.theme.Roles.ink3 else com.chiraglabs.meru.ui.theme.Roles.switchOff, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Box(Modifier.size(10.dp).clip(CircleShape).background(ink))
        }
        Column(Modifier.weight(1f)) {
            Text(
                buildAnnotatedString {
                    append(LevelWords.title(level))
                    if (level == MeruLevel.BALANCED) {
                        // A no-break space keeps the dot with the word when the line wraps.
                        withStyle(SpanStyle(fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = kickerColor())) { append(" ·\u00A0SUGGESTED") }
                    }
                },
                style = text(15f, 20f, FontWeight.ExtraBold),
                color = ink,
            )
            Text(LevelWords.line(level), style = text(12.5f, 18f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        PeekLine(LevelWords.dots(level))
    }
}

/** A short line with a glowing bead where each peek may fall. */
@Composable
private fun PeekLine(dots: List<Int>) {
    Box(
        Modifier
            .width(64.dp)
            .height(10.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .semantics { invisibleToUser() },
    ) {
        dots.forEach { x ->
            Box(
                Modifier
                    .offset(x = x.dp, y = 1.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            0f to Color(0xFFFFF5DC), 0.24f to Color(0xFFFFD486), 0.56f to Color(0xFFF7A23A), 1f to Color(0xFFDC6C38),
                        ),
                    ),
            )
        }
    }
}

// ── 2 · Over other apps ─────────────────────────────────────────────────

/**
 * Android's Display over other apps switch (0.3 plan: OverApps03, notes03).
 * It lives on Android's own settings page: Android 11 and up opens the whole
 * list; 8 to 10 open Meru's own switch.
 */
object OverApps {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun allowed(context: Context): Boolean = android.provider.Settings.canDrawOverlays(context)

    fun intent(context: Context): Intent =
        Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${context.packageName}"))

    /** The bead is on offer: not Android Go, and the phone has the settings page (notes: else 0.2's Meet, no step). */
    fun offerable(context: Context): Boolean =
        com.chiraglabs.meru.meru.MeruBead.supported(context) &&
            context.packageManager.resolveActivity(intent(context), 0) != null

    /** Over other apps on or off in Meru's own settings, then Meru shows it (or the card alone) at once. */
    fun choose(context: Context, on: Boolean) {
        val app = context.applicationContext
        scope.launch {
            MeruPrefs(app).setBeadOn(on)
            Meru.update(app)
        }
    }
}

/**
 * Opens Android's page; back in the app with it allowed, Over other apps turns
 * on and [onAllowed] moves on by itself. Still off: the step stays, its button
 * as it was. Android can take a moment to report the change, so it looks twice.
 */
@Composable
internal fun rememberOverAppsAsk(onAllowed: () -> Unit): () -> Unit {
    val context = LocalContext.current
    var asked by rememberSaveable { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        if (!asked) return@LifecycleEventEffect
        scope.launch {
            repeat(3) {
                if (OverApps.allowed(context)) {
                    asked = false
                    OverApps.choose(context, true)
                    onAllowed()
                    return@launch
                }
                kotlinx.coroutines.delay(400)
            }
        }
    }
    return {
        if (OverApps.allowed(context)) {
            OverApps.choose(context, true)
            onAllowed()
        } else {
            asked = true
            runCatching { context.startActivity(OverApps.intent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
}

/**
 * The Over other apps step: what Android's page will look like, three steps,
 * what the permission can't do. [kicker]: "2 OF 4 · ONE PERMISSION" in setup,
 * "ONE PERMISSION" alone from What's new or Settings › Meru.
 */
@Composable
fun MeruOverAppsScreen(kicker: String, insets: Boolean, onOpen: () -> Unit, onSkip: () -> Unit) {
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    SetupPage(
        insets = insets,
        bottom = {
            MeruPrimary("Open settings", onClick = onOpen)
            MeruQuiet("Skip: keep the card in the notification only", size = 13.5f, onClick = onSkip)
        },
    ) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = if (insets) 28.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SetupTitle(kicker, "Let Meru sit on top of other apps")
            Text(
                "Android keeps this switch on its own settings page, not in a pop-up. It takes about ten seconds.",
                style = text(14.5f, 22f),
                color = ink2,
            )
        }
        AndroidListMock()
        Column(
            Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OverStep(1, buildAnnotatedString { append("Tap "); bold("Open settings"); append(" below.") })
            OverStep(2, buildAnnotatedString { append("Find "); bold("Meru"); append(" in the list and tap it.") })
            OverStep(3, buildAnnotatedString { append("Turn it on and press back. The bead appears at the edge.") })
        }
        Column(
            Modifier
                .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 8.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(if (isDarkScheme) InkSaffron.LiftedDark else InkSaffron.Settled)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Promise(LockIcon, buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)) { append("It only draws the bead.") }
                append(" Meru cannot see, read or tap anything in other apps.")
            })
            Promise(HiddenIcon, buildAnnotatedString { append("Banking apps and system screens can hide it. That is expected.") })
        }
    }
}

private fun androidx.compose.ui.text.AnnotatedString.Builder.bold(words: String) {
    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(words) }
}

private val LockIcon by lazy { strokeIcon("OverLock", "M7 11h10a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-6a2 2 0 0 1 2-2zM8 11V8a4 4 0 0 1 8 0v3") }
private val HiddenIcon by lazy { strokeIcon("OverHidden", "M3 12s3.5-7 9-7 9 7 9 7-3.5 7-9 7-9-7-9-7zM4 4l16 16") }
private val BackChevron by lazy { strokeIcon("OverBack", "M15 5l-7 7 7 7") }
private val NextChevron by lazy { strokeIcon("OverNext", "M9 5l7 7-7 7") }
private val MarkSaffron = Color(0xFFE8891A)

@Composable
private fun OverStep(n: Int, words: androidx.compose.ui.text.AnnotatedString) {
    Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(26.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface), contentAlignment = Alignment.Center) {
            Text("$n", style = MeruMono.kicker.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp), color = MaterialTheme.colorScheme.background)
        }
        Text(words, style = text(14f, 21f), color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 2.dp).weight(1f))
    }
}

@Composable
private fun Promise(icon: androidx.compose.ui.graphics.vector.ImageVector, words: androidx.compose.ui.text.AnnotatedString) {
    Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 1.dp).size(17.dp))
        Text(words, style = text(13f, 19f), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
    }
}

/** The app's mark as Android's lists show it: the sun on the horizon, saffron on ink. */
@Composable
private fun AppTile(size: androidx.compose.ui.unit.Dp, radius: androidx.compose.ui.unit.Dp, glyph: androidx.compose.ui.unit.Dp) {
    val shape = RoundedCornerShape(radius)
    Box(
        Modifier.size(size).clip(shape).background(InkSaffron.Ink)
            .then(if (isDarkScheme) Modifier.border(1.dp, Color.White.copy(alpha = 0.14f), shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) { Icon(MeruMark, null, tint = MarkSaffron, modifier = Modifier.size(glyph)) }
}

/** The mock's title bar: "‹ Display over other apps". */
@Composable
private fun MockHeader(vertical: androidx.compose.ui.unit.Dp) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = vertical), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(BackChevron, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Text("Display over other apps", style = text(15f, 20f, FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(hairlineColor()))
}

@Composable
private fun MockCard(description: String, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Column(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 20.dp)
            .fillMaxWidth()
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .semantics(mergeDescendants = true) { contentDescription = description },
        content = content,
    )
}

/** Android's whole list, Meru in it marked Not allowed. */
@Composable
private fun AndroidListMock() {
    val skel = if (isDarkScheme) InkSaffron.LiftedDark else InkSaffron.Sunken
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    MockCard("What you will see: Android’s Display over other apps list, with Meru in it, marked Not allowed") {
        MockHeader(12.dp)
        listOf(96.dp to "Allowed", 72.dp to "Not allowed").forEach { (w, sub) ->
            Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(skel))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.width(w).height(10.dp).clip(RoundedCornerShape(5.dp)).background(skel))
                    Text(sub, style = text(12f, 15f), color = ink2)
                }
            }
        }
        val mark = RoundedCornerShape(16.dp)
        Row(
            Modifier
                .padding(start = 6.dp, end = 6.dp, top = 2.dp, bottom = 6.dp)
                .fillMaxWidth()
                .height(48.dp)
                .clip(mark)
                .background(MarkSaffron.copy(alpha = 0.10f))
                .border(2.dp, MarkSaffron.copy(alpha = 0.5f), mark)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppTile(32.dp, 10.dp, 19.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Meru", style = text(15f, 18f, FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface)
                Text("Not allowed", style = text(12f, 15f), color = ink2)
            }
            Icon(NextChevron, null, tint = ink2, modifier = Modifier.size(18.dp))
        }
    }
}
