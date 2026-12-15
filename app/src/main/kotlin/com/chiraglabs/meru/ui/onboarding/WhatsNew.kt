package com.chiraglabs.meru.ui.onboarding

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.effort.EffortModel
import com.chiraglabs.meru.ui.effort.EffortSpan
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import kotlinx.coroutines.flow.first
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * What's new (board CcpMyKMcrTY8VxPLc4oJQc): one screen, once, for people
 * updating from before the redesign. A fresh install onboards instead and
 * never sees it. Bump [EDITION] for the next one.
 */
object WhatsNew {
    /**
     * 1: the redesign (0.1.0). 2: Meru (0.2.0). 3: the bead (0.3.0), for people
     * with Meru on. 4: smart timing (0.4.0; its glass words reworded for 0.5's own look), for people with Meru on.
     */
    const val EDITION = 4

    /** The last edition before the bead's. */
    const val MERU = 2
    const val BEAD = 3

    /**
     * What the gate does on an update: the first edition to show (null: none),
     * whether to mark them all seen, and (0.4, Screens04 board 5) whether Today
     * shows its one Meru-off card: someone who already passed Meru by.
     */
    data class Gate(val first: Int?, val markAllSeen: Boolean, val meruOffCard: Boolean = false)

    /**
     * [seen]: the last edition shown. The bead's page is only for people updating
     * with Meru on, on a phone that can show it (flow03); anyone else never gets
     * it. Meru off, whenever they come from: the redesign page if they missed it,
     * then everything marked seen and Today's Meru-off card.
     */
    fun gate(seen: Int, meruOn: Boolean, beadOffered: Boolean, force: Boolean = false): Gate {
        if (force) return Gate(EDITION, false)
        if (seen >= EDITION) return Gate(null, false)
        val first = after(seen.coerceAtLeast(0), meruOn, beadOffered)
        // Meru off (Screens04 boards 5 and 6): no Meru page at all, Today's one card instead.
        return Gate(first, markAllSeen = first == null, meruOffCard = !meruOn)
    }

    /**
     * The page that follows [shown] in the same run (null: the run ends, all seen).
     * Meru off: only the redesign page, never Meru's. Meru on: the bead's page only
     * where the bead can show, then 0.4's. Meru's own page (2) ends a run itself:
     * its setup already shows the bead.
     */
    fun after(shown: Int, meruOn: Boolean, beadOffered: Boolean): Int? {
        var next = shown + 1
        if (!meruOn && next >= MERU) return null
        if (next == BEAD && !beadOffered) next = EDITION
        return next.takeIf { it <= EDITION }
    }

    /** "7 practices, 412 kept sessions and every streak. Your reminders still ring at the same times." */
    fun carried(practices: Int, kept: Int): String {
        val p = if (practices == 1) "1 practice" else "$practices practices"
        val k = when (kept) {
            0 -> ""
            1 -> ", 1 kept session"
            else -> ", $kept kept sessions"
        }
        return "$p$k and every streak. Your reminders still ring at the same times."
    }

    val ROWS: List<Triple<String, String, String>> = listOf(
        Triple("today", "Today", "Your day in the order it happens, around moments you already have, like coffee or lunch."),
        Triple("plan", "A plan for each habit", "Give a habit its moment and a window. Effort shows how often you start on plan, not only whether you did."),
        Triple("strength", "Strength", "Grows with every kept day and dips a little on a miss. It never resets. Your streaks are still there."),
        Triple("timer", "The bead clock", "A new focus timer. Hold a time habit’s dial to choose how long, or keep going past the goal."),
        Triple("shade", "Log from the notification", "+1, Done or Later straight from the shade. Every log, pause and archive has Undo."),
        Triple("tasks", "Tasks and Calendar", "Repeating tasks, Board and Matrix views, select many. Calendar lays out your day hour by hour."),
        Triple("effort", "Effort", "Set one focus for the week, see what drifted, and share a practice as a card."),
        Triple("share", "Share to Meru", "Share a link from any app as a task, or save it for the practice it belongs to."),
    )
}

