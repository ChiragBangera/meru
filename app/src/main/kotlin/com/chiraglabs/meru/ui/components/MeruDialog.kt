package com.chiraglabs.meru.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties

/**
 * Standard app dialog Shape: Modern, friendly 22.dp corner radius.
 */
val MeruDialogShape = RoundedCornerShape(22.dp)

/**
 * Foundation Alert Dialog for the app.
 * Guarantees surface-grounded styling across Nord, Studio, Gruvbox, and Midnight themes.
 * Eliminates unwanted Material 3 tonal color shifting and adds a crisp architectural border.
 */
@Composable
fun MeruAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    shape: Shape = MeruDialogShape,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    iconContentColor: Color = MaterialTheme.colorScheme.primary,
    titleContentColor: Color = MaterialTheme.colorScheme.onSurface,
    textContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    tonalElevation: Dp = 0.dp,
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = true),
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier.border(
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
            shape = shape,
        ),
        dismissButton = dismissButton,
        icon = icon,
        title = title,
        text = text,
        shape = shape,
        containerColor = containerColor,
        iconContentColor = iconContentColor,
        titleContentColor = titleContentColor,
        textContentColor = textContentColor,
        tonalElevation = tonalElevation,
        properties = properties,
    )
}

/**
 * Primary CTA button for app dialogs.
 * Displays with bold weight, high contrast, and tactile surface styling.
 */
@Composable
fun MeruDialogPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isDestructive: Boolean = false,
    icon: ImageVector? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
) {
    val haptic = LocalHapticFeedback.current
    val containerColor = if (isDestructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    val contentColor = if (isDestructive) {
        MaterialTheme.colorScheme.onError
    } else {
        MaterialTheme.colorScheme.onPrimary
    }

    Button(
        onClick = {
            haptic.performHapticFeedback(
                if (isDestructive) androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress
                else androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm,
            )
            onClick()
        },
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = containerColor.copy(alpha = 0.38f),
            disabledContentColor = contentColor.copy(alpha = 0.6f),
        ),
        contentPadding = contentPadding,
        modifier = modifier,
    ) {
    if (icon != null) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
    }
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
}

/**
 * Secondary button for app dialogs (e.g. Deduct, Secondary Action).
 * Uses tactile surfaceContainerLow / outline styling with SemiBold typography.
 */
@Composable
fun MeruDialogSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
) {
    val haptic = LocalHapticFeedback.current
    OutlinedButton(
        onClick = {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            onClick()
        },
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            1.dp,
            if (enabled) MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.4f),
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
        ),
        contentPadding = contentPadding,
        modifier = modifier,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Dismiss/Cancel button for app dialogs.
 */
@Composable
fun MeruDialogDismissButton(
    text: String = "Cancel",
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val haptic = LocalHapticFeedback.current
    TextButton(
        onClick = {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            onClick()
        },
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.textButtonColors(
            contentColor = color,
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        modifier = modifier,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
        )
    }
}

/**
 * Standard confirmation: the board's dialog card ([SheetDialog]) with the
 * action in ink, or danger red when it destroys something.
 */
@Composable
fun MeruConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String = "Cancel",
    isDestructive: Boolean = false,
    icon: ImageVector? = null,
) {
    SheetDialog(
        title = title,
        message = message,
        icon = icon,
        onDismiss = onDismiss,
        primary = DialogAction(confirmLabel, onConfirm, destructive = isDestructive),
        dismissLabel = dismissLabel,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun appTimePickerColors() = TimePickerDefaults.colors(
    clockDialColor = MaterialTheme.colorScheme.surfaceContainerLow,
    clockDialSelectedContentColor = MaterialTheme.colorScheme.onPrimary,
    clockDialUnselectedContentColor = MaterialTheme.colorScheme.onSurface,
    selectorColor = MaterialTheme.colorScheme.primary,
    containerColor = MaterialTheme.colorScheme.surface,
    periodSelectorBorderColor = MaterialTheme.colorScheme.outlineVariant,
    periodSelectorSelectedContainerColor = MaterialTheme.colorScheme.primary,
    periodSelectorUnselectedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    periodSelectorSelectedContentColor = MaterialTheme.colorScheme.onPrimary,
    periodSelectorUnselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    timeSelectorSelectedContainerColor = MaterialTheme.colorScheme.primary,
    timeSelectorUnselectedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    timeSelectorSelectedContentColor = MaterialTheme.colorScheme.onPrimary,
    timeSelectorUnselectedContentColor = MaterialTheme.colorScheme.onSurface,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun appDatePickerColors() = DatePickerDefaults.colors(
    containerColor = MaterialTheme.colorScheme.surface,
    titleContentColor = MaterialTheme.colorScheme.onSurface,
    headlineContentColor = MaterialTheme.colorScheme.onSurface,
    weekdayContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    subheadContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    yearContentColor = MaterialTheme.colorScheme.onSurface,
    currentYearContentColor = MaterialTheme.colorScheme.primary,
    selectedYearContentColor = MaterialTheme.colorScheme.onPrimary,
    selectedYearContainerColor = MaterialTheme.colorScheme.primary,
    dayContentColor = MaterialTheme.colorScheme.onSurface,
    disabledDayContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
    selectedDayContentColor = MaterialTheme.colorScheme.onPrimary,
    selectedDayContainerColor = MaterialTheme.colorScheme.primary,
    todayContentColor = MaterialTheme.colorScheme.primary,
    todayDateBorderColor = MaterialTheme.colorScheme.primary,
)
