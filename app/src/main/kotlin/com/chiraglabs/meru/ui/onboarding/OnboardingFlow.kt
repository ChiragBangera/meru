package com.chiraglabs.meru.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.notifications.NotifKind
import com.chiraglabs.meru.notifications.NotifPrefs
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.components.TimeOfDayDialog
import com.chiraglabs.meru.ui.components.habitImageVector
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.habits.HabitEditorSheet
import com.chiraglabs.meru.ui.settings.UsuallyWell
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.HabitAccentPalette
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.TextStyle as DayStyle
import java.util.Locale

private const val WELCOME = 0
private const val PICK = 1
private const val TIME = 2
private const val REMIND = 3
// Meet Meru right after onboarding asks for notifications (plan canvas, decision 7).
private const val MEET = 4
// 0.3: Display over other apps, for phones that can show the bead.
private const val OVER_APPS = 5
private const val HANDOVER = 6
private const val PACE = 7
private const val FIRST_DAY = 8
private val STEP_ORDER = listOf(WELCOME, PICK, TIME, MEET, OVER_APPS, HANDOVER, PACE, REMIND, FIRST_DAY)

/**
 * Onboarding (Onboard1-5): Welcome, Pick practices, Set the time, Reminders,
 * Your first day. Shown once on a fresh install, in place of the app.
 * [onDone] opens Today.
 */