/** [last] false: another edition follows, so the button reads Next rather than Show me Today. */
@Composable
fun WhatsNewScreen(onDone: () -> Unit, last: Boolean = true) {
    val app = LocalContext.current.applicationContext as MeruApp
    var practices by remember { mutableStateOf(0) }
    var kept by remember { mutableStateOf(0) }
    var inMala by remember { mutableStateOf(0) }
    var malaNumber by remember { mutableStateOf(1) }
    LaunchedEffect(Unit) {
        val repo = app.repository
        val now = System.currentTimeMillis()
        val habits = repo.allHabits.first()
        practices = habits.count { !it.deleted }
        val mala = EffortModel.build(
            habits = habits,
            book = repo.planBook.first(),
            completions = repo.completions.first(),
            sessions = repo.effortSessions.first(),
            moments = repo.moments.first(),
            today = Schedule.startOfDayMillis(now),
            nowMillis = now,
            span = EffortSpan.WEEK,
            focusThis = "",
            focusLast = "",
            focusNext = "",
            is24 = false,
            countEvents = repo.countEvents.first(),
        ).mala
        inMala = mala.filled
        malaNumber = mala.number
        kept = (mala.number - 1) * 108 + mala.filled
    }

    val ground = MaterialTheme.colorScheme.background
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val dark = isDarkScheme
    val kicker = if (dark) InkSaffron.SaffronNowDark else InkSaffron.SaffronText
    val track = if (dark) InkSaffron.TrackDark else InkSaffron.SwitchOff
    val cardShape = RoundedCornerShape(20.dp)

    Column(Modifier.fillMaxSize().background(ground).statusBarsPadding().navigationBarsPadding()) {
      Box(Modifier.weight(1f).fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 32.dp)) {
                Text("WHAT’S NEW IN THIS UPDATE", style = MeruMono.kicker, color = kicker)
                Text(
                    "Meru, redrawn.",
                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.9).sp),
                    color = ink,
                    modifier = Modifier.padding(top = 8.dp).semantics { heading() },
                )
                Text(
                    "A new look and a new way to plan your day. Nothing to set up again.",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 21.sp),
                    color = ink2,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            Row(
                Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp)
                    .fillMaxWidth()
                    .then(if (dark) Modifier else Modifier.elevation(Elevation.E1, cardShape))
                    .clip(cardShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(start = 12.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                MalaRing(inMala, track, Modifier.size(64.dp).semantics { contentDescription = "Mala $malaNumber, $inMala of 108 beads" })
                Column(Modifier.weight(1f)) {
                    Text("Everything came across", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold), color = ink)
                    Text(
                        WhatsNew.carried(practices, kept),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                        color = ink2,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }

            Text(
                "WHAT CHANGED",
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp),
                color = ink,
                modifier = Modifier.padding(start = 20.dp, top = 20.dp),
            )
            Column(
                Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)
                    .fillMaxWidth()
                    .then(if (dark) Modifier else Modifier.elevation(Elevation.E1, cardShape))
                    .clip(cardShape)
                    .background(MaterialTheme.colorScheme.surface),
            ) {
                WhatsNew.ROWS.forEachIndexed { i, (icon, title, line) ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(if (dark) InkSaffron.HairlineDark else InkSaffron.Hairline))
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).semantics(mergeDescendants = true) {},
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.padding(top = 1.dp).size(34.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) { Icon(iconFor(icon), null, tint = ink, modifier = Modifier.size(18.dp)) }
                        Column(Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold), color = ink)
                            Text(line, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp), color = ink2, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
            }
        }

        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(24.dp)
                .background(Brush.verticalGradient(listOf(ground.copy(alpha = 0f), ground))),
        )
      }
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                Modifier.padding(bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(iconFor("gear"), null, tint = ink2, modifier = Modifier.size(14.dp))
                Text("Settings is now the gear at the top of each tab.", style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold), color = ink2)
            }
            PrimaryButton(text = if (last) "Show me Today" else "Next", onClick = onDone, modifier = Modifier.fillMaxWidth().height(56.dp))
        }
    }
}

