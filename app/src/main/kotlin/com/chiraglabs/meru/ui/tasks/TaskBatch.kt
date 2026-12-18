package com.chiraglabs.meru.ui.tasks

import com.chiraglabs.meru.ui.components.LiveButton
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.data.TagEntity
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.TagPickerDialog
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import com.chiraglabs.meru.ui.theme.tagAccent

// Select and batch edit (TaskBatch board): the header while selecting, the
// round select mark, the bar in the dock's place and the Edit N tasks sheet.

/** "✕  3 selected  [Select all]" and the line under it. */
@Composable
internal fun SelectHeader(count: Int, allPicked: Boolean, onExit: () -> Unit, onSelectAll: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onExit)
                    .semantics { contentDescription = "Exit selection" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(TaskIcons.Close, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
            }
            Text(
                "$count selected",
                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp),
                maxLines = 1,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            LiveButton()
            val shape = RoundedCornerShape(14.dp)
            Box(
                Modifier
                    .height(40.dp)
                    .elevation(Elevation.E1, shape)
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surface)
                    .clickable(role = Role.Button, onClick = onSelectAll)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (allPicked) "Select none" else "Select all",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold),
                )
            }
        }
        Text(
            "Hold any task in List to start selecting. Tap to add or remove.",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp),
        )
    }
}

/** The 26 dp round mark: an ink ring, filled ink with a tick when picked. */
@Composable
internal fun SelectMark(picked: Boolean) {
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        if (picked) {
            Box(Modifier.size(26.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                Icon(TaskIcons.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
            }
        } else {
            Box(Modifier.size(26.dp).border(2.dp, Roles.ink3, CircleShape))
        }
    }
}

/** Which part of the sheet a bar button opens. */
enum class BatchPart { DATE, PRIORITY, TAG }

/** Done · Date · Priority · Tag · Delete on the dock's ink glass. */
@Composable
internal fun BatchBar(
    open: BatchPart?,
    enabled: Boolean,
    onDone: () -> Unit,
    onOpen: (BatchPart) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(26.dp)
    val fg = if (isDarkScheme) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.background
    Row(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .elevation(Elevation.E3, shape)
            .clip(shape)
            .background(Roles.dockGlass)
            .padding(6.dp)
            .semantics { contentDescription = "Batch actions" },
    ) {
        BarAction(TaskIcons.Check, "Done", fg, false, enabled, onDone)
        BarAction(TaskIcons.Calendar, "Date", fg, open == BatchPart.DATE, enabled) { onOpen(BatchPart.DATE) }
        BarAction(TaskIcons.FlagOutline, "Priority", fg, open == BatchPart.PRIORITY, enabled) { onOpen(BatchPart.PRIORITY) }
        BarAction(TaskIcons.Tag, "Tag", fg, open == BatchPart.TAG, enabled) { onOpen(BatchPart.TAG) }
        BarAction(TaskIcons.Trash, "Delete", InkSaffron.DangerDark, false, enabled, onDelete)
    }
}

@Composable
private fun RowScope.BarAction(icon: ImageVector, label: String, color: Color, on: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val tint = if (enabled) color else color.copy(alpha = 0.4f)
    Column(
        Modifier
            .weight(1f)
            .height(52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (on) Color.White.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        val style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = tint)
        BasicText(label, style = style, maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = style.fontSize))
    }
}

/**
 * Edit N tasks: DUE DATE, PRIORITY, TAGS, "Apply to N tasks". Opens at the
 * part the bar button named; anything left on No change stays as it is.
 */
