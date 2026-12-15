package com.chiraglabs.meru.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.settings.TaskGroupBy
import com.chiraglabs.meru.settings.TaskLayout
import com.chiraglabs.meru.settings.TaskPinPlacement
import com.chiraglabs.meru.settings.TaskSortMode
import com.chiraglabs.meru.ui.components.Hairline
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.components.Radio
import com.chiraglabs.meru.ui.components.MeruSegmented
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import com.chiraglabs.meru.ui.theme.tagAccent

/** Everything View and filter sets, applied together by "Show N tasks". */
data class TaskViewChoice(
    val layout: TaskLayout,
    val groupBy: TaskGroupBy,
    val sort: TaskSortMode,
    val pins: TaskPinPlacement,
    val notes: Boolean,
    val showDone: Boolean,
    val filter: TaskListFilter,
)

private val DEFAULT_VIEW = TaskViewChoice(
    layout = TaskLayout.LIST,
    groupBy = TaskGroupBy.SECTIONS,
    sort = TaskSortMode.DUE_DATE,
    pins = TaskPinPlacement.TOP_OF_SCREEN,
    notes = true,
    showDone = true,
    filter = TaskListFilter(),
)

/**
 * View and filter (TaskView board): VIEW cards, GROUP BY radios, SORT chips,
 * PINNED TASKS, SHOW switches, FILTER chips and "Show N tasks". Nothing applies
 * until that button; Reset all puts every choice back.
 */
@Composable
fun TaskViewSheet(
    state: TasksUiState,
    layout: TaskLayout,
    onApply: (TaskViewChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    val o = state.options
    var v by remember {
        mutableStateOf(TaskViewChoice(layout, o.groupBy, o.sort, o.pins, state.showNotesPreview, state.showCompletedToday, o.filter))
    }
    val n = TaskList.countFor(state.rows, v.filter, state.today)
    val paper = MaterialTheme.colorScheme.background
    val tags = remember(state.rows) { state.rows.flatMap { it.tags }.distinctBy { it.id }.sortedBy { it.name.lowercase() } }

    MeruSheet(onDismissRequest = onDismiss) {
        Box(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 108.dp),
            ) {
                Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "View and filter",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, fontWeight = FontWeight.ExtraBold),
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    val changed = v != DEFAULT_VIEW
                    Box(
                        Modifier
                            .height(36.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = changed, role = Role.Button) { v = DEFAULT_VIEW }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "Reset all",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold),
                            color = if (changed) (if (isDarkScheme) InkSaffron.SaffronLight else InkSaffron.SaffronText) else Roles.ink3,
                        )
                    }
                }

                Section("VIEW")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple(TaskLayout.LIST, "List", "Grouped rows"),
                        Triple(TaskLayout.BOARD, "Board", "Kanban columns"),
                        Triple(TaskLayout.MATRIX, "Matrix", "Urgent × important"),
                    ).forEach { (l, title, sub) ->
                        ViewCard(l, title, sub, selected = v.layout == l, modifier = Modifier.weight(1f)) { v = v.copy(layout = l) }
                    }
                }

                Section("GROUP BY", "LIST · BOARD COLUMNS")
                Panel {
                    listOf(
                        Triple(TaskGroupBy.SECTIONS, "When it's due", "Overdue, Today, Upcoming, Someday"),
                        Triple(TaskGroupBy.PRIORITY, "Priority", "High, Medium, Low, each with its progress"),
                        Triple(TaskGroupBy.TAGS, "Tag", "One group per tag you can fold away"),
                        Triple(TaskGroupBy.NONE, "One list", "Everything together, sorted as below"),
                    ).forEachIndexed { i, (g, title, sub) ->
                        if (i > 0) Hairline()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(selected = v.groupBy == g, role = Role.RadioButton) { v = v.copy(groupBy = g) }
                                .heightIn(min = 56.dp)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Radio(v.groupBy == g)
                            Column(Modifier.weight(1f)) {
                                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold))
                                Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                Section("SORT INSIDE EACH GROUP")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(TaskSortMode.DUE_DATE to "Due date", TaskSortMode.PRIORITY to "Priority", TaskSortMode.NAME to "Name A–Z").forEach { (s, label) ->
                        Chip(label, selected = v.sort == s, role = Role.RadioButton) { v = v.copy(sort = s) }
                    }
                }

                Section("PINNED TASKS")
                MeruSegmented(
                    options = listOf(TaskPinPlacement.TOP_OF_SCREEN, TaskPinPlacement.INSIDE_GROUPS),
                    selectedOption = v.pins,
                    onSelect = { v = v.copy(pins = it) },
                    labelProvider = { if (it == TaskPinPlacement.TOP_OF_SCREEN) "Top of the screen" else "Inside their group" },
                    modifier = Modifier.fillMaxWidth(),
                )

                Section("SHOW")
                Panel {
                    SwitchRow("Notes under titles", "One line, so you don't have to open the task", v.notes) { v = v.copy(notes = it) }
                    Hairline()
                    SwitchRow("What I finished today", "Stays at the bottom, settled, until midnight", v.showDone) { v = v.copy(showDone = it) }
                }

                Section("FILTER", if (v.filter.active > 0) "${v.filter.active} ACTIVE" else "NONE")
                SubLabel("Due", top = 0.dp)
                ChipGrid(DueBucket.entries, columns = 4) { d ->
                    val on = d in v.filter.due
                    Chip(d.label, selected = on, role = Role.Checkbox, modifier = Modifier.weight(1f)) {
                        v = v.copy(filter = v.filter.copy(due = if (on) v.filter.due - d else v.filter.due + d))
                    }
                }
                SubLabel("Priority")
                ChipGrid(listOf(2 to "High", 1 to "Medium", 0 to "Low"), columns = 3) { (p, label) ->
                    val on = p in v.filter.priorities
                    Chip(label, selected = on, role = Role.Checkbox, modifier = Modifier.weight(1f)) {
                        v = v.copy(filter = v.filter.copy(priorities = if (on) v.filter.priorities - p else v.filter.priorities + p))
                    }
                }
                if (tags.isNotEmpty()) {
                    SubLabel("Tags")
                    ChipGrid(tags, columns = 3) { tag ->
                        val on = tag.id in v.filter.tagIds
                        val accent = tagAccent(tag)
                        Chip("#${tag.name}", selected = on, role = Role.Checkbox, modifier = Modifier.weight(1f), dot = if (on) accent.inverseMain else accent.main) {
                            v = v.copy(filter = v.filter.copy(tagIds = if (on) v.filter.tagIds - tag.id else v.filter.tagIds + tag.id))
                        }
                    }
                }
            }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(0f to paper.copy(alpha = 0f), 0.3f to paper))
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
            ) {
                PrimaryButton(if (n == 1) "Show 1 task" else "Show $n tasks", { onApply(v) })
            }
        }
    }
}

