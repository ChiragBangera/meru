package com.chiraglabs.meru.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.theme.elevation

private val FabShape = RoundedCornerShape(20.dp)

/**
 * The FAB (Build plan §3): ink, 56 dp, 20 radius, e3. Square "+" on Today and
 * Calendar ([label] = null); labelled ("New task") on Habits and Tasks.
 * Sits 20 dp from the right edge, just above the dock.
 */
@Composable
fun MeruFab(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    icon: ImageVector = Icons.Rounded.Add,
    /** False folds a labelled FAB to its 56 dp square (the list under it has scrolled). */
    expanded: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = MotionTokens.press(),
        label = "fab.press",
    )
    val showLabel = label != null && expanded
    val padSpec = tween<androidx.compose.ui.unit.Dp>(
        if (showLabel) MotionTokens.DurationFast else MotionTokens.DurationExit,
        easing = if (showLabel) MotionTokens.EnterEasing else MotionTokens.ExitEasing,
    )
    val startPad by animateDpAsState(if (showLabel) 16.dp else 0.dp, padSpec, label = "fab.start")
    val endPad by animateDpAsState(if (showLabel) 20.dp else 0.dp, padSpec, label = "fab.end")
    val container = MaterialTheme.colorScheme.primary
    val content = MaterialTheme.colorScheme.onPrimary

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .elevation(Elevation.E3, FabShape)
            .clip(FabShape)
            .background(container)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                this.contentDescription = contentDescription
            }
            .sizeIn(minWidth = 56.dp)
            .height(56.dp)
            .padding(start = startPad, end = endPad),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(if (label != null) 22.dp else 24.dp))
        if (label != null) {
            // Out fast with ease-in, back with ease-out (the app's one-way motion).
            AnimatedVisibility(
                visible = expanded,
                enter = expandHorizontally(tween(MotionTokens.DurationFast, easing = MotionTokens.EnterEasing), expandFrom = Alignment.Start) +
                    fadeIn(tween(MotionTokens.DurationFast, easing = MotionTokens.EnterEasing)),
                exit = shrinkHorizontally(tween(MotionTokens.DurationExit, easing = MotionTokens.ExitEasing), shrinkTowards = Alignment.Start) +
                    fadeOut(tween(MotionTokens.DurationExit, easing = MotionTokens.ExitEasing)),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(8.dp))
                    Text(label, color = content, style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