@Composable
fun OnboardingFlow(onDone: () -> Unit) {
    val app = LocalContext.current.applicationContext as MeruApp
    val context = LocalContext.current
    val vm: OnboardingViewModel = viewModel(
        factory = OnboardingViewModelFactory(app.repository, app.settings, NotifPrefs(context)),
    )
    val draft by vm.draft.collectAsStateWithLifecycle()
    // A fresh install's first screen is fully drawn as soon as it shows.
    androidx.activity.compose.ReportDrawn()
    val own by vm.own.collectAsStateWithLifecycle()
    var step by rememberSaveable { mutableIntStateOf(WELCOME) }
    var forward by remember { mutableStateOf(true) }
    val go: (Int) -> Unit = { next ->
        // Reminders now come after Meru's steps (0.4): slide by the flow's order, not the step numbers.
        forward = STEP_ORDER.indexOf(next) > STEP_ORDER.indexOf(step)
        if (next == TIME) vm.startTimes()
        step = next
    }
    // Only own habits picked: they have their plan already, so there is no time to set.
    // 0.4 decision 1: Meru is how the app reminds you. Setting the time leads straight into
    // Meru's setup; the classic Reminders step comes only after "Not now" on Meet Meru.
    val afterPick = if (draft.picks.isEmpty()) MEET else TIME
    val beforeMeet = if (draft.picks.isEmpty()) PICK else TIME

    // Meru's three steps, held here so going back keeps what was chosen.
    val meruChoice by vm.meru.collectAsStateWithLifecycle()
    val meruOn = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    var meruLevel by rememberSaveable { mutableStateOf(com.chiraglabs.meru.meru.MeruLevel.BALANCED) }
    val is24 = rememberIs24Hour()
    val kinds by remember { NotifPrefs(context).all }.collectAsStateWithLifecycle(initialValue = emptyMap())
    val quietOn by remember { NotifPrefs(context).quiet }.collectAsStateWithLifecycle(initialValue = true)
    val obMoments by vm.moments.collectAsStateWithLifecycle()
    val beforeFirstDay = if (meruChoice != null) PACE else REMIND
    val bead = remember { com.chiraglabs.meru.ui.meru.OverApps.offerable(context) }
    val meruSteps = if (bead) 4 else 3
    val overApps = com.chiraglabs.meru.ui.meru.OverApps
    val afterMeet = {
        when {
            !bead -> go(HANDOVER)
            // Already allowed (a reinstall): nothing to ask, so the step passes by itself.
            overApps.allowed(context) -> {
                overApps.choose(context, true)
                go(HANDOVER)
            }
            else -> go(OVER_APPS)
        }
    }
    val ask = com.chiraglabs.meru.ui.meru.rememberNotificationAsk(onAllowed = afterMeet, onRefused = { go(FIRST_DAY) })
    val openOverApps = com.chiraglabs.meru.ui.meru.rememberOverAppsAsk(onAllowed = { go(HANDOVER) })

    BackHandler(enabled = step != WELCOME) {
        go(
            when (step) {
                REMIND -> MEET
                MEET -> beforeMeet
                FIRST_DAY -> beforeFirstDay
                HANDOVER -> if (bead && !overApps.allowed(context)) OVER_APPS else MEET
                else -> step - 1
            },
        )
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val dir = if (forward) 1 else -1
                (slideInHorizontally(MotionTokens.sheetIn()) { it / 4 * dir } + fadeIn(MotionTokens.sheetIn()))
                    .togetherWith(slideOutHorizontally(MotionTokens.sheetOut()) { -it / 4 * dir } + fadeOut(MotionTokens.sheetOut()))
            },
            label = "onboarding",
        ) { s ->
            when (s) {
                WELCOME -> WelcomeScreen(vm = vm, onStart = { go(PICK) }, onRestored = onDone)
                PICK -> PickScreen(vm, draft, own, onBack = { go(WELCOME) }, onNext = { go(afterPick) })
                TIME -> TimeScreen(vm, draft, onBack = { go(PICK) }, onNext = { go(MEET) })
                // Only after "Not now" on Meet Meru: the reminders the app uses with Meru off.
                REMIND -> RemindScreen(vm, draft, onBack = { go(MEET) }, onNext = { go(FIRST_DAY) })
                MEET -> com.chiraglabs.meru.ui.meru.MeruMeetScreen(
                    insets = true,
                    bead = bead,
                    onSetUp = ask,
                    onNotNow = {
                        vm.meru.value = null
                        com.chiraglabs.meru.ui.meru.MeruSetup.markMeetShown(context)
                        go(REMIND)
                    },
                )
                OVER_APPS -> com.chiraglabs.meru.ui.meru.MeruOverAppsScreen(
                    kicker = "2 OF 4 · ONE PERMISSION",
                    insets = true,
                    onOpen = openOverApps,
                    onSkip = {
                        overApps.choose(context, false)
                        go(HANDOVER)
                    },
                )
                HANDOVER -> {
                    val plan = remember(draft, own, obMoments, kinds, is24) {
                        val summaries = listOf(NotifKind.OVERDUE, NotifKind.MORNING).count { kinds[it] != false } + if (draft.eveningPlan) 1 else 0
                        com.chiraglabs.meru.meru.MeruHandover.build(vm.draftHabits(), emptyList(), obMoments, com.chiraglabs.meru.data.Schedule.startOfDayMillis(System.currentTimeMillis()), summaries, summariesOn = true, is24 = is24)
                    }
                    com.chiraglabs.meru.ui.meru.MeruHandoverScreen(plan, meruOn, { k, v -> meruOn[k] = v }, insets = true, steps = meruSteps, onNext = { go(PACE) })
                }
                PACE -> com.chiraglabs.meru.ui.meru.MeruPaceScreen(
                    level = meruLevel,
                    onLevel = { meruLevel = it },
                    quiet = if (quietOn) com.chiraglabs.meru.ui.meru.quietRange(obMoments, is24) else "Off",
                    morning = if (meruOn[com.chiraglabs.meru.meru.MeruHandover.SUMMARIES] != false) com.chiraglabs.meru.ui.meru.wakeWords(obMoments, is24) else "Off",
                    insets = true,
                    steps = meruSteps,
                    onStart = {
                        val habits = vm.draftHabits()
                        val summaries = listOf(NotifKind.OVERDUE, NotifKind.MORNING).count { kinds[it] != false } + if (draft.eveningPlan) 1 else 0
                        val plan = com.chiraglabs.meru.meru.MeruHandover.build(habits, emptyList(), obMoments, com.chiraglabs.meru.data.Schedule.startOfDayMillis(System.currentTimeMillis()), summaries, summariesOn = true, is24 = is24)
                        // Every habit gets its nudge written, so a habit left on keeps Normal even if it was made Quiet.
                        val (changed, _) = com.chiraglabs.meru.meru.MeruHandover.nudges(plan, meruOn, habits, emptyList())
                        vm.meru.value = MeruChoice(
                            level = meruLevel,
                            summariesOn = meruOn[com.chiraglabs.meru.meru.MeruHandover.SUMMARIES] ?: true,
                            habitNudges = changed,
                        )
                        go(FIRST_DAY)
                    },
                )
                else -> FirstDayScreen(
                    vm, draft, own,
                    onBack = { go(beforeFirstDay) },
                    onEdit = { go(afterPick) },
                    onStart = {
                        vm.finish(onDone) { c -> com.chiraglabs.meru.ui.meru.MeruSetup.turnOn(context, c.level, c.summariesOn) }
                    },
                )
            }
        }
    }
}

// ── Shared pieces ───────────────────────────────────────────────────────

private val ink @Composable get() = MaterialTheme.colorScheme.onSurface
private val ink2 @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val line @Composable get() = MaterialTheme.colorScheme.outline
private val card @Composable get() = MaterialTheme.colorScheme.surface
private val saffronText @Composable get() = MaterialTheme.colorScheme.onTertiaryContainer

private fun h1(size: Int = 28, lh: Int = 34, ls: Double = -0.8) = TextStyle(fontSize = size.sp, lineHeight = lh.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = ls.sp)
private fun body(size: Double, lh: Int, w: FontWeight = FontWeight.Normal) = TextStyle(fontSize = size.sp, lineHeight = lh.sp, fontWeight = w)

/** A screen with the back arrow and the four-part bar on top and the actions pinned below. */
@Composable
private fun StepPage(
    stepIndex: Int?,
    onBack: (() -> Unit)?,
    bottom: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (onBack != null && stepIndex != null) {
                Row(
                    Modifier.padding(start = 8.dp, end = 20.dp, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onBack)
                            .semantics { contentDescription = "Back" },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = ink, modifier = Modifier.size(22.dp)) }
                    StepBar(stepIndex, Modifier.weight(1f))
                }
            }
            content()
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp), content = bottom)
    }
}

