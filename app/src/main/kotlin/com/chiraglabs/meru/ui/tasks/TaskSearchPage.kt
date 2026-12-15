package com.chiraglabs.meru.ui.tasks

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import com.chiraglabs.meru.ui.theme.rememberReduceMotion
import kotlinx.coroutines.launch

/**
 * Search (Search board): a full page over Tasks with the field focused, All /
 * Open / Done, recent searches, MATCHES and ALSO CONTAINS with the match marked,
 * and "Add … as a task" when nothing matches.
 */
@Composable
fun TaskSearchSheet(
    state: TasksUiState,
    is24: Boolean,
    onOpenTask: (Long) -> Unit,
    onAddTask: (String) -> Unit,
    /** A Logbook match opens the Logbook, searching for it. */
    onOpenLogbook: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("task_search", Context.MODE_PRIVATE) }
    var recent by remember { mutableStateOf(prefs.getString("recent", "").orEmpty().split('\n').filter { it.isNotBlank() }) }
    var q by rememberSaveable { mutableStateOf("") }
    var show by rememberSaveable { mutableStateOf(TaskSearch.Show.ALL) }
    val scope = rememberCoroutineScope()
    val reduce = rememberReduceMotion()
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, if (reduce) MotionTokens.reduced() else MotionTokens.enterTween()) }

    fun keep(query: String) {
        recent = TaskSearch.remember(recent, query)
        prefs.edit().putString("recent", recent.joinToString("\n")).apply()
    }

    fun close() {
        scope.launch {
            shown.animateTo(0f, if (reduce) MotionTokens.reduced() else MotionTokens.exitTween())
            onDismiss()
        }
    }

    val logbook = remember(state.logbook) {
        state.logbook.map { TaskSearch.Done(it.taskId, it.title, it.detail, it.completedAt) }
    }
    val hits = remember(q, show, state.rows, logbook, state.today) { TaskSearch.search(q, show, state.rows, logbook, state.today, is24) }

    Dialog(
        onDismissRequest = { close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val view = LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        val dark = isDarkScheme
        SideEffect {
            window?.setDimAmount(0f)
            window?.setWindowAnimations(0)
            window?.let {
                androidx.core.view.WindowCompat.getInsetsController(it, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
        Column(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = shown.value
                    translationY = (1f - shown.value) * 24.dp.toPx()
                }
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding()
                .imePadding(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SearchField(q, { q = it }, onSearch = { keep(q) }, modifier = Modifier.weight(1f))
                Text(
                    "Cancel",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold),
                    modifier = Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { close() }
                        .padding(horizontal = 6.dp, vertical = 12.dp),
                )
            }
            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TaskSearch.Show.entries.forEach { s ->
                    val on = s == show
                    Box(
                        Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                            .selectable(selected = on, role = Role.RadioButton) { show = s }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            s.label,
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold),
                            color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            val needle = q.trim()
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (needle.isEmpty() && recent.isNotEmpty()) {
                    item(key = "recent") { Recent(recent) { q = it } }
                }
                TaskSearch.groups(q, hits).forEach { (label, items) ->
                    item(key = label) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp),
                        )
                        val shape = RoundedCornerShape(18.dp)
                        Column(
                            Modifier
                                .padding(horizontal = 16.dp)
                                .fillMaxWidth()
                                .elevation(Elevation.E1, shape)
                                .clip(shape)
                                .background(MaterialTheme.colorScheme.surface),
                        ) {
                            items.forEachIndexed { i, hit ->
                                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.surfaceContainerLow))
                                HitRow(hit) {
                                    keep(q)
                                    if (hit.taskId != null) onOpenTask(hit.taskId) else onOpenLogbook(hit.title.let { it.before + it.match + it.after })
                                }
                            }
                        }
                    }
                }
                if (needle.isNotEmpty() && hits.isEmpty()) {
                    item(key = "none") { NoResults(needle) { keep(needle); onAddTask(needle) } }
                }
            }
        }
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, onSearch: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(
        modifier
            .height(48.dp)
            .elevation(Elevation.E2, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(TaskIcons.Search, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
        val style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text("Search tasks, notes, checklists", style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = value,
                onValueChange = { onChange(it.take(60)) },
                singleLine = true,
                textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Search tasks" },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Recent(recent: List<String>, onPick: (String) -> Unit) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp)) {
        Text(
            "RECENT",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            recent.forEach { r ->
                val shape = RoundedCornerShape(18.dp)
                Box(
                    Modifier
                        .height(36.dp)
                        .elevation(Elevation.E1, shape)
                        .clip(shape)
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable(role = Role.Button) { onPick(r) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(r, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold))
                }
            }
        }
    }
}

@Composable
private fun HitRow(hit: TaskSearch.Hit, onClick: () -> Unit) {
    val wash = if (isDarkScheme) InkSaffron.SaffronWashDark else InkSaffron.SaffronWash
    val ink = MaterialTheme.colorScheme.onSurface
    fun marked(m: TaskSearch.Marked, quote: Boolean) = buildAnnotatedString {
        if (quote) append("“")
        append(m.before)
        withStyle(SpanStyle(background = wash, color = ink)) { append(m.match) }
        append(m.after)
        if (quote) append("”")
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = if (hit.taskId != null) "Edit" else "Open in the Logbook", onClick = onClick)
            .padding(start = 4.dp, end = 14.dp, top = 8.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            val shape = RoundedCornerShape(6.dp)
            if (hit.done) {
                Box(Modifier.size(22.dp).clip(shape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    Icon(TaskIcons.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(13.dp))
                }
            } else {
                Box(Modifier.size(22.dp).border(2.dp, Roles.ink3, shape))
            }
        }
        Column(Modifier.weight(1f).padding(top = 10.dp)) {
            Text(marked(hit.title, false), style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold))
            hit.note?.let {
                Text(
                    marked(it, true),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Text(
                hit.meta,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold),
                color = if (hit.overdue) (if (isDarkScheme) InkSaffron.DangerDark else InkSaffron.Danger) else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun NoResults(query: String, onAdd: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Nothing matches “$query”", style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.ExtraBold), textAlign = TextAlign.Center)
        Text(
            "Search looks in titles, notes, checklist items and the logbook.",
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
        Box(
            Modifier
                .padding(top = 14.dp)
                .height(44.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(MaterialTheme.colorScheme.primary)
                .clickable(role = Role.Button, onClick = onAdd)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "Add “$query” as a task",
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold),
                color = MaterialTheme.colorScheme.onPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
