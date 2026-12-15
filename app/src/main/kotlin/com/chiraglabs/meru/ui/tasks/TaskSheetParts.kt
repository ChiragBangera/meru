package com.chiraglabs.meru.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.ui.components.MeruDialogDismissButton
import com.chiraglabs.meru.ui.components.MeruDialogPrimaryButton
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.components.appDatePickerColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation

// The Tasks sheets' shared parts (TaskView, TaskEdit, QuickAdd, Recurring):
// 12 sp section labels, white e1 panels, 56 dp switch rows, 36 dp chips.

@Composable
internal fun Section(text: String, note: String = "", top: Dp = 20.dp) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = top, bottom = 10.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp), modifier = Modifier.weight(1f))
        if (note.isNotEmpty()) {
            Text(note, style = MeruMono.kicker.copy(fontSize = 11.sp, letterSpacing = 0.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun SubLabel(text: String, top: Dp = 14.dp) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = top, bottom = 8.dp),
    )
}

@Composable
internal fun Panel(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface),
    ) { content() }
}

@Composable
internal fun SwitchRow(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 56.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold))
            Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        MeruSwitch(checked = on, onCheckedChange = null)
    }
}

@Composable
internal fun <T> ChipGrid(items: List<T>, columns: Int, chip: @Composable RowScope.(T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { chip(it) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** 36 dp chip: ink when on, white at e1 when off; a tag's dot in front. */
@Composable
internal fun Chip(label: String, selected: Boolean, role: Role, modifier: Modifier = Modifier, dot: Color? = null, side: Dp = 12.dp, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Row(
        modifier
            .height(36.dp)
            .then(if (selected) Modifier else Modifier.elevation(Elevation.E1, shape))
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
            .then(
                if (role == Role.Checkbox) {
                    Modifier.toggleable(value = selected, role = role, onValueChange = { onClick() })
                } else {
                    Modifier.selectable(selected = selected, role = role, onClick = onClick)
                },
            )
            .padding(horizontal = side),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        if (dot != null) Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
        val style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = fg)
        BasicText(label, style = style, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = style.fontSize))
    }
}

/** A day from the calendar picker; Material's picker speaks UTC midnights. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TaskDatePicker(initial: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        colors = appDatePickerColors(),
        confirmButton = {
            MeruDialogPrimaryButton(text = "Set date", onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onDismiss()
            })
        },
        dismissButton = { MeruDialogDismissButton(text = "Cancel", onClick = onDismiss) },
    ) {
        DatePicker(state = state, colors = appDatePickerColors())
    }
}

/**
 * Recurring's value pill: sunken, 34 dp, 10 radius, a chevron, opening a
 * menu of [options] (or [onClick] when there's no menu).
 */
@Composable
internal fun <T> ValuePill(
    value: String,
    contentLabel: String,
    mono: Boolean = true,
    options: List<T> = emptyList(),
    optionLabel: (T) -> String = { it.toString() },
    onOption: (T) -> Unit = {},
    onClick: (() -> Unit)? = null,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        val shape = RoundedCornerShape(10.dp)
        Row(
            Modifier
                .height(34.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(role = Role.DropdownList, onClickLabel = contentLabel) { if (onClick != null) onClick() else open = true }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val style = if (mono) MeruMono.kicker.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
            else MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(value, style = style, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
            Icon(TaskIcons.ChevronDown, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(12.dp))
        }
        if (options.isNotEmpty()) {
            DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = MaterialTheme.colorScheme.surface) {
                options.forEach { o ->
                    DropdownMenuItem(
                        text = { Text(optionLabel(o), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)) },
                        onClick = { open = false; onOption(o) },
                    )
                }
            }
        }
    }
}

/** Recurring's 48 dp row: label left, value right, hairline under all but the last. */
@Composable
internal fun FormRow(label: String, last: Boolean = false, value: @Composable () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
            value()
        }
        if (!last) com.chiraglabs.meru.ui.components.Hairline()
    }
}
