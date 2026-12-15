package com.chiraglabs.meru.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.theme.elevation

private val ChipShape = RoundedCornerShape(14.dp)

/**
 * Choice chip (Build plan §3): selected chips are ink; unselected are white at
 * e1. No outlines. Set chips out with [ChoiceChipGrid] so they sit on equal
 * columns, never ragged rows.
 */
@Composable
fun MeruFilledChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    leadingEmoji: String? = null,
    isDestructive: Boolean = false,
    showCheckmark: Boolean = false,
    horizontalPadding: Dp = 14.dp,
    verticalPadding: Dp = 7.dp,
) {
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = MotionTokens.press(),
        label = "chip.press",
    )
    val container by animateColorAsState(
        targetValue = when {
            selected && isDestructive -> MaterialTheme.colorScheme.error
            selected -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.surface
        },
        animationSpec = MotionTokens.standard(),
        label = "chip.container",
    )
    val content by animateColorAsState(
        targetValue = when {
            selected && isDestructive -> MaterialTheme.colorScheme.onError
            selected -> MaterialTheme.colorScheme.onPrimary
            else -> MaterialTheme.colorScheme.onSurface
        },
        animationSpec = MotionTokens.standard(),
        label = "chip.content",
    )

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(if (selected) Modifier else Modifier.elevation(Elevation.E1, ChipShape))
            .clip(ChipShape)
            .background(container)
            .clickable(interactionSource = interaction, indication = null) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .semantics {
                role = Role.RadioButton
                this.selected = selected
            }
            .heightIn(min = 36.dp)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        when {
            selected && showCheckmark -> {
                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(14.dp), tint = content)
                Spacer(Modifier.width(6.dp))
            }
            leadingIcon != null -> {
                Icon(leadingIcon, contentDescription = null, modifier = Modifier.size(15.dp), tint = content)
                Spacer(Modifier.width(6.dp))
            }
            leadingEmoji != null -> {
                Text(text = leadingEmoji, fontSize = 13.sp)
                Spacer(Modifier.width(6.dp))
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold),
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Choice chips on an equal grid: every chip in a row is the same width, and a
 * short last row keeps the column width instead of stretching.
 */
@Composable
fun <T> ChoiceChipGrid(
    options: List<T>,
    isSelected: (T) -> Boolean,
    onClick: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    columns: Int = 3,
    spacing: Dp = 6.dp,
    leadingIcon: ((T) -> ImageVector?)? = null,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing)) {
        options.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing)) {
                row.forEach { option ->
                    MeruFilledChip(
                        selected = isSelected(option),
                        onClick = { onClick(option) },
                        label = label(option),
                        leadingIcon = leadingIcon?.invoke(option),
                        horizontalPadding = 8.dp,
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