/** A VIEW card: a little drawing of the layout, its name and a line. */
@Composable
private fun ViewCard(layout: TaskLayout, title: String, sub: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val ink = MaterialTheme.colorScheme.onSurface
    Column(
        modifier
            .elevation(if (selected) Elevation.E2 else Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .then(if (selected) Modifier.border(2.dp, ink, shape) else Modifier)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 9.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.background),
        ) { Sketch(layout) }
        Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold), modifier = Modifier.padding(top = 7.dp))
        Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 15.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
    }
}

@Composable
private fun BoxScope.Sketch(layout: TaskLayout) {
    // Neutral sketches: tasks have no hue, and saffron is never decoration.
    val bar = if (isDarkScheme) MaterialTheme.colorScheme.surfaceContainerHighest else Color(0xFFDAD5CA)
    @Composable
    fun block(x: Dp, y: Dp, w: Dp?, h: Dp, c: Color, endInset: Dp = 0.dp) {
        Box(
            Modifier
                .offset(x = x, y = y)
                .then(if (w != null) Modifier.width(w) else Modifier.fillMaxWidth().padding(end = endInset + x + x))
                .height(h)
                .clip(RoundedCornerShape(if (h > 8.dp) 4.dp else 3.dp))
                .background(c),
        )
    }
    when (layout) {
        TaskLayout.LIST -> {
            block(8.dp, 8.dp, null, 7.dp, bar, 0.dp)
            block(8.dp, 19.dp, null, 7.dp, bar, 6.dp)
            block(8.dp, 30.dp, null, 7.dp, bar, 12.dp)
        }
        TaskLayout.BOARD -> {
            block(8.dp, 7.dp, 16.dp, 30.dp, bar)
            block(28.dp, 7.dp, 16.dp, 18.dp, bar)
            block(48.dp, 7.dp, 16.dp, 24.dp, bar)
        }
        TaskLayout.MATRIX -> {
            block(8.dp, 6.dp, 24.dp, 14.dp, bar)
            block(36.dp, 6.dp, 24.dp, 14.dp, bar)
            block(8.dp, 24.dp, 24.dp, 14.dp, bar)
            block(36.dp, 24.dp, 24.dp, 14.dp, bar)
        }
    }
}
