package com.chiraglabs.meru.ui.meru

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.meru.Bead
import com.chiraglabs.meru.meru.BeadFrame
import com.chiraglabs.meru.meru.BeadLight
import com.chiraglabs.meru.meru.BeadPill
import com.chiraglabs.meru.meru.BeadPose
import com.chiraglabs.meru.meru.BeadSky
import com.chiraglabs.meru.meru.BeadState
import com.chiraglabs.meru.meru.MeruAction
import com.chiraglabs.meru.meru.MeruButton
import com.chiraglabs.meru.meru.PillKind
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.rememberReduceMotion
import kotlin.math.sqrt

/*
 * The bead as the 0.3 screens draw it (0.3 plan canvas: Meet03, SettingsMeru03,
 * WhatsNew03). Each is the board's own picture, ported from its CSS with the
 * bead's parts (OrbArt, Lotus, the tail's beads). Remove animations stills them.
 */

// ── Meet · the bead blooming at the edge of an app ─────────────────────

/** `@keyframes pulse`: 1, 1.25 at 20%, back to 1, on --spring. */
private val meetPulse = Keyframes.of(MeruMotion.CssSpring, 0f to 1f, .2f to 1.25f, 1f to 1f)

/** Meet03's `@keyframes mote`: up and in by 18 x 40, growing from .4, in then out. */
private val meetMoteX = Keyframes.of(MeruMotion.CssIn, 0f to 0f, 1f to -18f)
private val meetMoteY = Keyframes.of(MeruMotion.CssIn, 0f to 0f, 1f to -40f)
private val meetMoteScale = Keyframes.of(MeruMotion.CssIn, 0f to .4f, 1f to 1f)
private val meetMoteAlpha = Keyframes.of(MeruMotion.CssIn, 0f to 0f, .2f to 1f, 1f to 0f)

/** The habit hues the boards' tails use, by the order they draw them. */
private val Violet = 0xFFB0ADFB.toInt()
private val Orchid = 0xFFDF9ED9.toInt()
private val Sage = 0xFF82CB92.toInt()
private val Teal = 0xFF4FCDCD.toInt()
private val Stone = 0xFFBEB6AC.toInt()

/**
 * Meet's picture (Meet03): a sunrise bead at the edge of a faint app, the lotus
 * open behind it and today's mala hanging below. Dark in both themes.
 */
@Composable
internal fun MeetBeadHero(modifier: Modifier) {
    val still = rememberReduceMotion()
    val clock = rememberMeruClock(!still)
    val shape = RoundedCornerShape(32.dp)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(270.dp)
            .meruHero(shape, glowX = 0.7f, glowY = 0.4f)
            .semantics(mergeDescendants = true) {
                contentDescription = "The bead blooming at the edge of an app: the bead with its saffron mark, the lotus open behind it, today’s mala hanging below"
            },
    ) {
        // Board: 358 wide, the bead's centre 90 in from the right and 108 down.
        val cx = maxWidth - 90.dp
        val cy = 108.dp
        FaintApp(
            Modifier.padding(start = 22.dp, end = 130.dp, top = 30.dp),
            listOf(Faint(.7f, 14.dp), Faint(.92f, 10.dp), Faint(.84f, 10.dp), Faint(1f, 90.dp, 12.dp, 6.dp), Faint(.88f, 10.dp)),
            gap = 10.dp,
        )
        Lotus(
            Modifier.box(cx, cy, 140.dp, 140.dp),
            s = 1f,
            scale = 1.9f,
            dark = true,
            pose = if (still) { _ -> PetalPose.Open } else { i -> Petals.looping(i, clock.value) },
        )
        // 5 Nov: the bead in the app's theme (dark, on the hero): a card disc with the saffron goal bead.
        val c = MeruColors.Dark
        OrbArt(
            c.card, c.bead, 80.dp,
            Modifier.box(cx, cy, 240.dp, 240.dp),
            inner = {
                Canvas(
                    Modifier.fillMaxSize().graphicsLayer {
                        if (!still) {
                            val k = meetPulse.value(Loop(2400).progress(clock.value) ?: 0f)
                            scaleX = k; scaleY = k
                        }
                    },
                ) {
                    val k = 80f / 44f * density
                    drawCircle(Color(alpha(c.nowFill, .32f)), 13f * k)
                    drawCircle(Color(c.nowFill), 8f * k)
                }
            },
        )
        // Two motes off the bloom, the second 1.1 s later.
        MeetMote(cx - 25.dp, cy - 23.dp, 9.dp, 0, clock, still)
        MeetMote(cx + 19.5.dp, cy - 30.5.dp, 7.dp, 1100, clock, still)
        BoardTail(
            listOf(Violet, Orchid, Sage, Teal, null, Stone),
            bead = 8.dp, width = 18.dp, pad = 9.dp, gap = 7.dp, drop = true,
            modifier = Modifier.box(cx, 160.dp + tailHeight(6, 8.dp, 9.dp, 7.dp) / 2, 18.dp, tailHeight(6, 8.dp, 9.dp, 7.dp)),
        )
        androidx.compose.material3.Text(
            "ANY APP · ANY TIME · NO SOUND",
            style = MeruMono.kicker.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
            color = HeroInk.copy(alpha = 0.6f),
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 22.dp, bottom = 18.dp),
        )
    }
}