@Composable
private fun StepBar(stepIndex: Int, modifier: Modifier) {
    val ink = ink
    val off = line
    Row(
        // Three steps, as the kickers say (Pick, When, Ready); Meru's steps carry their own count.
        modifier.semantics { contentDescription = "Step $stepIndex of 3" },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        repeat(3) { i ->
            Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (i < stepIndex) ink else off))
        }
    }
}

@Composable
private fun Kicker(text: String, color: Color = ink2, modifier: Modifier = Modifier) {
    Text(text, style = MeruMono.kicker, color = color, modifier = modifier)
}

@Composable
private fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(if (enabled) ink else line)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = body(16.0, 20, FontWeight.ExtraBold),
            color = if (enabled) MaterialTheme.colorScheme.background else ink2,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun QuietButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = body(14.5, 20, FontWeight.ExtraBold), color = ink) }
}

private val parsedPaths = HashMap<String, Path>()

/** One of the boards' 24-unit stroke icons, drawn at [size]. */
private fun DrawScope.boardIcon(d: String, color: Color, stroke: Float, topLeft: Offset = Offset.Zero, size: Float = this.size.minDimension) {
    val path = parsedPaths.getOrPut(d) { PathParser().parsePathString(d).toPath() }
    val s = size / 24f
    withTransform({
        translate(topLeft.x, topLeft.y)
        scale(s, s, pivot = Offset.Zero)
    }) {
        drawPath(path, color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** The diya: the app's mark (Onboard1, the lock-screen card). */
private const val DIYA = "M12 3v3M5.6 7.6l2.1 2.1M18.4 7.6l-2.1 2.1M3 17h18M7 17a5 5 0 0 1 10 0M8 21h8"
private const val LOCK = "M7 11h10a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-6a2 2 0 0 1 2-2zM8 11V8a4 4 0 0 1 8 0v3"
private const val MOON = "M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z"

// ── Onboard1 · Welcome ─────────────────────────────────────────────────

@Composable
private fun WelcomeScreen(vm: OnboardingViewModel, onStart: () -> Unit, onRestored: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var filled by rememberSaveable { mutableIntStateOf(27) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
            }
            val ok = !json.isNullOrBlank() && vm.restore(json)
            android.widget.Toast.makeText(
                context,
                if (ok) "Backup restored" else "That doesn’t look like a Meru backup",
                android.widget.Toast.LENGTH_SHORT,
            ).show()
            if (ok) onRestored()
        }
    }
    StepPage(
        stepIndex = null,
        onBack = null,
        bottom = {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val c = ink2
                Canvas(Modifier.size(14.dp)) { boardIcon(LOCK, c, 2.2f) }
                Spacer(Modifier.width(6.dp))
                Text("No account. Everything stays on this phone.", style = body(12.5, 17, FontWeight.SemiBold), color = ink2, textAlign = TextAlign.Center)
            }
            PrimaryButton("Get started", Modifier.fillMaxWidth(), onClick = onStart)
            QuietButton("Restore from a backup") { picker.launch(arrayOf("application/json", "text/plain", "*/*")) }
        },
    ) {
        Spacer(Modifier.height(44.dp))
        Mala(filled = filled, onTap = { filled = (filled + 1).coerceAtMost(108) }, modifier = Modifier.align(Alignment.CenterHorizontally))
        Text(
            if (filled >= 108) "A full mala. That is 108 kept sessions." else "Tap the mala. Every kept session adds a bead.",
            style = body(12.0, 16, FontWeight.Bold),
            color = ink2,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp, start = 24.dp, end = 24.dp),
        )
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 38.dp)) {
            Kicker("MERU · A PRACTICE, DONE ON PURPOSE", saffronText)
            Text(
                "Practice with intention.",
                style = h1(34, 40, -1.0),
                color = ink,
                modifier = Modifier.padding(top = 10.dp).semantics { heading() },
            )
            Text(
                "Decide when each habit happens. Meru keeps that plan in front of you and shows how often you kept it, not only whether you did.",
                style = body(15.5, 23),
                color = ink2,
                modifier = Modifier.padding(top = 12.dp),
            )
            Row(
                Modifier.padding(top = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LoopChip("Plan") { Box(Modifier.size(8.dp).rotate(45f).clip(RoundedCornerShape(2.dp)).background(Roles.ink3)) }
                Icon(Icons.Rounded.ChevronRight, null, tint = Roles.ink3, modifier = Modifier.size(14.dp))
                LoopChip("Practice") { Box(Modifier.size(9.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiary)) }
                Icon(Icons.Rounded.ChevronRight, null, tint = Roles.ink3, modifier = Modifier.size(14.dp))
                val c = ink
                LoopChip("Reflect") {
                    Canvas(Modifier.size(10.dp, 8.dp)) {
                        val w = 2.dp.toPx()
                        drawLine(c, Offset(w / 2, 0f), Offset(w / 2, size.height), w)
                        drawLine(c, Offset(0f, size.height - w / 2), Offset(size.width, size.height - w / 2), w)
                    }
                }
            }
        }
    }
}

