package com.chiraglabs.meru.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.settled

/** Switch (Build plan §3): ink track when on, stone when off, white thumb, no outline. */
@Composable
fun appSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
    checkedTrackColor = MaterialTheme.colorScheme.primary,
    checkedBorderColor = Color.Transparent,
    uncheckedThumbColor = Color.White,
    uncheckedTrackColor = Roles.switchOff,
    uncheckedBorderColor = Color.Transparent,
)

@Composable
fun MeruSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = appSwitchColors(),
    )
}

private val StepperShape = RoundedCornerShape(15.dp)

/**
 * Stepper (Build plan §3): a sunken 44 dp well, − and + targets either side of
 * a mono value. [display] formats the value ("20", "1 h 20 m").
 */
@Composable
fun MeruStepper(
    value: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    range: IntRange = 0..999,
    step: Int = 1,
    display: (Int) -> String = { it.toString() },
    unitLabel: String = "",
) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        modifier = modifier
            .height(44.dp)
            .clip(StepperShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .settled(StepperShape)
            .semantics { stateDescription = "${display(value)} $unitLabel".trim() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = { onValueChange((value - step).coerceIn(range)) },
            enabled = value > range.first,
            modifier = Modifier.size(44.dp),
        ) {
            Icon(Icons.Rounded.Remove, contentDescription = "Less", tint = ink.copy(alpha = if (value > range.first) 1f else 0.3f))
        }
        Text(
            text = display(value),
            style = MeruMono.numeral(17).copy(fontSize = 17.sp, letterSpacing = 0.sp),
            color = ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 40.dp),
        )
        IconButton(
            onClick = { onValueChange((value + step).coerceIn(range)) },
            enabled = value < range.last,
            modifier = Modifier.size(44.dp),
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "More", tint = ink.copy(alpha = if (value < range.last) 1f else 0.3f))
        }
    }
}