@Composable
private fun MeetMote(x: Dp, y: Dp, d: Dp, delayMs: Int, clock: State<Float>, still: Boolean) {
    if (still) return
    Canvas(
        Modifier.box(x, y, d, d).graphicsLayer {
            // No `both`: during its delay the mote shows as drawn.
            val p = Loop(2600, delayMs).progress(clock.value) ?: return@graphicsLayer
            translationX = meetMoteX.value(p) * density
            translationY = meetMoteY.value(p) * density
            val k = meetMoteScale.value(p)
            scaleX = k; scaleY = k
            alpha = meetMoteAlpha.value(p).coerceIn(0f, 1f)
        },
    ) {
        // 5 Nov: motes are small flat saffron dots.
        drawCircle(Color(MeruColors.Dark.nowFill), size.width / 2f)
    }
}

// ── Settings › Meru · the bead on the hero card ────────────────────────

/**
 * The hero's bead (SettingsMeru03): Meru at dusk, 46 across, with today's open
 * beads hanging below it, the next one first. [dark] follows the app's theme,
 * as the board's `.dk .orb` does.
 */
@Composable
internal fun SettingsBead(open: List<Bead>, hueOf: (Bead) -> Int?, dark: Boolean, description: String) {
    val still = rememberReduceMotion()
    val clock = rememberMeruClock(!still)
    val c = MeruColors.of(dark)
    Column(
        Modifier.semantics(mergeDescendants = true) { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(46.dp)) {
            // 5 Nov: the resting bead, a card disc with its quiet Ink 3 dot.
            OrbArt(
                c.card, c.bead, 46.dp,
                Modifier.box(23.dp, 23.dp, 120.dp, 120.dp),
                inner = { Canvas(Modifier.fillMaxSize()) { drawCircle(Color(c.ink3), 4f * 46f / 44f * density) } },
            )
        }
        val colors = open.take(4).map { b -> if (b.task) null else hueOf(b) ?: Stone }
        if (colors.isNotEmpty()) {
            BoardTail(colors, bead = 7.dp, width = 16.dp, pad = 8.dp, gap = 6.dp, drop = false, modifier = Modifier.width(16.dp), dark = dark)
        }
    }
}

// ── What's new · the bead blooming over an app ─────────────────────────

private const val MEDITATE = "h:meditate"
private const val JOURNAL = "h:journal"
private const val STRETCH = "h:stretch"

private val whatsNewFrame = BeadFrame(
    sky = BeadSky.SUNRISE,
    light = BeadLight.NOW,
    pose = BeadPose.OUT,
    tail = listOf(Bead(BeadState.OPEN, null, false, JOURNAL), Bead(BeadState.OPEN, null, false, STRETCH), Bead(BeadState.OPEN, null, true, "t:1")),
    lotus = true,
    pill = BeadPill(PillKind.NOW, "Meditate", "20 min · until 7:10", MeruButton("Start", MeruAction.START, MEDITATE), keys = listOf(MEDITATE)),
)

