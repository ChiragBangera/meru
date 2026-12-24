package com.chiraglabs.meru.ui.habits

import com.chiraglabs.meru.ui.components.BottomButtons
import com.chiraglabs.meru.ui.components.LiveButton
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.data.STRENGTH_KEEP
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme

/** The board's starting misses (days 9, 17, 18 and 25). */
internal val STRENGTH_DEMO_MISSES = setOf(8, 16, 17, 24)

/** Strength and streak after each of 30 days, starting from nothing (board Strength's sandbox). */
internal fun strengthDemo(missed: Set<Int>): Pair<List<Double>, List<Int>> {
    var s = 0.0
    var streak = 0
    val vals = ArrayList<Double>(30)
    val streaks = ArrayList<Int>(30)
    for (i in 0 until 30) {
        val kept = i !in missed
        s = s * STRENGTH_KEEP + (if (kept) 1.0 else 0.0) * (1 - STRENGTH_KEEP)
        streak = if (kept) streak + 1 else 0
        vals += s
        streaks += streak
    }
    return vals to streaks
}

/**
 * How strength works (board Strength): a page off the habit page, with a 30-day sandbox to try.
 * [tab]: shown on a tab, which has the bottom mic, so the header has none.
 */
@Composable
internal fun StrengthPage(onBack: () -> Unit, tab: Boolean = false) {
    BackHandler(onBack = onBack)
    var missed by rememberSaveable { mutableStateOf(STRENGTH_DEMO_MISSES.toList()) }
    val (vals, streaks) = remember(missed) { strengthDemo(missed.toSet()) }
    val strength = Math.round(vals.last() * 100).toInt()
    val streak = streaks.last()
    val dark = isDarkScheme
    val deep = if (dark) InkSaffron.SaffronLight else InkSaffron.SaffronDeep
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val ink3 = if (dark) InkSaffron.Ink3Dark else InkSaffron.Ink3
    val sunken = if (dark) MaterialTheme.colorScheme.surfaceContainerHighest else InkSaffron.Sunken

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(bottom = if (tab) BottomButtons.Clear else 32.dp),
    ) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Spacer(Modifier.weight(1f))
            if (!tab) LiveButton()
        }
        Text(
            "How strength works",
            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp),
            modifier = Modifier.padding(horizontal = 20.dp).semantics { heading() },
        )
        Text(
            "Strength rises with every kept day and fades slowly when you miss. One bad day never sends it back to zero.",
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 21.sp),
            color = ink2,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 8.dp),
        )

        val cardShape = RoundedCornerShape(20.dp)
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .padding(top = 16.dp)
                .fillMaxWidth()
                .elevation(Elevation.E1, cardShape)
                .clip(cardShape)
                .background(MaterialTheme.colorScheme.surface)
                .padding(16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatBox(
                    label = "STRENGTH",
                    value = "$strength%",
                    bg = if (dark) InkSaffron.SaffronWashDark else InkSaffron.SaffronWash,
                    labelColor = if (dark) InkSaffron.SaffronLight else InkSaffron.SaffronText,
                    modifier = Modifier.weight(1f),
                )
                StatBox(
                    label = "STREAK WOULD SAY",
                    value = "$streak ${if (streak == 1) "day" else "days"}",
                    bg = sunken,
                    labelColor = ink2,
                    modifier = Modifier.weight(1f),
                )
            }
            StrengthChart(vals, streaks, deep, ink3, ink2)
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                LegendItem("Strength", ink2) {
                    Box(Modifier.size(16.dp, 3.dp).clip(RoundedCornerShape(2.dp)).background(deep))
                }
                LegendItem("Streak, scaled to 30 days", ink2) {
                    Canvas(Modifier.size(16.dp, 2.dp)) {
                        drawLine(ink3, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), size.height, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
                    }
                }
            }
        }

        Text(
            "TRY IT: TAP A DAY TO MISS OR KEEP IT",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
        )
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            for (row in 0 until 3) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (col in 0 until 10) {
                        val i = row * 10 + col
                        val isMissed = i in missed
                        DayCell(
                            n = i + 1,
                            missed = isMissed,
                            keptBg = deep,
                            keptFg = if (dark) InkSaffron.PaperDark else Color.White,
                            missedBg = sunken,
                            missedFg = ink2,
                            onClick = { missed = if (isMissed) missed - i else missed + i },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Bullet(deep) {
                append("A daily habit reaches about ")
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("80%") }
                append(" after a steady month and ")
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("96%") }
                append(" after two.")
            }
            Bullet(deep) {
                append("At 80%, one missed day costs about ")
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("4 points") }
                append(". Four kept days win them back.")
            }
            Bullet(deep) { append("Planned rest days and paused days are skipped, not counted as misses.") }
        }
    }
}

