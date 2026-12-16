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
     * 1: the redesign (0.1.0). 2 to 4 were Meru's card, the bead and 0.4's
     * timing; their pages went with the bead and card (17 Dec 2026), and the
     * number stays so nobody who saw them is shown anything again.
     */
    const val EDITION = 4

    /** The redesign's page, the one page left. */
    const val REDESIGN = 1

    /** What the gate does on an update: the page to show (null: none), and whether to mark it all seen. */
    data class Gate(val first: Int?, val markAllSeen: Boolean)

    /** [seen]: the last edition shown. Only someone from before the redesign gets a page. */
    fun gate(seen: Int, force: Boolean = false): Gate = when {
        force -> Gate(REDESIGN, false)
        seen >= EDITION -> Gate(null, false)
        seen < REDESIGN -> Gate(REDESIGN, false)
        else -> Gate(null, true)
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