private val whatsNewLook = BeadLook(
    hues = mapOf(MEDITATE to Violet, JOURNAL to Orchid, STRETCH to Sage),
    icons = mapOf(MEDITATE to "meditation", JOURNAL to "journaling", STRETCH to "pushups"),
)

/**
 * What's new 0.3's picture (WhatsNew03): the bead blooming at the edge of a
 * faint app, Meditate with its Start button, the mala below. The bead's own
 * scene draws it, so it is exactly what will show over other apps.
 */
@Composable
internal fun WhatsNewBloom(modifier: Modifier) {
    val still = rememberReduceMotion()
    val shape = RoundedCornerShape(26.dp)
    Box(
        modifier
            .fillMaxWidth()
            .height(150.dp)
            .meruHero(shape, glowX = 0.7f, glowY = 0.4f)
            .semantics(mergeDescendants = true) {
                contentDescription = "The bead blooming at the edge of an app: Meditate, 20 minutes until 7:10, with a Start button"
            },
    ) {
        FaintApp(
            Modifier.padding(start = 20.dp, top = 24.dp).width(120.dp),
            listOf(Faint(.8f, 12.dp), Faint(1f, 9.dp), Faint(.9f, 9.dp), Faint(1f, 40.dp, 10.dp, 4.dp)),
            gap = 9.dp,
        )
        // Board: the go button's centre 39 in from the right, 55 down; the scene puts it 37 in.
        BeadScene(
            whatsNewFrame,
            whatsNewLook,
            dark = true,
            modifier = Modifier.fillMaxSize().padding(end = 2.dp),
            still = still,
            centerY = 55.dp,
        )
    }
}

// ── Shared ─────────────────────────────────────────────────────────────

/** One faint line of the app behind: its share of the width, height, corners and the space above it. */
private data class Faint(val width: Float, val height: Dp, val radius: Dp = 4.dp, val extraTop: Dp = 0.dp)

/** The app behind the bead, as the boards draw it: pale bars at 20%. */
@Composable
private fun FaintApp(modifier: Modifier, lines: List<Faint>, gap: Dp) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
        val faint = Color(0xFFEEEAE3).copy(alpha = 0.2f)
        for (l in lines) {
            Box(
                Modifier
                    .padding(top = l.extraTop)
                    .fillMaxWidth(l.width)
                    .height(l.height)
                    .clip(RoundedCornerShape(l.radius))
                    .background(faint),
            )
        }
    }
}

private fun tailHeight(count: Int, bead: Dp, pad: Dp, gap: Dp): Dp = pad * 2 + bead * count + gap * (count - 1)

/**
 * The boards' `.tail` in the app's theme: a card capsule with a Track cord, a dot
 * for each habit in its hue and an ink-edged square (null) for a task. [drop]: Meet's shadow under it.
 */
@Composable
private fun BoardTail(colors: List<Int?>, bead: Dp, width: Dp, pad: Dp, gap: Dp, drop: Boolean, modifier: Modifier, dark: Boolean = true) {
    val c = MeruColors.of(dark)
    Column(
        modifier
            .width(width)
            .drawBehind {
                val box = RectF(0f, 0f, size.width, size.height)
                val shape = rrectShape(box, size.width / 2f)
                val shadows = if (drop) c.float else c.float.filter { it.inset }
                drawIntoCanvas {
                    val n = it.nativeCanvas
                    n.boxShadows(shadows, density, inset = false, shape = shape)
                    n.drawPath(shape(0f, 0f, 0f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.card })
                    n.boxShadows(shadows, density, inset = true, shape = shape)
                    // `::before`: the cord, 4 px in from each end, 1.5 px wide.
                    val cord = RectF(size.width / 2f - .75f * density, 4f * density, size.width / 2f + .75f * density, size.height - 4f * density)
                    if (cord.bottom > cord.top) n.drawRect(cord, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.track })
                }
            }
            .padding(vertical = pad),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        for ((i, h) in colors.withIndex()) {
            val item = TailItem("b$i", if (h == null) c.ink else c.hue(h).main, task = h == null)
            Canvas(Modifier.size(bead)) { drawTailBead(item, 1f, c) }
        }
    }
}
