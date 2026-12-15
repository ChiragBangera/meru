package com.chiraglabs.meru.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.elevation

/** One button in a [SheetDialog]. */
data class DialogAction(
    val label: String,
    val onClick: () -> Unit,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
)

private val DialogShape = RoundedCornerShape(28.dp)
private val ButtonShape = RoundedCornerShape(16.dp)

/**
 * Dialog (Components board "Moving a repeating task", EditHabit dialogs): a
 * paper card, 28 radius, sitting 12 dp in from the sides and 16 dp above the
 * bottom, so it rises from where the thumb is. Title 19, a line of ink2,
 * optional options in [content], then stacked full-width buttons: the
 * [primary] in ink (or danger red), an optional white [secondary], and a
 * plain [dismissLabel] text button ([onDismissButton], closing by default).
 */
@Composable
fun SheetDialog(
    title: String,
    onDismiss: () -> Unit,
    primary: DialogAction,
    message: String? = null,
    icon: ImageVector? = null,
    secondary: DialogAction? = null,
    dismissLabel: String? = "Cancel",
    onDismissButton: () -> Unit = onDismiss,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier
                    .navigationBarsPadding()
                    .padding(start = 12.dp, end = 12.dp, bottom = 16.dp)
                    .fillMaxWidth()
                    .elevation(Elevation.E4, DialogShape)
                    .clip(DialogShape)
                    .background(MaterialTheme.colorScheme.background)
                    // Taps inside the card must not fall through to the scrim.
                    .clickable(remember { MutableInteractionSource() }, indication = null) {}
                    .semantics { paneTitle = title }
                    .verticalScroll(rememberScrollState())
                    .padding(start = 18.dp, end = 18.dp, top = 20.dp, bottom = 14.dp),
            ) {
                if (icon != null) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.ExtraBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                if (message != null) {
                    Text(
                        message,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 20.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp, bottom = if (content != null) 4.dp else 0.dp),
                    )
                }
                if (content != null) content()
                Spacer(Modifier.height(if (content != null) 10.dp else 16.dp))
                DialogButton(primary, filled = true)
                if (secondary != null) {
                    Spacer(Modifier.height(8.dp))
                    DialogButton(secondary, filled = false)
                }
                if (dismissLabel != null) {
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(ButtonShape)
                            .clickable(role = Role.Button, onClick = onDismissButton),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(dismissLabel, style = buttonText, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
}

private val buttonText @Composable get() = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)

@Composable
private fun DialogButton(action: DialogAction, filled: Boolean) {
    val haptic = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val container: Color
    val content: Color
    when {
        !filled -> { container = scheme.surface; content = scheme.onSurface }
        action.destructive -> { container = scheme.error; content = scheme.onError }
        else -> { container = scheme.primary; content = scheme.onPrimary }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(if (filled) 50.dp else 48.dp)
            .then(if (filled) Modifier else Modifier.elevation(Elevation.E1, ButtonShape))
            .clip(ButtonShape)
            .background(if (action.enabled) container else scheme.surfaceContainerHighest)
            .clickable(enabled = action.enabled, role = Role.Button) {
                haptic.performHapticFeedback(if (action.destructive) HapticFeedbackType.LongPress else HapticFeedbackType.Confirm)
                action.onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(action.label, style = buttonText, color = if (action.enabled) content else Roles.ink3, maxLines = 1)
    }
}

/**
 * A radio option inside a [SheetDialog]: 20 dp radio, title 14.5 and a
 * 12.5 sub, a hairline above each.
 */
@Composable
fun DialogOption(title: String, sub: String?, selected: Boolean, onClick: () -> Unit) {
    Column {
        Hairline()
        Row(
            Modifier
                .fillMaxWidth()
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .heightIn(min = 52.dp)
                .padding(horizontal = 4.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Radio(selected)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurface)
                if (sub != null) {
                    Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** A quiet white note with an icon, e.g. "Archive keeps the history…". */
@Composable
fun DialogNote(text: String, icon: ImageVector) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .padding(top = 6.dp)
            .fillMaxWidth()
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
    }
}
