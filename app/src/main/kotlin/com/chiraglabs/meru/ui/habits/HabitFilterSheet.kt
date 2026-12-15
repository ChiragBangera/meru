package com.chiraglabs.meru.ui.habits

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.data.TagEntity
import com.chiraglabs.meru.settings.HabitSortMode
import com.chiraglabs.meru.ui.components.Hairline
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.components.Radio
import com.chiraglabs.meru.ui.components.MeruSegmented
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import com.chiraglabs.meru.ui.theme.tagAccent

/**
 * Filter and sort (HabitFilter board): TRACKING with counts, SHOW tiles, tag
 * search and tiles, ORDER radios with a "First up" preview, and "Show N
 * habits". Nothing applies until that button.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HabitFilterSheet(
    items: List<FilterItem>,
    /** Tags on at least one habit. */
    tags: List<TagEntity>,
    /** Tags only on tasks, named in the note under the tag tiles. */
    taskOnlyTags: List<String>,
    initial: HabitFilter,
    onApply: (HabitFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    var f by remember { mutableStateOf(initial) }
    var q by remember { mutableStateOf("") }
    val result = HabitFilters.result(items, f)
    val changed = !f.isDefault || q.isNotEmpty()
    val paper = MaterialTheme.colorScheme.background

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
                        "Filter and sort",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, fontWeight = FontWeight.ExtraBold),
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    Box(
                        Modifier
                            .height(36.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = changed, role = Role.Button) {
                                f = HabitFilter()
                                q = ""
                            }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "Reset all",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold),
                            color = if (changed) {
                                if (isDarkScheme) InkSaffron.SaffronLight else InkSaffron.SaffronText
                            } else {
                                Roles.ink3
                            },
                        )
                    }
                }

                Section("TRACKING", top = 8.dp)
                MeruSegmented(
                    options = TypeChip.entries,
                    selectedOption = f.kind,
                    onSelect = { f = f.copy(kind = it) },
                    height = 44.dp,
                    labelProvider = { it.label },
                    countProvider = { "${HabitFilters.kindCount(items, f, it)}" },
                    modifier = Modifier.fillMaxWidth(),
                )

                Section("SHOW")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HabitShow.entries.forEach { s ->
                        Tile(
                            selected = s in f.show,
                            onToggle = { f = f.copy(show = if (s in f.show) f.show - s else f.show + s) },
                            modifier = Modifier.weight(1f),
                            count = HabitFilters.statusCount(items, s),
                        ) {
                            // Three tiles share a narrow row: at a large font the word shrinks to fit rather than being cut.
                            val style = tileText
                            val fg = androidx.compose.material3.LocalContentColor.current
                            androidx.compose.foundation.text.BasicText(
                                s.label,
                                style = style,
                                color = { fg },
                                maxLines = 1,
                                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = style.fontSize),
                            )
                        }
                    }
                }
                Note(HabitFilters.statusNote(f.show))

                Section("TAGS", HabitFilters.tagNote(f.tagIds.size))
                if (tags.isNotEmpty()) SearchField(q, { q = it }, "Search ${tags.size} tag${if (tags.size == 1) "" else "s"}")
                val shown = tags.filter { q.isBlank() || it.name.contains(q.trim(), ignoreCase = true) }
                if (tags.isEmpty()) {
                    Note("No habit has a tag yet. Add tags from a habit's More.", top = 0.dp)
                } else if (shown.isEmpty()) {
                    Text(
                        "No tag matches “${q.trim()}”",
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                        color = Roles.ink3,
                        modifier = Modifier.height(44.dp).padding(start = 4.dp, top = 12.dp),
                    )
                } else {
                    Spacer(Modifier.height(10.dp))
                    shown.chunked(2).forEach { pair ->
                        Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            pair.forEach { tag ->
                                val picked = tag.id in f.tagIds
                                val n = HabitFilters.tagCount(items, f, tag.id)
                                val accent = tagAccent(tag)
                                Tile(
                                    selected = picked,
                                    onToggle = { f = f.copy(tagIds = if (picked) f.tagIds - tag.id else f.tagIds + tag.id) },
                                    modifier = Modifier.weight(1f).alpha(if (n == 0 && !picked) 0.45f else 1f),
                                    count = n,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Box(Modifier.size(8.dp).clip(CircleShape).background(if (picked) accent.inverseMain else accent.main))
                                        Text("#${tag.name}", style = tileText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
                if (taskOnlyTags.isNotEmpty()) Note(taskOnlyNote(taskOnlyTags), top = 2.dp)

                Section("ORDER")
                OrderPanel(f.order) { f = f.copy(order = it) }
                Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("First up", style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.ExtraBold))
                    Text(
                        HabitFilters.preview(items, f),
                        style = MeruMono.kicker.copy(fontSize = 11.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
                PrimaryButton(HabitFilters.showLabel(result.size), { onApply(f) }, enabled = result.isNotEmpty())
            }
        }
    }
}

/** "Home and Admin are only on tasks, so they stay off this list." */
fun taskOnlyNote(names: List<String>): String {
    val list = when (names.size) {
        1 -> names[0]
        else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
    }
    return if (names.size == 1) "$list is only on tasks, so it stays off this list." else "$list are only on tasks, so they stay off this list."
}

private val tileText
    @Composable get() = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold)

@Composable
private fun Section(text: String, note: String = "", top: androidx.compose.ui.unit.Dp = 20.dp) {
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
private fun Note(text: String, top: androidx.compose.ui.unit.Dp = 8.dp) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = top),
    )
}

private val TileShape = RoundedCornerShape(14.dp)

/** A 44 dp toggle tile: ink when on, white at e1 when off, a mono count at the end. */
@Composable
private fun Tile(selected: Boolean, onToggle: () -> Unit, modifier: Modifier, count: Int, label: @Composable () -> Unit) {
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Row(
        modifier
            .then(if (selected) Modifier else Modifier.elevation(Elevation.E1, TileShape))
            .clip(TileShape)
            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .height(44.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides fg) { label() }
        }
        Spacer(Modifier.width(8.dp))
        Text("$count", style = MeruMono.kicker.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp), color = fg.copy(alpha = 0.65f))
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String) {
    val shape = RoundedCornerShape(15.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.Search, null, tint = Roles.ink3, modifier = Modifier.size(16.dp))
        val style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, style = style, color = Roles.ink3)
            BasicTextField(
                value = value,
                onValueChange = { onChange(it.take(40)) },
                singleLine = true,
                textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
            )
        }
    }
}

@Composable
private fun ColumnScope.OrderPanel(order: HabitSortMode, onPick: (HabitSortMode) -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface),
    ) {
        HabitSortMode.entries.forEachIndexed { i, mode ->
            if (i > 0) Hairline()
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = mode == order, role = Role.RadioButton) { onPick(mode) }
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Radio(mode == order)
                Column(Modifier.weight(1f)) {
                    Text(mode.label, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold))
                    Text(
                        mode.sub,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
