package com.chiraglabs.meru.ui.today

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.data.*
import com.chiraglabs.meru.ui.components.LiveButton
import com.chiraglabs.meru.ui.components.TimeOfDayDialog
import com.chiraglabs.meru.ui.components.digitsMono
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.theme.MeruMono
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class LogRow(
    val key: String, val at: Long, val title: String, val detail: String,
    val checked: Boolean = false, val editable: Boolean = false, val timeKnown: Boolean = true,
    /** The day its check-off is kept on, when it has one. */
    val day: Long? = null,
)

/** A meal and the check it created are one row. An unticked meal remains in the log. */
internal fun logRows(
    entries: List<DayLogEntity>, notes: List<NoteEntity>, sessions: List<EffortSessionEntity>,
    tasks: List<TaskCompletionEntity>, counts: List<CountEventEntity>, habits: List<HabitEntity>,
): List<LogRow> = buildList {
    val checks = sessions.associateBy { it.id }
    val linked = entries.mapNotNull { it.sessionId }.toSet()
    val titles = habits.associateBy { it.id }
    entries.forEach { e ->
        val h = checks[e.sessionId]
        val name = when (DayLogKind.entries[e.kind]) {
            DayLogKind.SLEEP -> "Went to sleep"
            DayLogKind.WAKE -> "Woke up"
            DayLogKind.MEAL -> e.label.ifBlank { "Meal" }.replaceFirstChar { it.uppercase() }
            DayLogKind.SNACK -> "Snack"
            DayLogKind.DRINK -> "Drink"
        }
        val status = if (h != null) "${h.habitTitle} checked off" else "Logged only"
        add(LogRow("d${e.id}", e.at, name, listOf(e.what, status).filter { it.isNotBlank() }.joinToString(" · "), h != null, true, day = h?.day))
    }
    notes.forEach { add(LogRow("n${it.id}", it.createdAt, "Note", it.text)) }
    tasks.forEach { add(LogRow("t${it.id}", it.completedAt, it.titleSnapshot, "Task completed", checked = true)) }
    sessions.filterNot { it.id in linked }.forEach { s ->
        val check = s.source == EffortSource.CHECKIN.ordinal
        if (!check && s.minutes == 0.0) return@forEach // Counts have their own records.
        val trusted = !s.loggedLater && Schedule.timeKnown(s.startedAt, s.day)
        val step = s.note.startsWith("Step: ")
        val detail = when {
            step -> s.note
            check -> "Habit checked off"
            else -> "${Schedule.formatAmount(s.minutes)} min"
        }
        add(LogRow("s${s.id}", if (trusted) s.startedAt else s.day, s.habitTitle, detail,
            check, check && !step && trusted, trusted, s.day))
    }
    counts.filter { it.amount != 0.0 }.forEach { c ->
        val h = titles[c.habitId] ?: return@forEach
        val timed = Schedule.startOfDayMillis(c.createdAt) == c.day
        val value = (if (c.amount > 0) "+" else "") + Schedule.formatAmount(c.amount)
        add(LogRow("c${c.id}", if (timed) c.createdAt else c.day, h.title, "$value ${h.unitLabel ?: h.unit}".trim(), timeKnown = timed))
    }
}.sortedByDescending { it.at }

/** [minutes] of the clock for something at [at], on its own date, or on the day it is kept for ([day]) and the night after it. */
internal fun retimed(at: Long, day: Long?, minutes: Int, now: Long, zone: ZoneId): Long {
    val was = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val kept = day?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
    fun on(date: LocalDate) = date.atTime(minutes / 60, minutes % 60).atZone(zone).toInstant().toEpochMilli()
    if (kept == null) return on(was)
    if (minutes >= com.chiraglabs.meru.data.DAY_STARTS_MINUTE) return on(kept)
    // A small hour is that day's own morning or the night after it: the one nearer to the time it had.
    return listOf(on(kept), on(kept.plusDays(1))).filter { it <= now }.minByOrNull { kotlin.math.abs(it - at) } ?: on(was)
}

