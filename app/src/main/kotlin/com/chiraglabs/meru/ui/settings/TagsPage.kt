package com.chiraglabs.meru.ui.settings

import com.chiraglabs.meru.ui.components.LiveButton
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.TagEntity
import com.chiraglabs.meru.ui.components.Hairline
import com.chiraglabs.meru.ui.components.LocalSnackbarHost
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.offerUndo
import com.chiraglabs.meru.ui.components.showNote
import com.chiraglabs.meru.ui.tasks.TaskIcons
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.TagAccentPalette
import com.chiraglabs.meru.ui.theme.TagIconPalette
import com.chiraglabs.meru.ui.theme.TagIconView
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Settings › Tags (board ManageTags): one set shared by habits and tasks.
 * Tap a tag to rename, recolour, change its icon or delete it (with Undo).
 */
@Composable
fun TagsPage(vm: SettingsViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val app = LocalContext.current.applicationContext as MeruApp
    val state by vm.state.collectAsStateWithLifecycle()
    val habits by app.repository.watched.allHabits.collectAsStateWithLifecycle(initialValue = emptyList())
    val snackbar = LocalSnackbarHost.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<TagEntity?>(null) }
    var creating by remember { mutableStateOf(false) }

    val live = habits.filter { !it.deleted }
    fun habitsFor(tag: TagEntity): List<HabitEntity> = state.habitTagRefs.filter { it.tagId == tag.id }.mapNotNull { r -> live.firstOrNull { it.id == r.habitId } }
    fun taskCount(tag: TagEntity): Int = state.taskTagRefs.count { it.tagId == tag.id }
    fun linkedTo(tag: TagEntity): HabitEntity? = live.firstOrNull { it.linkedTagId == tag.id }

    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).padding(bottom = 32.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 10.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = ink, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.weight(1f))
            LiveButton()
        }
        Text(
            "Tags",
            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
            color = ink,
            modifier = Modifier.padding(horizontal = 20.dp).semantics { heading() },
        )
        Text(
            "One set, shared by habits and tasks. A linked tag turns finished tasks into progress.",
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
            color = ink2,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp),
        )

        if (state.tags.isNotEmpty()) {
            val shape = RoundedCornerShape(22.dp)
            Column(
                Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).fillMaxWidth().elevation(Elevation.E1, shape).clip(shape).background(MaterialTheme.colorScheme.surface),
            ) {
                state.tags.forEachIndexed { i, tag ->
                    if (i > 0) Hairline()
                    TagRow(tag, usageWords(habitsFor(tag).size, taskCount(tag)), linkedTo(tag)) { editing = tag }
                }
            }
        }
        // "+ New tag": a dashed outline, so it reads as a place to add rather than a row.
        val dash = Roles.ink3.copy(alpha = 0.6f)
        Row(
            Modifier
                .padding(start = 16.dp, end = 16.dp, top = 10.dp)
                .fillMaxWidth()
                .height(50.dp)
                .clip(RoundedCornerShape(16.dp))
                .drawBehind {
                    drawRoundRect(
                        color = dash,
                        cornerRadius = CornerRadius(16.dp.toPx()),
                        style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))),
                    )
                }
                .clickable(role = Role.Button) { creating = true }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("+ New tag", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold), color = ink2)
        }
    }

    val open = editing
    if (open != null || creating) {
        val tag = open
        TagSheet(
            tag = tag,
            usage = tag?.let { t ->
                val hs = habitsFor(t)
                (usageWords(hs.size, taskCount(t)) + if (hs.isNotEmpty()) " · " + hs.joinToString(", ") { it.title } else "").uppercase(Locale.getDefault())
            }.orEmpty(),
            linked = tag?.let { linkedTo(it) },
            consequence = tag?.let { t ->
                val hs = habitsFor(t)
                val n = taskCount(t)
                val parts = listOfNotNull(hs.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.title }, if (n > 0) (if (n == 1) "1 task" else "$n tasks") else null)
                if (parts.isEmpty()) "Nothing uses it yet." else "It comes off ${parts.joinToString(" and ")}. They stay exactly as they are; only the label goes."
            }.orEmpty(),
            onSave = { name, colorKey, icon ->
                scope.launch {
                    if (tag == null) {
                        vm.createOrGetTag(name, colorKey, icon)
                        snackbar.showNote("Added #$name")
                    } else {
                        var ok = true
                        if (name != tag.name) ok = vm.renameTag(tag.id, name)
                        if (colorKey != null && colorKey != tag.colorKey) vm.updateTagColor(tag.id, colorKey)
                        if (icon != tag.icon) vm.updateTagIcon(tag.id, icon)
                        snackbar.showNote(if (ok) "Saved #$name everywhere it is used" else "That name is already taken")
                    }
                }
                editing = null
                creating = false
            },
            onDelete = {
                val t = tag ?: return@TagSheet
                editing = null
                scope.launch {
                    val removed = vm.deleteTagForUndo(t.id) ?: return@launch
                    snackbar.offerUndo("Deleted #${t.name}") { vm.restoreTag(removed) }
                }
            },
            onDismiss = { editing = null; creating = false },
        )
    }
}

