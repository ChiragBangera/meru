package com.chiraglabs.meru.ui.meru

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.meru.Bead
import com.chiraglabs.meru.meru.BeadState
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme

// Shared pieces of the Meru 0.2 screens (plan canvas, row 2): the sunrise
// mark, the dark hero card, a mala of small beads, and the rows and buttons
// the setup and settings boards draw.

internal fun strokeIcon(name: String, path: String, width: Float = 2f): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
        pathData = addPathNodes(path),
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = width,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ).build()

/** Meru's mark: a sun on the horizon. */
internal val MeruMark: ImageVector by lazy { strokeIcon("MeruMark", "M12 3v3M5.6 7.6l2.1 2.1M18.4 7.6l-2.1 2.1M3 17h18M7 17a5 5 0 0 1 10 0", 2.4f) }
internal val MutedIcon: ImageVector by lazy { strokeIcon("Muted", "M11 5 6 9H3v6h3l5 4zM22 9l-6 6M16 9l6 6", 2.2f) }
internal val TickIcon: ImageVector by lazy { strokeIcon("Tick", "M20 6 9 17l-5-5", 2.2f) }
internal val BellIcon: ImageVector by lazy { strokeIcon("Bell", "M6 8a6 6 0 0 1 12 0c0 7 3 9 3 9H3s3-2 3-9M10.3 21a1.94 1.94 0 0 0 3.4 0") }
internal val LevelsIcon: ImageVector by lazy { strokeIcon("Levels", "M4 7h10M4 12h16M4 17h7") }

/** The saffron kicker: "NEW · 1 OF 3". */
@Composable
internal fun MeruKicker(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MeruMono.kicker.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
        color = kickerColor(),
        modifier = modifier,
    )
}

@Composable
internal fun kickerColor(): Color = if (isDarkScheme) InkSaffron.SaffronNowDark else InkSaffron.SaffronText

@Composable
internal fun hairlineColor(): Color = if (isDarkScheme) InkSaffron.HairlineDark else InkSaffron.Hairline

@Composable
internal fun text(size: Float, line: Float, weight: FontWeight = FontWeight.Normal, spacing: Float = 0f): TextStyle =
    MaterialTheme.typography.bodyMedium.copy(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = spacing.sp)

/** The dark card Meru lives on: a warm glow up and to the right. */
internal fun Modifier.meruHero(shape: Shape, glowX: Float = 0.8f, glowY: Float = 0.2f): Modifier =
    clip(shape).drawBehind {
        drawRect(
            Brush.radialGradient(
                0f to Color(0xFF2C251D),
                0.75f to Color(0xFF171410),
                center = Offset(size.width * glowX, size.height * glowY),
                radius = maxOf(size.width, size.height) * 1.1f,
            ),
        )
    }

/** A white panel at e1, as AppPanel draws it. */
@Composable
internal fun MeruPanel(modifier: Modifier = Modifier, radius: Dp = 22.dp, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(radius)
    Column(
        modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface),
        content = content,
    )
}

