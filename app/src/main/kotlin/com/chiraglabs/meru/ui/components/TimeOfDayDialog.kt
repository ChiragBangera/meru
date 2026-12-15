package com.chiraglabs.meru.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Feature-neutral time-of-day picker dialog. Honors the system 24-hour
 * setting; callers own validation of the confirmed minutes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeOfDayDialog(
    title: String,
    initialMinutes: Int?,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
    onClear: (() -> Unit)? = null,
) {
    val initial = initialMinutes ?: (9 * 60)
    val context = LocalContext.current
    val is24Hour = android.text.format.DateFormat.is24HourFormat(context)
    val state = rememberTimePickerState(
        initialHour = (initial / 60).coerceIn(0, 23),
        initialMinute = (initial % 60).coerceIn(0, 59),
        is24Hour = is24Hour,
    )
    val currentSelectedMinutes = (state.hour * 60 + state.minute).coerceIn(0, 1439)
    val formattedDisplay = com.chiraglabs.meru.data.formatMinuteOfDay(currentSelectedMinutes, is24Hour)
    val secondaryDisplay = if (is24Hour) {
        com.chiraglabs.meru.data.formatMinuteOfDay(currentSelectedMinutes, is24Hour = false)
    } else {
        String.format(java.util.Locale.US, "%02d:%02d", state.hour, state.minute)
    }

    MeruAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Text(
                        text = "$formattedDisplay ($secondaryDisplay)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        },
        text = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                TimePicker(
                    state = state,
                    colors = appTimePickerColors(),
                )
            }
        },
        confirmButton = {
            MeruDialogPrimaryButton(
                text = "Set ($formattedDisplay)",
                onClick = { onConfirm(currentSelectedMinutes) },
            )
        },
        dismissButton = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onClear != null) {
                    MeruDialogDismissButton(
                        text = "Clear",
                        onClick = onClear,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                MeruDialogDismissButton(
                    text = "Cancel",
                    onClick = onDismiss,
                )
            }
        },
    )
}