/** 54 beads, the guru bead on top; half a bead per kept session in this mala, in saffron. */
@Composable
private fun MalaRing(inMala: Int, track: Color, modifier: Modifier) {
    val lit = (inMala / 2.0).roundToInt()
    Canvas(modifier) {
        val u = size.minDimension / 64f
        for (i in 0 until 54) {
            val a = -PI / 2 + i / 54.0 * 2 * PI
            val guru = i == 0
            drawCircle(
                color = if (guru || i < lit) InkSaffron.SaffronDeep else track,
                radius = (if (guru) 3.4f else 1.7f) * u,
                center = Offset((32 + 28 * cos(a)).toFloat() * u, (32 + 28 * sin(a)).toFloat() * u),
            )
        }
    }
}

private fun iconFor(key: String): ImageVector = ICONS.getValue(key)

private fun stroke(name: String, path: String, width: Float = 2f): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
        pathData = addPathNodes(path),
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = width,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ).build()

private val ICONS: Map<String, ImageVector> by lazy {
    mapOf(
        "today" to stroke("WnToday", "M8 12a4 4 0 1 0 8 0a4 4 0 1 0-8 0M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"),
        "plan" to stroke("WnPlan", "M12 4l8 8-8 8-8-8z"),
        "strength" to ImageVector.Builder("WnStrength", 24.dp, 24.dp, 24f, 24f)
            .addPath(addPathNodes("M4 12a8 8 0 1 0 16 0a8 8 0 1 0-16 0"), fill = null, stroke = SolidColor(Color.Black), strokeAlpha = 0.3f, strokeLineWidth = 2.4f)
            .addPath(addPathNodes("M12 4a8 8 0 0 1 7.6 10.5"), fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2.4f, strokeLineCap = StrokeCap.Round)
            .build(),
        "timer" to stroke("WnTimer", "M4 13a8 8 0 1 0 16 0a8 8 0 1 0-16 0M12 9v4l2.5 2.5M9 2h6"),
        "shade" to stroke("WnShade", "M6 8a6 6 0 0 1 12 0c0 7 3 9 3 9H3s3-2 3-9M10.3 21a1.94 1.94 0 0 0 3.4 0"),
        "tasks" to stroke("WnTasks", "M6 4h12a3 3 0 0 1 3 3v11a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V7a3 3 0 0 1 3-3zM3 9h18M8 2v4M16 2v4M8.5 14.5l2.5 2.5 4.5-4.5"),
        "effort" to stroke("WnEffort", "M4 20V10M10 20V4M16 20v-7M22 20H2"),
        "share" to stroke("WnShare", "M12 15V3M8 7l4-4 4 4M5 12v7a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-7"),
        "gear" to stroke("WnGear", "M9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06A1.65 1.65 0 0 0 4.68 15a1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06A1.65 1.65 0 0 0 9 4.68a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06A1.65 1.65 0 0 0 19.4 9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z", 2.2f),
    )
}

/**
 * What's new · 0.2 (plan canvas WhatsNew): Meru is optional, a look at its
 * card, what changes with it on. Meet Meru opens the setup; Not now opens Today.
 */
