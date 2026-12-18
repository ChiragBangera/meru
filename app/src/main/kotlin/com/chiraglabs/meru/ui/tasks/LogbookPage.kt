package com.chiraglabs.meru.ui.tasks

import com.chiraglabs.meru.ui.components.LiveButton
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.chiraglabs.meru.data.RemovedTasks
import com.chiraglabs.meru.ui.components.Hairline
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.MeruSnackbarHost
import com.chiraglabs.meru.ui.components.offerUndo
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme
import com.chiraglabs.meru.ui.theme.rememberReduceMotion
import com.chiraglabs.meru.ui.theme.settled
import com.chiraglabs.meru.ui.theme.settledColor
import kotlinx.coroutines.launch

/**
 * Logbook (Logbook board): a full page over Tasks. Every completion, grouped by
 * the day it was finished, searchable; the menu tidies finished tasks off the
 * list with Undo, the Logbook keeps their lines.
 */
@Composable
fun LogbookPage(
    state: TasksUiState,
    is24: Boolean,
    keepDays: Int,
    initialQuery: String = "",
    onTidy: (olderThanDays: Int?, onRemoved: (RemovedTasks) -> Unit) -> Unit,
    onRestore: (RemovedTasks) -> Unit,
    onDismiss: () -> Unit,
) {
    var q by rememberSaveable { mutableStateOf(initialQuery) }
    var menu by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val reduce = rememberReduceMotion()
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, if (reduce) MotionTokens.reduced() else MotionTokens.enterTween()) }

    fun close() {
        scope.launch {
            shown.animateTo(0f, if (reduce) MotionTokens.reduced() else MotionTokens.exitTween())
            onDismiss()
        }
    }

    val days = remember(state.logbook, state.today, is24, q) { Logbook.days(state.logbook, state.today, is24, q) }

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
        Box(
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
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                item(key = "top") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconTap(TaskIcons.Back, "Back", 22) { close() }
                        Spacer(Modifier.weight(1f))
                        LiveButton()
                        IconTap(TaskIcons.More, "Logbook actions", 20) { menu = true }
                    }
                }
                item(key = "head") {
                    Column(Modifier.padding(horizontal = 20.dp)) {
                        Text(
                            "Logbook",
                            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
                            modifier = Modifier.semantics { heading() },
                        )
                        val ink = MaterialTheme.colorScheme.onSurface
                        Text(
                            buildAnnotatedString {
                                append(Logbook.LEAD + " ")
                                withStyle(SpanStyle(fontFamily = MeruMono.kicker.fontFamily, fontWeight = FontWeight.Bold, color = ink)) {
                                    append(state.allCompletedCount.toString())
                                }
                                append(" so far.")
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                item(key = "search") { FindField(q) { q = it } }
                days.forEach { day ->
                    item(key = "day_${day.label}") {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 8.dp).semantics(mergeDescendants = true) { heading() },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                day.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp),
                                modifier = Modifier.weight(1f),
                            )
                            Text(day.count, style = MeruMono.kicker.copy(fontSize = 11.sp, letterSpacing = 0.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val shape = RoundedCornerShape(20.dp)
                        Column(
                            Modifier
                                .padding(horizontal = 16.dp)
                                .fillMaxWidth()
                                .clip(shape)
                                .background(settledColor)
                                .settled(shape),
                        ) {
                            day.rows.forEachIndexed { i, row ->
                                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh))
                                EntryRow(row)
                            }
                        }
                    }
                }
                if (days.isEmpty()) {
                    item(key = "empty") {
                        val searching = q.isNotBlank()
                        Column(Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                if (searching) "Nothing matches “${q.trim()}”" else "Nothing finished yet.",
                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold),
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                if (searching) "Try another word. Search covers titles and checklist items." else "Tick a task and it lands here.",
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
            MeruSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp))
        }

        if (menu) {
            TidySheet(
                finished = state.finishedCount,
                finishedOld = state.finishedOldCount,
                keepDays = keepDays,
                onTidy = { days ->
                    menu = false
                    onTidy(days) { removed ->
                        if (removed.size > 0) snackbar.offerUndo(Logbook.removedWords(removed.size)) { onRestore(removed) }
                    }
                },
                onDismiss = { menu = false },
            )
        }
    }
}

@Composable
private fun IconTap(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, size: Int, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(size.dp))
    }
}

/** "Search what you've finished": white, e1, 46 dp. */
@Composable
private fun FindField(value: String, onChange: (String) -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 14.dp)
            .fillMaxWidth()
            .height(46.dp)
            .elevation(Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(TaskIcons.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        val style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text("Search what you've finished", style = style, color = Roles.ink3, maxLines = 1)
            BasicTextField(
                value = value,
                onValueChange = { onChange(it.take(60)) },
                singleLine = true,
                textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search the Logbook" },
            )
        }
    }
}

/** Ink square tick, title, detail line, time. */
@Composable
private fun EntryRow(row: LogbookRow) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.padding(top = 2.dp).size(22.dp).clip(RoundedCornerShape(7.dp)).background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(TaskIcons.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(13.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(row.title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold))
            row.detail?.let {
                Text(it, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(
            row.time,
            style = MeruMono.kicker.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}

/** Tidy the task list: Older than 30 days, All finished tasks; the keeping line. */
@Composable
private fun TidySheet(finished: Int, finishedOld: Int, keepDays: Int, onTidy: (Int?) -> Unit, onDismiss: () -> Unit) {
    MeruSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp).navigationBarsPadding()) {
            Text(
                "Tidy the task list",
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 19.sp, fontWeight = FontWeight.ExtraBold),
                modifier = Modifier.semantics { heading() },
            )
            Text(
                "Removes finished tasks from Tasks. Every completion stays here in the Logbook.",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 14.dp),
            )
            Panel {
                TidyRow("Older than ${Logbook.TIDY_DAYS} days", Logbook.finishedWords(finishedOld), finishedOld > 0) { onTidy(Logbook.TIDY_DAYS) }
                Hairline()
                TidyRow("All finished tasks", Logbook.finishedWords(finished), finished > 0) { onTidy(null) }
            }
            Text(
                "How long the Logbook itself keeps entries is in Settings › Logbook history (now: ${Logbook.keepWords(keepDays)}).",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 12.dp),
            )
        }
    }
}

@Composable
private fun TidyRow(title: String, note: String, enabled: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(14.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold),
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            note,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