private fun usageWords(habits: Int, tasks: Int): String {
    val h = if (habits == 0) null else if (habits == 1) "1 habit" else "$habits habits"
    val t = if (tasks == 0) null else if (tasks == 1) "1 task" else "$tasks tasks"
    return listOfNotNull(h, t).joinToString(" · ").ifEmpty { "Not used yet" }
}

@Composable
private fun TagRow(tag: TagEntity, usage: String, linked: HabitEntity?, onOpen: () -> Unit) {
    val accent = TagAccentPalette.resolve(tag.colorKey, tag.id, tag.name, isDarkScheme)
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Edit", onClick = onOpen).heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            TagIconView(icon = tag.icon ?: "tag", color = accent.main, size = 18.dp)
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tag.name, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (linked != null) LinkBadge(linked.title)
            }
            Text(usage, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Roles.ink3, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun LinkBadge(habit: String) {
    Row(
        Modifier.height(20.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(TaskIcons.Link, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(10.dp))
        Text("+1 $habit", style = MeruMono.kicker.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Edit (or add) one tag: icon and name, colour, icon grid, link note, Delete with its consequence. */
@Composable
private fun TagSheet(
    tag: TagEntity?,
    usage: String,
    linked: HabitEntity?,
    consequence: String,
    onSave: (name: String, colorKey: String?, icon: String?) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val dark = isDarkScheme
    var name by remember(tag) { mutableStateOf(tag?.name.orEmpty()) }
    // An existing tag with no colour of its own keeps null until one is picked, so opening it isn't a change.
    var colorKey by remember(tag) { mutableStateOf(if (tag != null) tag.colorKey else TagAccentPalette.resolve(null, 0L, "", dark).key) }
    var icon by remember(tag) { mutableStateOf(tag?.icon ?: "tag") }
    var confirming by remember(tag) { mutableStateOf(false) }
    val accent = TagAccentPalette.resolve(colorKey, tag?.id ?: 0L, tag?.name ?: name, dark)
    val changed = tag == null || name.trim() != tag.name || colorKey != tag.colorKey || icon != (tag.icon ?: "tag")
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant

    MeruSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp).navigationBarsPadding().padding(bottom = 22.dp)) {
            if (!confirming) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                        TagIconView(icon = icon, color = accent.main, size = 22.dp)
                    }
                    val fieldShape = RoundedCornerShape(16.dp)
                    Row(
                        Modifier.weight(1f).height(48.dp).elevation(Elevation.E1, fieldShape).clip(fieldShape).background(MaterialTheme.colorScheme.surface).padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("#", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold), color = Roles.ink3)
                        BasicTextField(
                            value = name,
                            onValueChange = { name = it.take(32) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = ink),
                            cursorBrush = SolidColor(ink),
                            modifier = Modifier.weight(1f).semantics { contentDescription = "Tag name" },
                            decorationBox = { inner ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (name.isEmpty()) Text("Name it", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold), color = Roles.ink3)
                                    inner()
                                }
                            },
                        )
                    }
                }
                if (usage.isNotEmpty()) {
                    Text(usage, style = MeruMono.kicker.copy(fontSize = 11.5.sp), color = ink2, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
                }

                SheetLabel("COLOUR")
                // Eight equal cells, so the row fits the narrowest phone.
                Row(Modifier.fillMaxWidth()) {
                    TagAccentPalette.keys.forEach { key ->
                        val c = TagAccentPalette.resolve(key, 0L, "", dark).main
                        val on = key == accent.key
                        Box(
                            Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(CircleShape)
                                .selectable(selected = on, role = Role.RadioButton) { colorKey = key }
                                .semantics { contentDescription = key.replaceFirstChar { it.uppercase() } },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.size(34.dp).clip(CircleShape)
                                    .then(if (on) Modifier.border(2.dp, c, CircleShape).padding(4.dp) else Modifier)
                                    .clip(CircleShape)
                                    .background(c),
                            )
                        }
                    }
                }

                SheetLabel("ICON")
                val options = TagIconPalette.options
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    options.chunked(9).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            row.forEach { opt ->
                                val on = opt.key == icon
                                val shape = RoundedCornerShape(11.dp)
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(36.dp)
                                        .then(if (on) Modifier else Modifier.elevation(Elevation.E1, shape))
                                        .clip(shape)
                                        .background(if (on) ink else MaterialTheme.colorScheme.surface)
                                        .selectable(selected = on, role = Role.RadioButton) { icon = opt.key }
                                        .semantics { contentDescription = opt.label },
                                    contentAlignment = Alignment.Center,
                                ) { Icon(opt.icon, null, tint = if (on) MaterialTheme.colorScheme.background else ink, modifier = Modifier.size(17.dp)) }
                            }
                            repeat(9 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }

                if (linked != null) {
                    Row(
                        Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(TaskIcons.Link, null, tint = ink, modifier = Modifier.size(16.dp).padding(top = 1.dp))
                        Text(
                            "Linked to ${linked.title}. Finishing a task with this tag adds +1 there. Change the link from the habit.",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                            color = ink2,
                        )
                    }
                }

                Row(Modifier.padding(top = 18.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (tag != null) {
                        val shape = RoundedCornerShape(18.dp)
                        Box(
                            Modifier.height(54.dp).elevation(Elevation.E1, shape).clip(shape).background(MaterialTheme.colorScheme.surface)
                                .clickable(role = Role.Button) { confirming = true }.padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) { Text("Delete", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.error) }
                    }
                    PrimaryButton(
                        text = when {
                            tag == null -> "Add tag"
                            changed -> "Save changes"
                            else -> "Done"
                        },
                        enabled = name.isNotBlank(),
                        onClick = { if (changed) onSave(name.trim(), colorKey, icon) else onDismiss() },
                        modifier = Modifier.weight(1f).height(54.dp),
                    )
                }
            } else {
                Text(
                    "Delete #${tag?.name}?",
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp),
                    color = ink,
                    modifier = Modifier.padding(top = 18.dp),
                )
                Text(consequence, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 21.sp), color = ink2, modifier = Modifier.padding(top = 8.dp))
                if (linked != null) {
                    Text("${linked.title} stops counting finished tasks. Its history stays.", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 21.sp), color = ink2, modifier = Modifier.padding(top = 8.dp))
                }
                Row(Modifier.padding(top = 20.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val shape = RoundedCornerShape(18.dp)
                    Box(
                        Modifier.weight(1f).height(54.dp).elevation(Elevation.E1, shape).clip(shape).background(MaterialTheme.colorScheme.surface).clickable(role = Role.Button) { confirming = false },
                        contentAlignment = Alignment.Center,
                    ) { Text("Keep it", style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold), color = ink) }
                    Box(
                        Modifier.weight(1f).height(54.dp).clip(shape).background(InkSaffron.Danger).clickable(role = Role.Button, onClick = onDelete),
                        contentAlignment = Alignment.Center,
                    ) { Text("Delete tag", style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold), color = Color.White) }
                }
            }
        }
    }
}

@Composable
private fun SheetLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 18.dp, bottom = 8.dp),
    )
}