/** Caps label over a panel: "WHEN IT SHOWS ITSELF". */
@Composable
internal fun MeruCap(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = text(11.5f, 15f, FontWeight.ExtraBold, 0.6f),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

/** A row in a Meru panel: title, line, and whatever sits on the right. */
@Composable
internal fun MeruRow(
    title: String,
    line: String?,
    divider: Boolean,
    modifier: Modifier = Modifier,
    minHeight: Dp = 54.dp,
    onClick: (() -> Unit)? = null,
    role: Role = Role.Button,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth()) {
        if (divider) Box(Modifier.fillMaxWidth().height(1.dp).background(hairlineColor()))
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(role = role, onClick = onClick) else Modifier)
                .heightIn(min = minHeight)
                .padding(start = 16.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = text(14f, 19f, FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface)
                if (line != null) Text(line, style = text(12f, 17f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (trailing != null) trailing()
        }
    }
}

/** A switch row: the whole row toggles, and TalkBack reads it as one switch. */
@Composable
internal fun MeruSwitchRow(title: String, line: String?, checked: Boolean, divider: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    MeruRow(
        title = title,
        line = line,
        divider = divider,
        onClick = if (enabled) ({ onChange(!checked) }) else null,
        role = Role.Switch,
        modifier = Modifier.semantics(mergeDescendants = true) {},
    ) { MeruSwitch(checked = checked, onCheckedChange = null, enabled = enabled) }
}

/** The value on the right of a row: "Balanced", "Allowed". */
@Composable
internal fun MeruValue(text: String, mono: Boolean = false, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    // A time: only its digits in the mono face (audit 08).
    Text(
        if (mono) com.chiraglabs.meru.ui.components.digitsMono(text) else androidx.compose.ui.text.AnnotatedString(text),
        style = text(13f, 17f, FontWeight.Bold),
        color = color,
    )
}

/** The big ink button at the foot of each setup step. */
@Composable
internal fun MeruPrimary(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.onSurface)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = text(16f, 20f, FontWeight.ExtraBold), color = MaterialTheme.colorScheme.background, maxLines = 1)
    }
}

/** The quiet text button under it: "Not now, keep notifications". */
@Composable
internal fun MeruQuiet(text: String, modifier: Modifier = Modifier, size: Float = 14f, onClick: () -> Unit) {
    Box(
        modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = text(size, 18f, FontWeight.Bold), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A pill on the dark hero: "Tuck 1 h", "Meru settings". */
@Composable
internal fun HeroPill(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.height(38.dp).clip(RoundedCornerShape(19.dp)).background(Color.White.copy(alpha = 0.12f)).padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = text(12.5f, 16f, FontWeight.ExtraBold), color = HeroInk)
        }
    }
}

internal val HeroInk = Color(0xFFF4F0EA)
internal val HeroGlyph = Color(0xFFF0A040)

/** Meru's mark in a soft circle on the dark hero. */
@Composable
internal fun HeroMark(size: Dp, glyph: Dp) {
    Box(Modifier.size(size).clip(CircleShape).background(Color.White.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
        androidx.compose.material3.Icon(MeruMark, null, tint = HeroGlyph, modifier = Modifier.size(glyph))
    }
}

/**
 * Today's mala in small beads: kept filled in its hue, an open habit a ring,
 * an open task an ink square, a missed one a grey ring.
 */
@Composable
internal fun MalaDots(
    beads: List<Bead>,
    size: Dp,
    gap: Dp,
    stroke: Dp,
    ink: Color,
    missed: Color,
    hueOf: (Bead) -> Color?,
    description: String,
    modifier: Modifier = Modifier,
) {
    Row(modifier.semantics { contentDescription = description }, horizontalArrangement = Arrangement.spacedBy(gap)) {
        for (b in beads) {
            val shape = if (b.task) RoundedCornerShape(size * 0.3f) else CircleShape
            val hue = hueOf(b) ?: ink
            val m = Modifier.size(size).clip(shape)
            when {
                b.state == BeadState.MISSED -> Box(m.border(stroke, missed, shape))
                b.task && b.state == BeadState.KEPT -> Box(m.background(ink))
                b.task -> Box(m.border(stroke, ink, shape))
                b.state == BeadState.KEPT -> Box(m.background(hue))
                else -> Box(m.border(stroke, hue, shape))
            }
        }
    }
}

/** "4 kept, 5 open" for TalkBack. */
internal fun malaWords(beads: List<Bead>): String {
    val kept = beads.count { it.state == BeadState.KEPT }
    val open = beads.count { it.state == BeadState.OPEN }
    return "Today’s mala: $kept kept, $open open"
}

@Composable
internal fun Gap(h: Dp) = Spacer(Modifier.height(h))

@Composable
internal fun HGap(w: Dp) = Spacer(Modifier.width(w))