@Composable
private fun LoopChip(label: String, mark: @Composable () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.heightIn(min = 32.dp).elevation(Elevation.E1, shape).clip(shape).background(card).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        mark()
        Text(label, style = body(12.5, 16, FontWeight.ExtraBold), color = ink)
    }
}

/** 108 beads, the guru bead on top; tapping adds one (Onboard1). */
@Composable
private fun Mala(filled: Int, onTap: () -> Unit, modifier: Modifier) {
    val saffron = MaterialTheme.colorScheme.tertiary
    val off = Roles.missed
    val ink = ink
    Box(
        modifier
            .size(240.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = "Add a bead", onClick = onTap)
            .semantics { contentDescription = "$filled of 108 beads" },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val u = size.minDimension / 240f
            for (i in 0 until 108) {
                val a = -Math.PI / 2 + i / 108.0 * Math.PI * 2
                val guru = i == 0
                drawCircle(
                    if (guru || i < filled) saffron else off,
                    radius = (if (guru) 6f else 2.5f) * u,
                    center = Offset((120 + 110 * Math.cos(a)).toFloat() * u, (120 + 110 * Math.sin(a)).toFloat() * u),
                )
            }
            boardIcon(DIYA, ink, 1.6f, topLeft = Offset(88f * u, 84f * u), size = 64f * u)
        }
    }
}

// ── Onboard2 · Pick practices ──────────────────────────────────────────

@Composable
private fun PickScreen(vm: OnboardingViewModel, draft: OnboardDraft, own: List<HabitEntity>, onBack: () -> Unit, onNext: () -> Unit) {
    var making by remember { mutableStateOf(false) }
    val n = draft.picks.size + own.size
    val full = n >= Starters.MAX_PICKS
    StepPage(
        stepIndex = 1,
        onBack = onBack,
        bottom = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(start = 4.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(OnboardWords.countText(n), style = body(14.0, 19, FontWeight.ExtraBold), color = ink)
                    Text(OnboardWords.countNote(n), style = body(12.0, 16), color = ink2)
                }
                PrimaryButton("Continue", Modifier.widthIn(min = 168.dp), enabled = n > 0, onClick = onNext)
            }
        },
    ) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp)) {
            Kicker("STEP 1 OF 3")
            Text("Pick your practices", style = h1(), color = ink, modifier = Modifier.padding(top = 6.dp).semantics { heading() })
            Text(
                "Pick up to three. New habits take about two months to feel automatic, so fewer means each one gets real attention.",
                style = body(14.5, 21),
                color = ink2,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        // The eight starters, then any habit made with Make your own (chosen, fixed).
        val cards = Starters.all.map { s -> Triple(s, null as HabitEntity?, s.id in draft.picks) } +
            own.map { h -> Triple(null as Starter?, h, true) }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            cards.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { (s, h, on) ->
                        if (s != null) {
                            PracticeCard(s.name, s.line, s.icon, s.colorKey, on, dim = !on && full, modifier = Modifier.weight(1f)) { vm.toggle(s.id) }
                        } else if (h != null) {
                            PracticeCard(h.title, "Made by you", h.icon, h.colorKey, on = true, dim = false, modifier = Modifier.weight(1f)) {}
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        val shape = RoundedCornerShape(16.dp)
        Row(
            Modifier
                .padding(start = 16.dp, end = 16.dp, top = 8.dp)
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .alpha(if (full) 0.45f else 1f)
                .clip(shape)
                .border(1.5.dp, line, shape)
                .clickable(enabled = !full, role = Role.Button) { making = true },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Add, null, tint = ink, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text("Make your own", style = body(14.0, 18, FontWeight.ExtraBold), color = ink)
        }
    }
    if (making) {
        HabitEditorSheet(
            initial = null,
            onSave = { habit, tags ->
                vm.saveOwn(habit, tags)
                making = false
            },
            onDelete = null,
            onDismiss = { making = false },
        )
    }
}

@Composable
private fun PracticeCard(name: String, line: String, icon: String, colorKey: String, on: Boolean, dim: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val accent = HabitAccentPalette.resolve(colorKey, 0L, isDarkScheme)
    val ink = ink
    Box(
        modifier
            .heightIn(min = 94.dp)
            .alpha(if (dim) 0.45f else 1f)
            .elevation(if (on) Elevation.E2 else Elevation.E1, shape)
            .clip(shape)
            .background(card)
            .then(if (on) Modifier.border(2.dp, ink, shape) else Modifier)
            .clickable(role = Role.Checkbox, onClick = onClick)
            .semantics(mergeDescendants = true) {
                selected = on
                stateDescription = if (on) "Chosen" else "Not chosen"
            }
            .padding(horizontal = 12.dp, vertical = 11.dp),
    ) {
        Column {
            Box(Modifier.size(30.dp).clip(CircleShape).background(accent.container), contentAlignment = Alignment.Center) {
                Icon(habitImageVector(icon), null, tint = accent.main, modifier = Modifier.size(18.dp))
            }
            Text(name, style = body(15.0, 20, FontWeight.ExtraBold), color = ink, modifier = Modifier.padding(top = 6.dp, end = 22.dp))
            Text(line, style = body(12.5, 17), color = ink2)
        }
        if (on) {
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-1).dp).size(24.dp).clip(CircleShape).background(ink),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.background, modifier = Modifier.size(14.dp)) }
        }
    }
}

