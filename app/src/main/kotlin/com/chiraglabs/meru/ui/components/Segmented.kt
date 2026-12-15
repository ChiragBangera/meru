package com.chiraglabs.meru.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.theme.isDarkScheme
import com.chiraglabs.meru.ui.theme.rememberReduceMotion

/**
 * Segmented control (Build plan §3): a sunken track, a white selected segment
 * with a soft shadow that slides between options, equal columns, one line.
 * 40 dp by default; pass a smaller [height] only for in-card toggles.
 */
@Composable
fun <T> MeruSegmented(
    options: List<T>,
    selectedOption: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
    labelProvider: (T) -> String = { it.toString() },
    /** TalkBack text for icon-only options where [labelProvider] renders nothing. */
    a11yLabelProvider: ((T) -> String)? = null,
    iconProvider: ((T) -> ImageVector)? = null,
    /** A count after the label, in mono at 65% ("Time 4"). */
    countProvider: ((T) -> String)? = null,
) {
    if (options.isEmpty()) return
    val haptic = LocalHapticFeedback.current
    val reduceMotion = rememberReduceMotion()
    val selectedIndex = options.indexOf(selectedOption).coerceAtLeast(0)
    val inset = if (height < 36.dp) 3.dp else 4.dp
    val trackRadius = if (height < 36.dp) 10.dp else 14.dp
    val segmentShape = RoundedCornerShape(trackRadius - inset)
    val shadow = if (isDarkScheme) Color.Black.copy(alpha = 0.45f) else Color(0xFF1A1814).copy(alpha = 0.14f)
    val segmentColor = if (isDarkScheme) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surface

    BoxWithConstraints(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(trackRadius))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(inset),
    ) {
        val segmentWidth = maxWidth / options.size
        val offset by animateDpAsState(
            targetValue = segmentWidth * selectedIndex,
            animationSpec = if (reduceMotion) MotionTokens.reduced() else MotionTokens.standard(),
            label = "segmented.offset",
        )
        Box(
            Modifier
                .offset(x = offset)
                .width(segmentWidth)
                .fillMaxHeight()
                .dropShadow(segmentShape, Shadow(radius = 3.dp, color = shadow, offset = DpOffset(0.dp, 1.dp)))
                .clip(segmentShape)
                .background(segmentColor),
        )
        Row(Modifier.fillMaxSize()) {
            options.forEach { option ->
                val isSelected = option == selectedOption
                val label = labelProvider(option)
                val a11y = a11yLabelProvider?.invoke(option) ?: label
                val color by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = MotionTokens.standard(),
                    label = "segmented.color",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(segmentShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClickLabel = a11y,
                        ) {
                            if (!isSelected) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(option)
                            }
                        }
                        .semantics {
                            role = Role.RadioButton
                            selected = isSelected
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        val icon = iconProvider?.invoke(option)
                        if (icon != null) {
                            Icon(icon, contentDescription = a11y.ifEmpty { null }, tint = color, modifier = Modifier.size(16.dp))
                            if (label.isNotEmpty()) Spacer(Modifier.width(5.dp))
                        }
                        if (label.isNotEmpty()) {
                            val style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = if (height < 36.dp) 12.sp else 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            // A long label ("After a moment") at a large font on a narrow phone
                            // shrinks to fit its segment instead of being cut off.
                            BasicText(
                                text = label,
                                color = { color },
                                style = style,
                                maxLines = 1,
                                softWrap = false,
                                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = style.fontSize),
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        val count = countProvider?.invoke(option)
                        if (count != null) {
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = count,
                                color = color.copy(alpha = 0.65f),
                                style = com.chiraglabs.meru.ui.theme.MeruMono.kicker.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}
