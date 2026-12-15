package com.chiraglabs.meru.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import com.chiraglabs.meru.ui.components.Hairline
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.ui.components.MeruConfirmDialog
import com.chiraglabs.meru.ui.components.AppPanel
import com.chiraglabs.meru.ui.components.AppRow
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.SectionLabel
import com.chiraglabs.meru.ui.components.SheetScaffold
import com.chiraglabs.meru.ui.components.SunkenField
import com.chiraglabs.meru.ui.components.TimeOfDayDialog
import com.chiraglabs.meru.ui.components.rememberIs24Hour

/** One line for the Settings row: "Waking up 6:15 am · Coffee 6:30 am · …". */
fun momentsSummary(moments: List<MomentEntity>, is24Hour: Boolean): String =
    if (moments.isEmpty()) "None yet. Add the things you already do each day." else
        moments.joinToString(" · ") { it.name + " " + clockWords(it.minuteOfDay, is24Hour) }

/**
 * Your day (Settings › Your day): the moments habits can be planned after.
 * The list opens an editor in place, like the Schedule sub-sheet.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun YourDaySheet(
    moments: List<MomentEntity>,
    momentUse: Map<Long, Int>,
    onSave: (MomentEntity) -> Unit,
    onDelete: (MomentEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    var editing by remember { mutableStateOf<MomentEntity?>(null) }
    MeruSheet(onDismissRequest = onDismiss) {
        AnimatedContent(targetState = editing, label = "yourDay") { target ->
            if (target == null) {
                MomentList(moments, momentUse, onEdit = { editing = it }, onAdd = {
                    editing = MomentEntity(name = "", minuteOfDay = 12 * 60, sortOrder = (moments.maxOfOrNull { it.sortOrder } ?: -1) + 1)
                }, onClose = onDismiss)
            } else {
                MomentEditor(
                    moment = target,
                    uses = momentUse[target.id] ?: 0,
                    onSave = { onSave(it); editing = null },
                    onDelete = { onDelete(it); editing = null },
                    onBack = { editing = null },
                )
            }
        }
    }
}

@Composable
private fun MomentList(
    moments: List<MomentEntity>,
    momentUse: Map<Long, Int>,
    onEdit: (MomentEntity) -> Unit,
    onAdd: () -> Unit,
    onClose: () -> Unit,
) {
    val is24 = rememberIs24Hour()
    SheetScaffold(title = "Your day", onClose = onClose) {
        Text(
            "Moments are things you already do. A habit planned after one starts when it does, and its reminder comes 10 minutes later.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp),
        )
        SectionLabel("Moments")
        AppPanel {
            moments.forEachIndexed { i, m ->
                val uses = momentUse[m.id] ?: 0
                AppRow(
                    title = m.name,
                    subtitle = if (uses == 0) null else "$uses habit${if (uses == 1) "" else "s"} after it",
                    value = clockWords(m.minuteOfDay, is24),
                    valueMono = true,
                    divider = i > 0,
                    chevron = true,
                    onClick = { onEdit(m) },
                )
            }
            if (moments.isNotEmpty()) Hairline()
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onAdd)
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text("Add a moment", style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun MomentEditor(
    moment: MomentEntity,
    uses: Int,
    onSave: (MomentEntity) -> Unit,
    onDelete: (MomentEntity) -> Unit,
    onBack: () -> Unit,
) {
    val is24 = rememberIs24Hour()
    var name by remember(moment) { mutableStateOf(moment.name) }
    var minute by remember(moment) { mutableStateOf(moment.minuteOfDay) }
    var picking by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val isNew = moment.id == 0L
    val habitsWord = "$uses habit${if (uses == 1) "" else "s"}"

    SheetScaffold(
        title = if (isNew) "New moment" else moment.name,
        onBack = onBack,
        primaryLabel = if (isNew) "Add moment" else "Save",
        primaryEnabled = name.isNotBlank(),
        onPrimary = { onSave(moment.copy(name = name.trim(), minuteOfDay = minute)) },
    ) {
        SectionLabel("Name")
        SunkenField(
            value = name,
            onValueChange = { name = it },
            placeholder = "Walk the dog, School run…",
            label = "Moment name",
            maxLength = 24,
            modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
        )
        SectionLabel("Usually at")
        // Onboard3's well: "Coffee is usually around 6:30 am  −  +", 15 minutes a tap;
        // the time itself opens the clock for an exact minute.
        UsuallyWell(
            name = name.trim().ifBlank { "It" },
            minute = minute,
            is24 = is24,
            onMinute = { minute = it },
            onPick = { picking = true },
        )
        Text(
            if (uses == 0) {
                "Habits you plan after it start when it does; their reminder comes 10 minutes later."
            } else {
                "Moves the on-plan window for $habitsWord from tomorrow. Past days keep their score."
            },
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 22.dp).padding(top = 10.dp),
        )
        if (!isNew) {
            SectionLabel("Delete")
            AppPanel {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { confirmDelete = true }
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Delete moment",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold),
                            color = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            when (uses) {
                                0 -> "No habits are planned after it."
                                1 -> "Its habit keeps ${clockWords(moment.minuteOfDay, is24)} as a set time."
                                else -> "Its $uses habits keep ${clockWords(moment.minuteOfDay, is24)} as a set time."
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    if (picking) {
        TimeOfDayDialog(
            title = name.ifBlank { "Moment" },
            initialMinutes = minute,
            onConfirm = { minute = it; picking = false },
            onDismiss = { picking = false },
        )
    }
    if (confirmDelete) {
        MeruConfirmDialog(
            title = "Delete ${moment.name}?",
            message = if (uses == 0) {
                "No habits are planned after it."
            } else {
                "$uses habit${if (uses == 1) " keeps" else "s keep"} ${clockWords(moment.minuteOfDay, is24)} as a set time from tomorrow. Past days keep their score."
            },
            confirmLabel = "Delete",
            isDestructive = true,
            onConfirm = { confirmDelete = false; onDelete(moment) },
            onDismiss = { confirmDelete = false },
        )
    }
}

private const val DAY_MINUTES = 24 * 60

/** 44 dp sunken well: a diamond moment mark, "<name> is usually around <time>", − and + by 15 minutes. */
@Composable
internal fun UsuallyWell(name: String, minute: Int, is24: Boolean, onMinute: (Int) -> Unit, onPick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val time = clockWords(minute, is24)
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            // Grows to two lines at a large font so the time is never the part cut off.
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(9.dp).rotate(45f).clip(RoundedCornerShape(2.dp)).background(Roles.ink3))
        Spacer(Modifier.width(10.dp))
        Text(
            buildAnnotatedString {
                append("$name is usually around ")
                withStyle(SpanStyle(fontFamily = MeruMono.kicker.fontFamily, color = ink, fontWeight = FontWeight.Bold)) { append(time) }
            },
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
            color = ink2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .clickable(role = Role.Button, onClickLabel = "Pick an exact time", onClick = onPick)
                .padding(vertical = 12.dp),
        )
        Box(
            Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button) { onMinute(Math.floorMod(minute - 15, DAY_MINUTES)) }
                .semantics { contentDescription = "15 minutes earlier" },
            contentAlignment = Alignment.Center,
        ) { Text("−", style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.ExtraBold), color = ink) }
        Box(
            Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button) { onMinute(Math.floorMod(minute + 15, DAY_MINUTES)) }
                .semantics { contentDescription = "15 minutes later" },
            contentAlignment = Alignment.Center,
        ) { Text("+", style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.ExtraBold), color = ink) }
    }
}
