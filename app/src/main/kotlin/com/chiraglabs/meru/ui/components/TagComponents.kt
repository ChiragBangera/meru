package com.chiraglabs.meru.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.chiraglabs.meru.data.TagEntity
import com.chiraglabs.meru.ui.theme.TagAccentPalette
import com.chiraglabs.meru.ui.theme.tagAccent

import com.chiraglabs.meru.ui.theme.TagIconPalette
import com.chiraglabs.meru.ui.theme.TagIconView

/** Colours of a selected tag surface: theme ink, never the tag's hue. */
data class TagInk(val container: Color, val content: Color)

/**
 * The one "selected" treatment for anything tag-shaped (chips, filter chips,
 * picker rows): an ink fill in the theme's onSurface with surface-coloured
 * text. Neutral on every preset, unmistakable at a glance, and it leaves the
 * tag's colour to its dot. Unselected callers get the resting neutrals.
 */
@Composable
fun tagInk(selected: Boolean = true): TagInk {
    val scheme = MaterialTheme.colorScheme
    return if (selected) TagInk(scheme.onSurface, scheme.surface)
    else TagInk(scheme.surfaceContainerHigh, scheme.onSurface)
}

/**
 * Searchable popover/dialog picker for tags.
 */
@Composable
fun TagPickerDialog(
    allTags: List<TagEntity>,
    selectedTagIds: Set<Long>,
    tagUsageCounts: Map<Long, Pair<Int, Int>>,
    onToggleTag: (Long) -> Unit,
    onCreateTag: (String, String?, String?) -> Unit,
    onDismiss: () -> Unit,
    onOpenManageTags: (() -> Unit)? = null,
) {
    var searchQuery by remember { mutableStateOf("") }
    var newTagColorKey by remember { mutableStateOf("blue") }
    var newTagIconKey by remember { mutableStateOf<String?>(null) }
    val cleanQuery = searchQuery.trim()

    val filteredTags = remember(allTags, cleanQuery) {
        if (cleanQuery.isEmpty()) {
            allTags
        } else {
            allTags.filter { it.name.contains(cleanQuery, ignoreCase = true) }
        }
    }

    val exactMatchExists = remember(allTags, cleanQuery) {
        allTags.any { it.name.equals(cleanQuery, ignoreCase = true) }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MeruDialogShape,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Select Tags",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onDismiss)
                            .padding(2.dp),
                    )
                }

                Spacer(Modifier.height(14.dp))

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { if (it.length <= 32) searchQuery = it },
                    placeholder = {
                        Text(
                            text = "Search or type new tag...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = if (cleanQuery.isNotEmpty() && !exactMatchExists) ImeAction.Done else ImeAction.None,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (cleanQuery.isNotEmpty() && !exactMatchExists) {
                                onCreateTag(cleanQuery, newTagColorKey, newTagIconKey)
                                searchQuery = ""
                            }
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                )

                Spacer(Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp),
                ) {
                    if (filteredTags.isEmpty() && (cleanQuery.isEmpty() || exactMatchExists)) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (allTags.isEmpty()) "No tags created yet" else "No matching tags",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                )
                            }
                        }
                    }

                    items(filteredTags, key = { it.id }) { tag ->
                        val isSelected = tag.id in selectedTagIds
                        val accent = tagAccent(tag)
                        val counts = tagUsageCounts[tag.id]

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onToggleTag(tag.id) }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { onToggleTag(tag.id) },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = MaterialTheme.colorScheme.onSurface,
                                    checkmarkColor = MaterialTheme.colorScheme.surface,
                                    uncheckedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                ),
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            TagIconView(
                                icon = tag.icon,
                                color = accent.main,
                                size = 16.dp,
                                fallbackToDot = true,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "#${tag.name}",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            if (counts != null) {
                                val (hCount, tCount) = counts
                                val label = when {
                                    hCount > 0 && tCount > 0 -> "$hCount h · $tCount t"
                                    hCount > 0 -> "$hCount habit${if (hCount > 1) "s" else ""}"
                                    tCount > 0 -> "$tCount task${if (tCount > 1) "s" else ""}"
                                    else -> ""
                                }
                                if (label.isNotEmpty()) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    )
                                }
                            }
                        }
                    }
                }

                if (cleanQuery.isNotEmpty() && !exactMatchExists) {
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Spacer(Modifier.height(8.dp))

                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Colour & icon",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(6.dp))
                        // 8-color palette selector
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TagAccentPalette.keys.forEach { key ->
                                val accent = tagAccent(colorKey = key, name = key)
                                val isChosen = newTagColorKey == key
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(accent.main)
                                        .clickable { newTagColorKey = key },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (isChosen) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        // Optional icon / emoji selector
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // None / dot choice
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (newTagIconKey == null) tagInk().container else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = if (newTagIconKey == null) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .height(26.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { newTagIconKey = null },
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(horizontal = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "None",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        fontWeight = FontWeight.Medium,
                                        color = if (newTagIconKey == null) tagInk().content else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            TagIconPalette.options.forEach { opt ->
                                val isChosen = newTagIconKey == opt.key
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isChosen) tagInk().container else MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = if (isChosen) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { newTagIconKey = opt.key },
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = opt.icon,
                                            contentDescription = opt.label,
                                            tint = if (isChosen) tagInk().content else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        val isDark = isSystemInDarkTheme()
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primary,
                            shadowElevation = if (isDark) 1.dp else 2.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onCreateTag(cleanQuery, newTagColorKey, newTagIconKey)
                                    searchQuery = ""
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "Create \"#$cleanQuery\"",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onOpenManageTags != null) {
                        TextButton(
                            onClick = {
                                onDismiss()
                                onOpenManageTags()
                            },
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Manage all tags",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }

                    MeruDialogPrimaryButton(
                        text = "Done",
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}