// ── Onboard3 · Set the time ────────────────────────────────────────────

@Composable
private fun TimeScreen(vm: OnboardingViewModel, draft: OnboardDraft, onBack: () -> Unit, onNext: () -> Unit) {
    val moments by vm.moments.collectAsStateWithLifecycle()
    val is24 = rememberIs24Hour()
    val cur = draft.current ?: draft.picks.firstOrNull() ?: return
    val starter = Starters.byId(cur) ?: return
    val plan = draft.plans[cur] ?: return
    val moment = moments.firstOrNull { it.id == plan.momentId } ?: moments.firstOrNull() ?: return
    val minute = vm.minuteOf(moment)
    val idx = draft.picks.indexOf(cur)
    val next = draft.picks.getOrNull(idx + 1)?.let { Starters.byId(it) }
    var picking by remember { mutableStateOf(false) }
    StepPage(
        stepIndex = 2,
        onBack = onBack,
        bottom = {
            if (next != null) {
                PrimaryButton("Next: ${next.name}", Modifier.fillMaxWidth()) { vm.pickTab(next.id) }
            } else {
                PrimaryButton("Continue", Modifier.fillMaxWidth(), onClick = onNext)
            }
        },
    ) {
        Row(
            Modifier.padding(end = 16.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Three picks can outgrow a narrow phone: the tabs scroll, the step stays on one line.
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
            draft.picks.mapNotNull { Starters.byId(it) }.forEach { s ->
                val on = s.id == cur
                val shape = RoundedCornerShape(18.dp)
                val accent = HabitAccentPalette.resolve(s.colorKey, 0L, isDarkScheme)
                Row(
                    Modifier
                        .heightIn(min = 36.dp)
                        .then(if (on) Modifier.elevation(Elevation.E1, shape) else Modifier)
                        .clip(shape)
                        .background(if (on) card else Color.Transparent)
                        .clickable(role = Role.Tab) { vm.pickTab(s.id) }
                        .semantics { selected = on }
                        .padding(start = 10.dp, end = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(accent.main))
                    Text(s.name, style = body(13.0, 17, FontWeight.ExtraBold), color = ink)
                }
            }
            }
            Text("STEP 2 OF 3", style = MeruMono.kicker, color = ink2, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 8.dp))
        }
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp)) {
            Text("When will you do it?", style = h1(), color = ink, modifier = Modifier.semantics { heading() })
            Text(OnboardWords.tieLine(starter.name), style = body(13.5, 20), color = ink2, modifier = Modifier.padding(top = 6.dp))
        }
        Text(
            "RIGHT AFTER",
            style = body(12.0, 16, FontWeight.ExtraBold).copy(letterSpacing = 0.6.sp),
            color = ink,
            modifier = Modifier.padding(start = 20.dp, top = 16.dp).semantics { heading() },
        )
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            moments.chunked(3).forEach { row ->
                // A chip that wraps at a large font keeps its row the same height.
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { m ->
                        val on = m.id == moment.id
                        val shape = RoundedCornerShape(18.dp)
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .heightIn(min = 36.dp)
                                .then(if (on) Modifier else Modifier.elevation(Elevation.E1, shape))
                                .clip(shape)
                                .background(if (on) ink else card)
                                .clickable(role = Role.RadioButton) { vm.setMoment(cur, m.id) }
                                .semantics { selected = on }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                OnboardWords.moment(m).chip,
                                style = body(13.5, 18, FontWeight.ExtraBold),
                                color = if (on) MaterialTheme.colorScheme.background else ink,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        UsuallyWell(
            name = OnboardWords.moment(moment).well,
            minute = minute,
            is24 = is24,
            onMinute = { vm.shiftMoment(moment.id, it) },
            onPick = { picking = true },
        )
        OnboardWords.amountLabel(starter)?.let { label ->
            Row(
                Modifier.padding(start = 20.dp, end = 16.dp, top = 14.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(label, style = body(12.0, 16, FontWeight.ExtraBold).copy(letterSpacing = 0.6.sp), color = ink)
                    Text("Start smaller than you think.", style = body(12.0, 16), color = ink2, modifier = Modifier.padding(top = 2.dp))
                }
                AmountStepper(
                    text = OnboardWords.amountText(starter, plan.amount),
                    onLess = { vm.stepAmount(cur, up = false) },
                    onMore = { vm.stepAmount(cur, up = true) },
                )
            }
        }
        val shape = RoundedCornerShape(18.dp)
        Column(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).fillMaxWidth()
                .elevation(Elevation.E2, shape).clip(shape).background(card)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text("YOUR PLAN", style = body(11.5, 15, FontWeight.ExtraBold).copy(letterSpacing = 0.6.sp), color = saffronText)
            Text(
                OnboardWords.sentence(starter, moment, plan.amount),
                style = body(19.0, 26, FontWeight.ExtraBold).copy(letterSpacing = (-0.2).sp),
                color = ink,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(OnboardWords.calendarLine(moment, minute, is24), style = body(12.0, 17), color = ink2, modifier = Modifier.padding(top = 6.dp))
        }
    }
    if (picking) {
        TimeOfDayDialog(
            title = moment.name,
            initialMinutes = minute,
            onConfirm = { vm.shiftMoment(moment.id, it); picking = false },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun AmountStepper(text: String, onLess: () -> Unit, onMore: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.heightIn(min = 44.dp).elevation(Elevation.E1, shape).clip(shape).background(card),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepperKey("−", "Less", onLess)
        Text(text, style = MeruMono.kicker.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), color = ink, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 72.dp))
        StepperKey("+", "More", onMore)
    }
}