@Composable
internal fun DayLogScreen(repo: Repository, onReports: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val is24 = rememberIs24Hour()
    val zone = ZoneId.systemDefault()
    val history = remember(repo) {
        val counts = combine(repo.countEvents, repo.allHabits) { c, h -> c to h }
        combine(repo.dayLog, repo.notes, repo.effortSessions, repo.taskCompletions, counts) { entries, notes, sessions, tasks, ch ->
            logRows(entries, notes, sessions, tasks, ch.first, ch.second)
        }.flowOn(Dispatchers.Default)
    }
    val rows by history.collectAsStateWithLifecycle(initialValue = null)
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme
    val groups = remember(rows, zone) { rows.orEmpty().groupBy { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() } }
    val today = LocalDate.now(zone)
    val dates = remember { DateTimeFormatter.ofPattern("EEE, d MMM yyyy") }

    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 10.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Day log", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = onReports) { Text("Reports") }
            LiveButton()
        }
        if (rows == null) return@Column
        if (groups.isEmpty()) {
            Column(Modifier.padding(24.dp)) {
                Text("Nothing logged yet", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                Text("Tap the mic to tell Meru about a meal or save a note. Your check-offs and finished tasks will appear here too.",
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp)) {
            groups.forEach { (date, items) ->
                item(key = date.toString()) {
                    val day = when (date) {
                        today -> "Today · "
                        today.minusDays(1) -> "Yesterday · "
                        else -> ""
                    }
                    Text((day + date.format(dates)).uppercase(), Modifier.padding(top = 22.dp, bottom = 8.dp),
                        color = colors.onSurfaceVariant, style = MeruMono.kicker)
                }
                items(items, key = { it.key }) { row ->
                    val local = Instant.ofEpochMilli(row.at).atZone(zone)
                    val time = if (row.timeKnown) clockWords(local.hour * 60 + local.minute, is24) else "Later"
                    Row(
                        Modifier.fillMaxWidth().then(if (row.editable) Modifier.clickable(role = Role.Button,
                            onClickLabel = "Edit time for ${row.title}") { editing = row.key } else Modifier)
                            .heightIn(min = 68.dp).padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(digitsMono(time), Modifier.width(if (is24) 64.dp else 84.dp), style = MaterialTheme.typography.labelLarge)
                        Box(Modifier.size(22.dp).background(if (row.checked) colors.primary else colors.surfaceVariant, CircleShape),
                            contentAlignment = Alignment.Center) {
                            if (row.checked) Icon(Icons.Rounded.Check, null, Modifier.size(15.dp), colors.onPrimary)
                            else Box(Modifier.size(6.dp).background(colors.onSurfaceVariant, CircleShape))
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(row.title, style = MaterialTheme.typography.titleSmall)
                            Text(row.detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                        if (row.editable) Icon(Icons.Rounded.Edit, "Edit time", Modifier.size(17.dp), colors.onSurfaceVariant)
                    }
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = .5f))
                }
            }
        }
    }
    rows?.firstOrNull { it.key == editing && it.editable }?.let { row ->
        val local = Instant.ofEpochMilli(row.at).atZone(zone)
        TimeOfDayDialog("${row.title} time", local.hour * 60 + local.minute, onConfirm = { minutes ->
            val at = retimed(row.at, row.day, minutes, System.currentTimeMillis(), zone)
            val id = row.key.drop(1).toLong()
            scope.launch {
                try {
                    if (row.key.startsWith("s")) repo.retimeCheck(id, at) else repo.retimeDayLog(id, at)
                    editing = null
                } catch (problem: IllegalArgumentException) {
                    Toast.makeText(context, problem.message, Toast.LENGTH_LONG).show()
                }
            }
        }, onDismiss = { editing = null })
    }
}