@Composable
fun WhatsNewMeruScreen(onMeet: () -> Unit, onNotNow: () -> Unit) {
    val ground = MaterialTheme.colorScheme.background
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val dark = isDarkScheme
    val kicker = if (dark) InkSaffron.SaffronNowDark else InkSaffron.SaffronText
    val line = if (dark) InkSaffron.HairlineDark else InkSaffron.Hairline
    val sunken = MaterialTheme.colorScheme.surfaceContainerHigh
    val cardShape = RoundedCornerShape(22.dp)
    val panelShape = RoundedCornerShape(20.dp)

    Column(Modifier.fillMaxSize().background(ground).statusBarsPadding().navigationBarsPadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 32.dp)) {
                    Text("WHAT’S NEW IN THIS UPDATE", style = MeruMono.kicker, color = kicker)
                    Text(
                        "Meet the card, a quieter way to be reminded.",
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.9).sp),
                        color = ink,
                        modifier = Modifier.padding(top = 8.dp).semantics { heading() },
                    )
                    Text(
                        "It’s optional. Your reminders ring at the same times until you hand them over.",
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 21.sp),
                        color = ink2,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }

                // Meru's card as it sits in the shade.
                Column(
                    Modifier
                        .padding(start = 16.dp, end = 16.dp, top = 18.dp)
                        .fillMaxWidth()
                        .elevation(Elevation.E1, cardShape)
                        .clip(cardShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp)
                        .semantics(mergeDescendants = true) { contentDescription = "Meru’s card: 5 left, next Read after lunch. 4 of 9 kept today, Water 5 of 8 on pace. Start Read, plus 1 water, Tuck 1 hour." },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(20.dp).clip(CircleShape).background(ink), contentAlignment = Alignment.Center) {
                            Icon(MeruSun, null, tint = InkSaffron.Saffron, modifier = Modifier.size(12.dp))
                        }
                        Text("Meru", style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = ink2)
                    }
                    Text("5 left · next: Read, after lunch", style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold), color = ink, modifier = Modifier.padding(top = 6.dp))
                    Text("4 of 9 kept today · Water 5 of 8, on pace", style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp), color = ink2)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        val filled = if (dark) listOf(0xFFB0ADFB, 0xFFDF9ED9, 0xFF82CB92, 0xFF71C1F7) else listOf(0xFF716CBB, 0xFF9E5B99, 0xFF398B50, 0xFF1E7FB6)
                        val rings = if (dark) listOf(0xFF4FCDCD, 0xFFDCAF61) else listOf(0xFF008C8D, 0xFF9C6E00)
                        filled.forEach { Box(Modifier.size(10.dp).clip(CircleShape).background(Color(it))) }
                        rings.forEach { Box(Modifier.size(10.dp).border(2.dp, Color(it), CircleShape)) }
                        repeat(2) { Box(Modifier.size(10.dp).border(2.dp, ink, RoundedCornerShape(3.dp))) }
                        Box(Modifier.size(10.dp).border(2.dp, Color(if (dark) 0xFFBEB6AC else 0xFF7E766C), CircleShape))
                    }
                    Row(Modifier.padding(top = 4.dp).offset(x = (-10).dp)) {
                        listOf("Start Read" to kicker, "+1 water" to kicker, "Tuck 1 h" to ink2).forEach { (label, color) ->
                            Box(Modifier.height(38.dp).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                                Text(label, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold), color = color)
                            }
                        }
                    }
                }

                Text(
                    "WHAT CHANGES WITH MERU ON",
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp),
                    color = ink,
                    modifier = Modifier.padding(start = 20.dp, top = 20.dp).semantics { heading() },
                )
                Column(
                    Modifier
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)
                        .fillMaxWidth()
                        .elevation(Elevation.E1, panelShape)
                        .clip(panelShape)
                        .background(MaterialTheme.colorScheme.surface),
                ) {
                    listOf(
                        Triple(iconFor("shade"), "One card instead of many", "It shows itself for a moment when something is due, with what to do. Things due together come as one."),
                        Triple(MeruMuted, "No sounds", "Not even timers chime. A soft vibration only if you switch it on."),
                        Triple(MeruLevels, "Quiet, Normal or Firm", "Set how each habit is nudged. Firm is for things like medicine."),
                    ).forEachIndexed { i, (icon, title, words) ->
                        if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(line))
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).semantics(mergeDescendants = true) {},
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(Modifier.padding(top = 1.dp).size(34.dp).clip(CircleShape).background(sunken), contentAlignment = Alignment.Center) {
                                Icon(icon, null, tint = ink, modifier = Modifier.size(18.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold), color = ink)
                                Text(words, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp), color = ink2, modifier = Modifier.padding(top = 2.dp))
                            }
                        }
                    }
                }
            }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(24.dp)
                    .background(Brush.verticalGradient(listOf(ground.copy(alpha = 0f), ground))),
            )
        }
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PrimaryButton(text = "Meet the card", onClick = onMeet, modifier = Modifier.fillMaxWidth().height(56.dp))
            Box(
                Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onNotNow),
                contentAlignment = Alignment.Center,
            ) {
                Text("Not now, show me Today", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), color = ink2)
            }
        }
    }
}