@Composable
private fun StepperKey(glyph: String, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Text(glyph, style = body(18.0, 22, FontWeight.ExtraBold), color = ink) }
}

// ── Onboard4 · Reminders ───────────────────────────────────────────────

@Composable
private fun RemindScreen(vm: OnboardingViewModel, draft: OnboardDraft, onBack: () -> Unit, onNext: () -> Unit) {
    val moments by vm.moments.collectAsStateWithLifecycle()
    val evening by vm.eveningMinute.collectAsStateWithLifecycle()
    val is24 = rememberIs24Hour()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onNext() }
    val planned = draft.picks.mapNotNull { id ->
        val s = Starters.byId(id) ?: return@mapNotNull null
        val p = draft.plans[id] ?: return@mapNotNull null
        val m = moments.firstOrNull { it.id == p.momentId } ?: return@mapNotNull null
        Triple(s, p, m)
    }
    StepPage(
        // The reminders page is a side step after "Not now" on Meet Meru: the bar stays on step 2.
        stepIndex = 2,
        onBack = onBack,
        bottom = {
            Text(
                "Android asks for permission next. You can change all of this in Settings.",
                style = body(12.0, 17),
                color = ink2,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            )
            PrimaryButton("Allow reminders", Modifier.fillMaxWidth()) {
                if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else onNext()
            }
            QuietButton("Not now", onNext)
        },
    ) {
        Kicker("REMINDERS · WITHOUT MERU", modifier = Modifier.padding(start = 20.dp, top = 10.dp))
        planned.firstOrNull()?.let { (s, p, m) -> LockPreview(s, p, m, vm.minuteOf(m), is24) }
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp)) {
            Text("A nudge at the right moment", style = h1(), color = ink, modifier = Modifier.semantics { heading() })
            Text(
                "One reminder, timed to your moment. If you've already done it, Meru stays quiet.",
                style = body(13.5, 20),
                color = ink2,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        val shape = RoundedCornerShape(20.dp)
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).fillMaxWidth().elevation(Elevation.E1, shape).clip(shape).background(card)) {
            SwitchRow(
                title = "Practice reminders",
                line = if (planned.isEmpty()) "At each habit’s moment" else OnboardWords.reminderLine(planned.map { (s, _, m) -> s.name to OnboardWords.slot(m, vm.minuteOf(m)) }, is24),
                on = draft.practiceReminders,
                onChange = vm::setPracticeReminders,
            )
            Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
            SwitchRow(
                title = "Evening plan",
                line = clockWords(evening, is24) + " · one minute to shape tomorrow",
                on = draft.eveningPlan,
                onChange = vm::setEveningPlan,
            )
        }
    }
}

@Composable
private fun SwitchRow(title: String, line: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp)
            .clickable(role = Role.Switch) { onChange(!on) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = body(15.0, 20, FontWeight.ExtraBold), color = ink)
            Text(line, style = body(12.5, 17), color = ink2, modifier = Modifier.padding(top = 1.dp))
        }
        MeruSwitch(checked = on, onCheckedChange = null)
    }
}

/** The lock screen with the first pick's nudge, in the shade's own words. Decoration for TalkBack. */
@Composable
private fun LockPreview(starter: Starter, plan: PickPlan, moment: MomentEntity, minute: Int, is24: Boolean) {
    val slot = OnboardWords.slot(moment, minute)
    val words = OnboardWords.lockCard(starter, moment, minute, plan.amount, is24)
    val today = LocalDate.now()
    val clock = if (is24) "%02d:%02d".format(Locale.US, slot / 60, slot % 60)
    else "%d:%02d".format(Locale.US, (slot / 60 % 12).let { if (it == 0) 12 else it }, slot % 60)
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
            .fillMaxWidth()
            .heightIn(min = 230.dp)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF2B2E36), Color(0xFF4A4552))))
            .clearAndSetSemantics { }
            .padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(clock, style = MeruMono.numeral(40).copy(fontWeight = FontWeight.SemiBold, lineHeight = 44.sp), color = Color.White)
        Text(
            today.dayOfWeek.getDisplayName(DayStyle.FULL, Locale.getDefault()) + ", " +
                today.month.getDisplayName(DayStyle.FULL, Locale.getDefault()) + " " + today.dayOfMonth,
            style = body(13.0, 18, FontWeight.SemiBold),
            color = Color.White.copy(alpha = 0.85f),
        )
        val cardShape = RoundedCornerShape(20.dp)
        Column(
            Modifier.padding(top = 14.dp).fillMaxWidth().clip(cardShape).background(Color.White.copy(alpha = 0.94f))
                .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(20.dp).clip(CircleShape).background(Color(0xFF1A1814)), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(13.dp)) { boardIcon(DIYA, Color(0xFFE8891A), 2.8f) }
                }
                Text("Meru · now", style = body(12.0, 16, FontWeight.Bold), color = Color(0xFF5F5B53))
            }
            Text(words.title, style = body(14.5, 20, FontWeight.ExtraBold), color = Color(0xFF1A1814), modifier = Modifier.padding(top = 6.dp))
            Text(words.body, style = body(13.0, 18), color = Color(0xFF5F5B53))
            // Wraps at a large font rather than cutting an action off.
            FlowRow(Modifier.padding(top = 4.dp).offset(x = (-8).dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OnboardWords.lockActions(starter, plan.amount).forEach {
                    Text(it, style = body(13.0, 17, FontWeight.ExtraBold), color = Color(0xFF8A4B00), maxLines = 1, softWrap = false, modifier = Modifier.padding(8.dp))
                }
            }
        }
    }
}