@Composable
private fun StatBox(label: String, value: String, bg: Color, labelColor: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(bg).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.5.sp), color = labelColor)
        Text(value, style = MeruMono.numeral(26).copy(lineHeight = 32.sp, letterSpacing = 0.sp), color = MaterialTheme.colorScheme.onSurface)
    }
}

/** The board's 326×150 chart: grid at 100/50/0%, dashed streak (÷30), strength line and end dot. */
@Composable
private fun StrengthChart(vals: List<Double>, streaks: List<Int>, line: Color, dashed: Color, label: Color) {
    val grid = if (isDarkScheme) InkSaffron.HairlineDark else Color(0xFFEFECE5)
    val base = if (isDarkScheme) InkSaffron.TrackDark else Color(0xFFE2DED4)
    val desc = "Strength over 30 days"
    Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(150.dp).semantics { contentDescription = desc }) {
        Canvas(Modifier.fillMaxSize()) {
            val k = size.height / 150f
            val top = 10f * k
            val bottom = 140f * k
            val w = size.width
            fun x(i: Int) = i / 29f * (w - 8f * k) + 4f * k
            fun y(v: Double) = (bottom - v * (bottom - top)).toFloat()
            drawLine(grid, Offset(0f, top), Offset(w, top), 1.dp.toPx())
            drawLine(grid, Offset(0f, 75f * k), Offset(w, 75f * k), 1.dp.toPx())
            drawLine(base, Offset(0f, bottom), Offset(w, bottom), 1.dp.toPx())
            val streakPath = Path().apply {
                streaks.forEachIndexed { i, v -> if (i == 0) moveTo(x(i), y(v / 30.0)) else lineTo(x(i), y(v / 30.0)) }
            }
            drawPath(streakPath, dashed, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
            val path = Path().apply {
                vals.forEachIndexed { i, v -> if (i == 0) moveTo(x(i), y(v)) else lineTo(x(i), y(v)) }
            }
            drawPath(path, line, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(line, 5.dp.toPx(), Offset(x(29), y(vals.last())))
        }
        val axis = MeruMono.kicker.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp, lineHeight = 12.sp)
        Text("100%", style = axis, color = label, modifier = Modifier.padding(start = 2.dp, top = 12.dp))
        Text("50%", style = axis, color = label, modifier = Modifier.padding(start = 2.dp, top = 77.dp))
    }
}

@Composable
private fun LegendItem(text: String, color: Color, mark: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        mark()
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold), color = color)
    }
}

@Composable
private fun DayCell(n: Int, missed: Boolean, keptBg: Color, keptFg: Color, missedBg: Color, missedFg: Color, onClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(8.dp)
    val desc = "Day $n, ${if (missed) "missed" else "kept"}"
    Box(
        modifier
            .height(44.dp)
            .then(if (missed) Modifier else Modifier.elevation(Elevation.E1, shape))
            .clip(shape)
            .background(if (missed) missedBg else keptBg)
            .then(if (missed) Modifier.border(0.5.dp, Color(0x1A3C2A14), shape) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "$n",
            style = MeruMono.kicker.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
            color = if (missed) missedFg else keptFg,
            textAlign = TextAlign.Center,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

@Composable
private fun Bullet(dot: Color, text: androidx.compose.ui.text.AnnotatedString.Builder.() -> Unit) {
    Row {
        Box(Modifier.padding(top = 6.dp).size(6.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(10.dp))
        Text(buildAnnotatedString(text), style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 19.sp), color = MaterialTheme.colorScheme.onSurface)
    }
}
