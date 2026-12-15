package com.chiraglabs.meru.ui.navigation

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import com.chiraglabs.meru.ui.theme.rememberReduceMotion
import kotlin.math.roundToInt

/** DockItem - decoupled from App Tab so the dock owns its contract. */
data class DockItem(
    val route: String,
    val label: String,
    val outlined: ImageVector,
    val filled: ImageVector,
)

private val DockShape = RoundedCornerShape(26.dp)
private val PillShape = RoundedCornerShape(20.dp)

/** Icon slot: 14 · icon · 14. */
private val IconSlot = 50.dp

/** An unselected tab: the icon slot centred in a 56 dp target. */
private val IdleTabWidth = 56.dp

/**
 * The dock (Build plan §3): tabs in an ink glass pill at e3. The active tab
 * grows into a labelled paper pill and that pill travels between tabs; the
 * others are icons only. A red count sits on Tasks whenever anything is
 * overdue, on every screen.
 *
 * One value per tab drives everything: `open` springs to 1 on the selected
 * tab and to 0 elsewhere. A tab's width is its icon slot plus `open` × its
 * label, and the pill is the `open`-weighted blend of the tabs' bounds, all
 * computed in the same layout pass, so the pill, the labels and the tabs
 * around them can never drift apart.
 */
@Composable
fun GlassDock(
    items: List<DockItem>,
    selectedRoute: String?,
    overdueCount: Int,
    onSelect: (route: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return

    val haptics = LocalHapticFeedback.current
    val reduceMotion = rememberReduceMotion()
    val dark = isDarkScheme
    val pillColor = if (dark) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.background
    val onPill = if (dark) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurface
    val selectedIndex = items.indexOfFirst { it.route == selectedRoute }

    // The tab's screen is built in the frames right after the route changes,
    // which can hold the main thread for a few hundred ms. Animations run on
    // time, so a slide started then would mostly finish during the freeze and
    // jump. The dock moves once those frames are past and then glides.
    var shownIndex by remember { mutableIntStateOf(selectedIndex) }
    LaunchedEffect(selectedIndex) {
        if (selectedIndex != shownIndex) {
            repeat(2) { withFrameNanos { } }
            shownIndex = selectedIndex
        }
    }

    val open: List<State<Float>> = items.mapIndexed { index, item ->
        animateFloatAsState(
            targetValue = if (index == shownIndex) 1f else 0f,
            // Reduce motion: widths jump, the label only fades (below).
            animationSpec = if (reduceMotion) snap() else MotionTokens.dockSlideSpring(),
            label = "dock.open.${item.route}",
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .elevation(Elevation.E3, DockShape)
            .clip(DockShape)
            .background(Roles.dockGlass)
            .padding(6.dp),
    ) {
        // The dock's height and width are fixed, so its label stays at the
        // normal text size: at a large font on a narrow phone the open tab
        // otherwise pushes the last icon out of the dock.
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1f))) {
        Layout(
            modifier = Modifier.fillMaxWidth().height(52.dp),
            content = {
                Box(Modifier.clip(PillShape).background(pillColor))
                items.forEachIndexed { index, item ->
                    DockTab(
                        item = item,
                        selected = index == selectedIndex,
                        shown = index == shownIndex,
                        open = open[index],
                        badge = if (item.route == "tasks") overdueCount else 0,
                        activeColor = onPill,
                        reduceMotion = reduceMotion,
                        onClick = {
                            if (index != selectedIndex) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(item.route)
                            }
                        },
                    )
                }
            },
        ) { measurables, constraints ->
            val height = constraints.maxHeight
            val tabs = measurables.drop(1).map {
                it.measure(Constraints(maxWidth = constraints.maxWidth, minHeight = height, maxHeight = height))
            }
            // Space between, like the Row it replaces. On a narrow phone five tabs
            // can be wider than the dock: the gap goes negative and neighbours
            // share their empty icon margins, so the last tab never runs off.
            val gap = if (tabs.size > 1) {
                (constraints.maxWidth - tabs.sumOf { it.width }).toFloat() / (tabs.size - 1)
            } else {
                0f
            }
            val lefts = FloatArray(tabs.size)
            var x = 0f
            tabs.forEachIndexed { i, t -> lefts[i] = x; x += t.width + gap }

            var weight = 0f
            var pillLeft = 0f
            var pillWidth = 0f
            tabs.forEachIndexed { i, t ->
                val w = open[i].value.coerceAtLeast(0f)
                weight += w
                pillLeft += w * lefts[i]
                pillWidth += w * t.width
            }
            val pill = if (weight > 0.001f) {
                val pw = (pillWidth / weight).roundToInt().coerceAtLeast(0)
                measurables[0].measure(Constraints.fixed(pw, height))
            } else {
                null
            }

            layout(constraints.maxWidth, height) {
                pill?.place((pillLeft / weight).roundToInt(), 0)
                tabs.forEachIndexed { i, t -> t.place(lefts[i].roundToInt(), 0) }
            }
        }
        }
    }
}

@Composable
private fun DockTab(
    item: DockItem,
    selected: Boolean,
    shown: Boolean,
    open: State<Float>,
    badge: Int,
    activeColor: Color,
    reduceMotion: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) MotionTokens.PressScaleDial else 1f,
        animationSpec = MotionTokens.press(),
        label = "dock.press",
    )
    // Reduce motion: widths snap, so the label carries the change as a fade.
    val reducedAlpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = MotionTokens.reduced(),
        label = "dock.label",
    )
    val idle = Roles.dockIdle
    val badgeText = if (badge > 99) "99+" else badge.toString()

    Row(
        modifier = Modifier
            // Measure icon + label, then report the icon slot plus `open` of
            // the label; the label is clipped while the tab is narrower.
            .layout { measurable, constraints ->
                val full = measurable.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
                val idle = IdleTabWidth.roundToPx()
                val t = open.value.coerceIn(0f, 1.2f)
                val width = (idle + (full.width - idle) * t).roundToInt().coerceIn(idle, constraints.maxWidth)
                // Idle tabs centre the icon slot; it slides to the pill's edge as the tab opens.
                val inset = ((idle - IconSlot.roundToPx()) / 2f * (1f - t.coerceAtMost(1f))).roundToInt()
                layout(width, full.height) { full.place(inset, 0) }
            }
            .clipToBounds()
            .height(52.dp)
            .clip(PillShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                this.selected = selected
                contentDescription = if (badge > 0) "${item.label}, $badge overdue" else item.label
            }
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val o = open.value.coerceIn(0f, 1f)
        val tint = lerp(idle, activeColor, o)
        // The label shows only once the pill is mostly under it, and leaves
        // before the pill does, so text never sits on the dark glass.
        val labelAlpha = if (reduceMotion) reducedAlpha else ((o - 0.55f) / 0.45f).coerceIn(0f, 1f)
        // 14 · icon · 14 on both states; the label tucks 7 dp back under the
        // icon's margin so it reads 14 · icon · 7 · label · 16 when selected.
        Box(Modifier.width(IconSlot), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (shown) item.filled else item.outlined,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
            if (badge > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-8).dp, y = (-6).dp)
                        .sizeIn(minWidth = 16.dp)
                        .height(16.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Roles.overdueBadge)
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = badgeText,
                        color = Color.White,
                        fontSize = 10.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
        }
        Text(
            modifier = Modifier
                .wrapContentWidth(unbounded = true)
                .offset(x = (-7).dp)
                .padding(end = 9.dp)
                .graphicsLayer { alpha = labelAlpha },
            text = item.label,
            color = tint,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold),
            maxLines = 1,
            softWrap = false,
        )
    }
}