// ── Onboard5 · Your first day ──────────────────────────────────────────

@Composable
private fun FirstDayScreen(vm: OnboardingViewModel, draft: OnboardDraft, own: List<HabitEntity>, onBack: () -> Unit, onEdit: () -> Unit, onStart: () -> Unit) {
    val moments by vm.moments.collectAsStateWithLifecycle()
    val evening by vm.eveningMinute.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    val tomorrow = today.plusDays(1).dayOfWeek.getDisplayName(DayStyle.FULL, Locale.getDefault())
    var starting by remember { mutableStateOf(false) }
    val picks = draft.picks.mapNotNull { id -> Starters.byId(id)?.let { s -> draft.plans[id]?.let { s to it } } }
    val ownRows = own.mapNotNull { h -> ownRow(h, moments) }
    val rows = FirstDay.rows(picks, moments, vm::minuteOf, ownRows, evening.takeIf { draft.eveningPlan }, tomorrow)
    StepPage(
        stepIndex = 3,
        onBack = onBack,
        bottom = {
            PrimaryButton("Start practicing", Modifier.fillMaxWidth(), enabled = !starting) {
                starting = true
                onStart()
            }
            QuietButton("Edit the plan", onEdit)
        },
    ) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp)) {
            Kicker("STEP 3 OF 3 · READY")
            Text("Your first day", style = h1(), color = ink, modifier = Modifier.padding(top = 6.dp).semantics { heading() })
            Text(
                today.dayOfWeek.getDisplayName(DayStyle.FULL, Locale.getDefault()) + ", " +
                    today.month.getDisplayName(DayStyle.FULL, Locale.getDefault()) + " " + today.dayOfMonth + ". " +
                    OnboardWords.firstDayLine(picks.size + own.size),
                style = body(13.5, 20),
                color = ink2,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        val shape = RoundedCornerShape(20.dp)
        Column(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).fillMaxWidth()
                .elevation(Elevation.E1, shape).clip(shape).background(card)
                .padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        ) {
            rows.forEachIndexed { i, row -> DayRowView(row, first = i == 0, last = i == rows.lastIndex) }
        }
        Row(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ExplainCard(
                title = "Strength",
                text = "Starts at zero, grows with every kept day. A missed day costs a little. It never resets.",
                modifier = Modifier.weight(1f),
            ) {
                val track = MaterialTheme.colorScheme.surfaceContainerHigh
                val c = ink
                Canvas(Modifier.size(26.dp)) {
                    val sw = 4.dp.toPx()
                    val r = 10.dp.toPx()
                    val tl = Offset(center.x - r, center.y - r)
                    drawCircle(track, r, style = Stroke(sw))
                    drawArc(c, -90f, 17f, false, tl, Size(r * 2, r * 2), style = Stroke(sw, cap = StrokeCap.Round))
                }
            }
            ExplainCard(
                title = "On plan",
                text = "How often you start inside the window you planned. The number to watch.",
                modifier = Modifier.weight(1f),
            ) {
                val iris = HabitAccentPalette.resolve("indigo", 0L, isDarkScheme)
                val track = MaterialTheme.colorScheme.surfaceContainerHighest
                Box(Modifier.size(26.dp)) {
                    Box(Modifier.align(Alignment.Center).fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp)).background(track))
                    Box(Modifier.align(Alignment.Center).size(14.dp).clip(RoundedCornerShape(5.dp)).background(iris.container))
                    Box(Modifier.align(Alignment.Center).size(12.dp).clip(CircleShape).background(card).padding(2.dp).clip(CircleShape).background(iris.main))
                }
            }
        }
    }
}

