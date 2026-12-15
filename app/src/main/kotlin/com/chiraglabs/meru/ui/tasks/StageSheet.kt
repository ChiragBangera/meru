package com.chiraglabs.meru.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.data.STAGE_DONE
import com.chiraglabs.meru.data.STAGE_NEXT
import com.chiraglabs.meru.data.StageEntity
import com.chiraglabs.meru.data.Stages
import com.chiraglabs.meru.ui.components.Hairline
import com.chiraglabs.meru.ui.components.MeruConfirmDialog
import com.chiraglabs.meru.ui.components.AppPanel
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.SectionLabel
import com.chiraglabs.meru.ui.components.SheetScaffold
import com.chiraglabs.meru.ui.components.SunkenField

/**
 * "+ Stage" and a column's name on Your stages. No board draws this sheet; it
 * is built from Your day's moment editor: Name, Place (earlier / later), and
 * the danger row. Next and Done can be renamed but stay; Done is always last.
 */
@Composable
fun StageSheet(
    /** Null = a new stage. */
    stage: StageEntity?,
    stages: List<StageEntity>,
    taskCount: Int,
    onAdd: (String) -> Unit,
    onRename: (Long, String) -> Unit,
    onMove: (Long, Int) -> Unit,
    onDelete: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(stage?.id) { mutableStateOf(stage?.name.orEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val isNew = stage == null
    val open = Stages.ordered(stages).filter { it.id != STAGE_DONE }
    val place = open.indexOfFirst { it.id == stage?.id }
    val nextName = stages.firstOrNull { it.id == STAGE_NEXT }?.name ?: "Next"

    MeruSheet(onDismissRequest = onDismiss) {
        SheetScaffold(
            title = if (isNew) "New stage" else stage.name,
            onClose = onDismiss,
            primaryLabel = if (isNew) "Add stage" else "Save",
            primaryEnabled = name.isNotBlank(),
            onPrimary = {
                if (isNew) onAdd(name.trim()) else if (name.trim() != stage.name) onRename(stage.id, name.trim())
                onDismiss()
            },
        ) {
            Text(
                if (isNew) {
                    "A new column on Your stages, just before Done. Tap a card to move it on, or hold and drag it here."
                } else if (stage.id == STAGE_DONE) {
                    "Moving a card here completes the task. Done is always the last column."
                } else {
                    "$taskCount task${if (taskCount == 1) "" else "s"} in this column."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp),
            )
            SectionLabel("Name")
            SunkenField(
                value = name,
                onValueChange = { name = it },
                placeholder = "Review, Blocked, This week…",
                label = "Stage name",
                maxLength = 20,
                modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
            )
            if (!isNew && stage.id != STAGE_DONE && open.size > 1) {
                SectionLabel("Place")
                AppPanel {
                    PlaceRow("Move earlier", if (place > 0) "Before ${open[place - 1].name}" else "Already first", enabled = place > 0) {
                        onMove(stage.id, -1)
                    }
                    Hairline()
                    PlaceRow(
                        "Move later",
                        if (place in 0 until open.size - 1) "After ${open[place + 1].name}" else "Already last before Done",
                        enabled = place in 0 until open.size - 1,
                    ) { onMove(stage.id, 1) }
                }
            }
            if (!isNew && Stages.deletable(stage)) {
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
                                "Delete stage",
                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold),
                                color = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                moveWords(taskCount, nextName),
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete && stage != null) {
        MeruConfirmDialog(
            title = "Delete ${stage.name}?",
            message = moveWords(taskCount, nextName),
            confirmLabel = "Delete",
            isDestructive = true,
            onConfirm = {
                confirmDelete = false
                onDelete(stage.id)
                onDismiss()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

private fun moveWords(count: Int, nextName: String): String = when (count) {
    0 -> "No tasks are in it."
    1 -> "Its task moves to $nextName."
    else -> "Its $count tasks move to $nextName."
}

@Composable
private fun PlaceRow(title: String, sub: String, enabled: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold),
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            sub,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