@Composable
internal fun BatchSheet(
    count: Int,
    part: BatchPart,
    today: java.time.LocalDate,
    allTags: List<TagEntity>,
    /** Tags at least one picked task has: what − Remove a tag offers. */
    pickedTags: List<TagEntity>,
    /** A tag made in the picker: [onMade] gets its id so it's the one added. */
    onCreateTag: (name: String, colorKey: String?, icon: String?, onMade: (Long) -> Unit) -> Unit,
    onApply: (BatchEdit) -> Unit,
    onDismiss: () -> Unit,
) {
    var edit by remember { mutableStateOf(BatchEdit()) }
    var picking by remember { mutableStateOf(false) }
    var tagPicker by remember { mutableStateOf<Boolean?>(null) } // true = add, false = remove
    val dateAt = remember { BringIntoViewRequester() }
    val prioAt = remember { BringIntoViewRequester() }
    val tagAt = remember { BringIntoViewRequester() }
    LaunchedEffect(part) {
        when (part) {
            BatchPart.DATE -> dateAt
            BatchPart.PRIORITY -> prioAt
            BatchPart.TAG -> tagAt
        }.bringIntoView()
    }
    fun tagName(id: Long?) = allTags.firstOrNull { it.id == id }

    MeruSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp)
                .navigationBarsPadding(),
        ) {
            Text(
                "Edit ${TaskSelection.tasks(count)}",
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 19.sp, fontWeight = FontWeight.ExtraBold),
                modifier = Modifier.semantics { heading() },
            )
            Text(
                "Anything left on “No change” stays as it is on each task. A new date keeps each task’s own time.",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Box(Modifier.bringIntoViewRequester(dateAt)) { Section("DUE DATE", top = 16.dp) }
            ChipGrid(BatchDate.entries, columns = 3) { d ->
                Chip(
                    TaskSelection.dateLabel(d, edit.picked),
                    selected = edit.date == d && (d != BatchDate.PICK || edit.picked != null),
                    role = Role.RadioButton,
                    modifier = Modifier.weight(1f),
                    side = 6.dp,
                ) {
                    if (d == BatchDate.PICK) picking = true else edit = edit.copy(date = d)
                }
            }
            Box(Modifier.bringIntoViewRequester(prioAt)) { Section("PRIORITY", top = 16.dp) }
            ChipGrid(TaskSelection.PRIORITIES, columns = 4) { (p, label) ->
                Chip(label, selected = edit.priority == p, role = Role.RadioButton, modifier = Modifier.weight(1f), side = 6.dp) {
                    edit = edit.copy(priority = p)
                }
            }
            Box(Modifier.bringIntoViewRequester(tagAt)) { Section("TAGS", top = 16.dp) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val add = tagName(edit.addTag)
                Chip(
                    if (add != null) "+ #${add.name}" else "+ Add a tag",
                    selected = add != null,
                    role = Role.Button,
                    dot = add?.let { tagAccent(it).main },
                ) { tagPicker = true }
                val remove = tagName(edit.removeTag)
                if (pickedTags.isNotEmpty() || remove != null) {
                    Chip(
                        if (remove != null) "− #${remove.name}" else "− Remove a tag",
                        selected = remove != null,
                        role = Role.Button,
                        dot = remove?.let { tagAccent(it).main },
                    ) { tagPicker = false }
                }
            }
            Spacer(Modifier.height(18.dp))
            PrimaryButton("Apply to ${TaskSelection.tasks(count)}", { onApply(edit) }, enabled = !edit.isEmpty)
        }
    }

    if (picking) {
        TaskDatePicker(
            initial = edit.picked ?: today,
            onPick = {
                edit = edit.copy(date = BatchDate.PICK, picked = it)
                picking = false
            },
            onDismiss = { picking = false },
        )
    }

    tagPicker?.let { adding ->
        val chosen = if (adding) edit.addTag else edit.removeTag
        TagPickerDialog(
            allTags = if (adding) allTags else pickedTags,
            selectedTagIds = setOfNotNull(chosen),
            tagUsageCounts = emptyMap(),
            onToggleTag = { id ->
                val next = if (id == chosen) null else id
                edit = if (adding) edit.copy(addTag = next) else edit.copy(removeTag = next)
                tagPicker = null
            },
            onCreateTag = { name, color, icon ->
                if (adding) {
                    onCreateTag(name, color, icon) { id ->
                        edit = edit.copy(addTag = id)
                        tagPicker = null
                    }
                }
            },
            onDismiss = { tagPicker = null },
        )
    }
}