/** A habit made with Make your own, placed on the first day by its nudge or set time. */
private fun ownRow(h: HabitEntity, moments: List<MomentEntity>): Pair<MomentEntity?, DayRow.Practice>? {
    val minute = h.reminderMinutes ?: h.planMinute?.takeIf { h.planKind == com.chiraglabs.meru.data.PlanKind.CLOCK.ordinal } ?: return null
    val line = when (h.trackingMode) {
        TrackingMode.MINUTES.ordinal -> "${h.target.toInt()} min"
        TrackingMode.COUNT.ordinal -> "${h.target.toInt()} ${h.unit}".trim()
        else -> "Once"
    } + (moments.firstOrNull { it.id == h.momentId }?.let { " · " + OnboardWords.moment(it).phrase.replaceFirstChar { c -> c.lowercaseChar() } } ?: "")
    val moment = moments.firstOrNull { it.id == h.momentId && h.planKind == com.chiraglabs.meru.data.PlanKind.MOMENT.ordinal }
    return moment to DayRow.Practice(minute, null, h.id, h.title, line, h.icon, h.colorKey, TrackingMode.entries[h.trackingMode])
}

@Composable
private fun ExplainCard(title: String, text: String, modifier: Modifier, mark: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(modifier.elevation(Elevation.E1, shape).clip(shape).background(card).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            mark()
            Text(title, style = body(14.0, 18, FontWeight.ExtraBold), color = ink)
        }
        Text(text, style = body(12.5, 17), color = ink2, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun DayRowView(row: DayRow, first: Boolean, last: Boolean) {
    val isMoment = row is DayRow.Moment
    val h: Dp = if (isMoment) 32.dp else 56.dp
    val rail = line
    val ink3 = Roles.ink3
    val saffron = MaterialTheme.colorScheme.tertiary
    val accent = (row as? DayRow.Practice)?.let { HabitAccentPalette.resolve(it.colorKey, it.habitId ?: 0L, isDarkScheme) }
    val cardColor = card
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = h).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            OnboardWords.railTime(row.minute, rememberIs24Hour()),
            style = MeruMono.kicker.copy(fontSize = if (isMoment) 11.sp else 12.sp),
            color = when (row) {
                is DayRow.Moment -> ink2
                is DayRow.EveningPlan -> saffronText
                else -> ink
            },
            textAlign = TextAlign.End,
            modifier = Modifier.width(52.dp),
        )
        Spacer(Modifier.width(8.dp))
        // Stretches with the row, so the rail stays joined when text wraps at a large font.
        Canvas(Modifier.width(18.dp).fillMaxHeight()) {
            val x = 9.dp.toPx()
            val mid = size.height / 2
            val top = if (first) mid else 0f
            val bottom = if (last) mid else size.height
            drawLine(rail, Offset(x, top), Offset(x, bottom), 2.dp.toPx())
            when (row) {
                is DayRow.Moment -> withTransform({ rotate(45f, Offset(x, mid)) }) {
                    val s = 10.dp.toPx()
                    drawRoundRect(ink3, Offset(x - s / 2, mid - s / 2), Size(s, s), androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
                }
                else -> {
                    val r = 6.dp.toPx()
                    drawCircle(cardColor, r, Offset(x, mid))
                    drawCircle(if (row is DayRow.EveningPlan) saffron else accent?.main ?: ink3, r - 1.dp.toPx(), Offset(x, mid), style = Stroke(2.dp.toPx()))
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        when (row) {
            is DayRow.Moment -> Text(row.name, style = body(12.5, 16, FontWeight.Bold), color = ink2, modifier = Modifier.weight(1f))
            is DayRow.Practice -> {
                Box(Modifier.size(34.dp).clip(CircleShape).background(accent!!.container), contentAlignment = Alignment.Center) {
                    Icon(habitImageVector(row.icon), null, tint = accent.main, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(row.name, style = body(14.5, 19, FontWeight.ExtraBold), color = ink)
                    Text(row.line, style = body(12.0, 16), color = ink2)
                }
                StaticDial(row.tracking)
            }
            is DayRow.EveningPlan -> {
                val wash = MaterialTheme.colorScheme.tertiaryContainer
                val st = saffronText
                Box(Modifier.size(34.dp).clip(CircleShape).background(wash), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(18.dp)) { boardIcon(MOON, st, 2f) }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Plan ${row.weekday}", style = body(14.5, 19, FontWeight.ExtraBold), color = ink)
                    Text("One minute to shape tomorrow", style = body(12.0, 16), color = ink2)
                }
            }
        }
    }
}

/** The row's dial as Today will show it: play for time, plus for a count, an open ring to tick. */
@Composable
private fun StaticDial(tracking: TrackingMode) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val ink = ink
    Canvas(Modifier.padding(start = 6.dp).size(36.dp)) {
        val u = size.minDimension / 40f
        drawCircle(track, 17f * u, style = Stroke(4f * u))
        when (tracking) {
            TrackingMode.MINUTES -> drawPath(
                Path().apply { moveTo(17f * u, 14.5f * u); lineTo(17f * u, 25.5f * u); lineTo(26f * u, 20f * u); close() },
                ink,
            )
            TrackingMode.COUNT -> {
                drawLine(ink, Offset(20f * u, 14f * u), Offset(20f * u, 26f * u), 2.4f * u, StrokeCap.Round)
                drawLine(ink, Offset(14f * u, 20f * u), Offset(26f * u, 20f * u), 2.4f * u, StrokeCap.Round)
            }
            TrackingMode.DONE -> Unit
        }
    }
}