private val MeruSun: ImageVector by lazy { stroke("WnMeru", "M12 3v3M5.6 7.6l2.1 2.1M18.4 7.6l-2.1 2.1M3 17h18M7 17a5 5 0 0 1 10 0", 3f) }
private val MeruMuted: ImageVector by lazy { stroke("WnMuted", "M11 5 6 9H3v6h3l5 4zM22 9l-6 6M16 9l6 6") }
private val MeruLevels: ImageVector by lazy { stroke("WnLevels", "M4 7h10M4 12h16M4 17h7") }

/**
 * What's new · 0.3 (0.3 plan canvas WhatsNew03, flow03): for people updating
 * with Meru on, once. Set it up opens the Over other apps step; Not now opens
 * Today and Meru stays in the notifications.
 */
@Composable
fun WhatsNewBeadScreen(onSetUp: () -> Unit, onNotNow: () -> Unit) {
    val ground = MaterialTheme.colorScheme.background
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val dark = isDarkScheme
    val kicker = if (dark) InkSaffron.SaffronNowDark else InkSaffron.SaffronText
    val line = if (dark) InkSaffron.HairlineDark else InkSaffron.Hairline
    val sunken = MaterialTheme.colorScheme.surfaceContainerHigh
    val panelShape = RoundedCornerShape(20.dp)

    Column(Modifier.fillMaxSize().background(ground).statusBarsPadding().navigationBarsPadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 32.dp)) {
                    Text("WHAT’S NEW IN THIS UPDATE", style = MeruMono.kicker, color = kicker)
                    Text(
                        "The card can now rest at the edge of your screen.",
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.9).sp),
                        color = ink,
                        modifier = Modifier.padding(top = 8.dp).semantics { heading() },
                    )
                    Text(
                        "It’s optional. Allow it once and a bead sits over any app. Skip it and the card stays in your notifications, as it is now.",
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 21.sp),
                        color = ink2,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }

                com.chiraglabs.meru.ui.meru.WhatsNewBloom(Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp))

                Text(
                    "WHAT THE BEAD ADDS",
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp),
                    color = ink,
                    modifier = Modifier.padding(start = 20.dp, top = 20.dp).semantics { heading() },
                )
                Column(
                    Modifier
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)
                        .fillMaxWidth()
                        .then(if (dark) Modifier else Modifier.elevation(Elevation.E1, panelShape))
                        .clip(panelShape)
                        .background(MaterialTheme.colorScheme.surface),
                ) {
                    listOf(
                        Triple(MeruSunrise, "The bead tells the time", "A quiet dot while nothing is due, a soft halo as something nears, saffron when it’s time."),
                        Triple(BeadTick, "Today, one tap away", "Tap the bead for today’s card over the app you’re in. Every row acts."),
                        Triple(BeadPlus, "Hold for +1", "Water and other paced counts, without opening anything."),
                    ).forEachIndexed { i, (icon, title, words) ->
                        if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(line))
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).semantics(mergeDescendants = true) {},
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(Modifier.padding(top = 1.dp).size(34.dp).clip(CircleShape).background(sunken), contentAlignment = Alignment.Center) {
                                Icon(icon, null, tint = ink, modifier = Modifier.size(18.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold), color = ink)
                                Text(words, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp), color = ink2, modifier = Modifier.padding(top = 2.dp))
                            }
                        }
                    }
                }
            }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(24.dp)
                    .background(Brush.verticalGradient(listOf(ground.copy(alpha = 0f), ground))),
            )
        }
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PrimaryButton(text = "Set it up", onClick = onSetUp, modifier = Modifier.fillMaxWidth().height(56.dp))
            Box(
                Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onNotNow),
                contentAlignment = Alignment.Center,
            ) {
                Text("Not now, keep the card only", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), color = ink2)
            }
        }
    }
}

private val MeruSunrise: ImageVector by lazy { stroke("WnSunrise", "M12 3v3M5.6 7.6l2.1 2.1M18.4 7.6l-2.1 2.1M3 17h18M7 17a5 5 0 0 1 10 0") }
private val BeadTick: ImageVector by lazy { stroke("WnTick", "M20 6 9 17l-5-5") }
private val BeadPlus: ImageVector by lazy { stroke("WnPlus", "M12 5v14M5 12h14", 2.2f) }

/**
 * What's new · 0.4 (plan canvas, Screens04 board 6): once, for people updating
 * with Meru on. It asks for nothing: Usage access waits for the moment it helps.
 */
@Composable
fun WhatsNew04Screen(onDone: () -> Unit) {
    val ground = MaterialTheme.colorScheme.background
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val dark = isDarkScheme
    val kicker = if (dark) InkSaffron.SaffronNowDark else InkSaffron.SaffronText
    val line = if (dark) InkSaffron.HairlineDark else InkSaffron.Hairline
    val sunken = MaterialTheme.colorScheme.surfaceContainerHigh
    val panelShape = RoundedCornerShape(20.dp)
    Column(Modifier.fillMaxSize().background(ground).statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 32.dp)) {
                Text("WHAT’S NEW IN THIS UPDATE", style = MeruMono.kicker, color = kicker)
                Text(
                    "Meru waits for a better moment.",
                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.9).sp),
                    color = ink,
                    modifier = Modifier.padding(top = 8.dp).semantics { heading() },
                )
                Text(
                    "A bloom now waits for a pause in what you’re doing, ten minutes at most. And the bead and card now wear the app’s own look.",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 21.sp),
                    color = ink2,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Text(
                "WHAT 0.4 ADDS",
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp),
                color = ink,
                modifier = Modifier.padding(start = 20.dp, top = 20.dp).semantics { heading() },
            )
            Column(
                Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)
                    .fillMaxWidth()
                    .then(if (dark) Modifier else Modifier.elevation(Elevation.E1, panelShape))
                    .clip(panelShape)
                    .background(MaterialTheme.colorScheme.surface),
            ) {
                listOf(
                    Triple(Pause04, "Waits for a pause", "The unlock, a call ending, something you keep. Leaving an app too, if you let it see."),
                    Triple(Video04, "Tucks for videos and games", "Then blooms once when you leave them."),
                    Triple(BeadTick, "Two small changes", "Stepping back from a habit you’ve made your own, or a better time. Never without your yes."),
                    Triple(MeruSunrise, "The app’s own look", "Tap the bead: the card opens in the app’s own colours, light or dark as you set it."),
                ).forEachIndexed { i, (icon, title, words) ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(line))
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).semantics(mergeDescendants = true) {},
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(Modifier.padding(top = 1.dp).size(34.dp).clip(CircleShape).background(sunken), contentAlignment = Alignment.Center) {
                            Icon(icon, null, tint = ink, modifier = Modifier.size(18.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold), color = ink)
                            Text(words, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp), color = ink2, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 28.dp)) {
            PrimaryButton(text = "Got it", onClick = onDone, modifier = Modifier.fillMaxWidth().height(56.dp))
        }
    }
}

private val Pause04: ImageVector by lazy { stroke("Wn4Pause", "M12 4a8 8 0 1 0 0 16 8 8 0 0 0 0-16zM10 9v6M14 9v6") }
private val Video04: ImageVector by lazy { stroke("Wn4Video", "M6 6h12a3 3 0 0 1 3 3v6a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V9a3 3 0 0 1 3-3zM10 9.5v5l4-2.5z") }
