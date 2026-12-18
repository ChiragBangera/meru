package com.chiraglabs.meru.ui.today

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.data.*
import com.chiraglabs.meru.ui.components.LiveButton
import com.chiraglabs.meru.ui.components.MeruSegmented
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
import java.time.temporal.ChronoUnit

private data class ReportData(
    val events: List<DayLogEntity>, val habits: List<HabitEntity>, val checks: Set<Long>,
)

@Composable
internal fun LogReportsScreen(
    repo: Repository, initialKey: String?, onBack: () -> Unit, onOpenHabit: (Long) -> Unit, onCreated: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val source = remember(repo) {
        combine(repo.dayLog, repo.allHabits, repo.effortSessions) { logs, habits, sessions ->
            ReportData(reportEvents(logs, habits, sessions).sortedByDescending { it.at },
                habits.filterNot { it.deleted }, sessions.mapTo(mutableSetOf()) { it.id })
        }.flowOn(Dispatchers.Default)
    }
    val data by source.collectAsStateWithLifecycle(initialValue = null)
    val colors = MaterialTheme.colorScheme
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val is24 = rememberIs24Hour()
    var selected by rememberSaveable { mutableStateOf(initialKey) }
    var span by rememberSaveable { mutableIntStateOf(30) }
    var expanded by remember { mutableStateOf(false) }
    var converting by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Log reports", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            LiveButton()
        }
        val state = data ?: return@Column
        val topics = remember(state) { state.events.map { it.topic }.distinct() }
        if (topics.isEmpty()) {
            Text("Log a meal, drink, snack, bedtime or wake-up time to see your first report.",
                Modifier.padding(24.dp), style = MaterialTheme.typography.bodyLarge)
            return@Column
        }
        val topic = topics.find { it.key == selected } ?: topics.first()
        LaunchedEffect(topic) { selected = topic.key }
        val report = remember(state, topic, span, today, zone) { logReport(state.events, topic, today, span, zone) }
        val existing = state.habits.filter { topic.matches(it) }
        val dates = remember { DateTimeFormatter.ofPattern("EEE, d MMM yyyy") }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Row(Modifier.clickable(role = Role.Button, onClickLabel = "Choose activity") { expanded = true }
                    .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(topic.title, style = MaterialTheme.typography.headlineMedium)
                    Icon(Icons.Rounded.KeyboardArrowDown, "Choose activity")
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    topics.forEach { item ->
                        DropdownMenuItem(text = { Text(item.title) }, onClick = { selected = item.key; expanded = false })
                    }
                }
            }
            when {
                existing.isEmpty() -> FilledTonalButton(onClick = { converting = topic.key }) { Text("Convert to habit") }
                existing.size == 1 -> TextButton(onClick = { onOpenHabit(existing.single().id) }) {
                    Text(if (existing.single().pausedAt == null) "View habit" else "Paused habit")
                }
                else -> Text("${existing.size} habits", style = MaterialTheme.typography.labelMedium)
            }
        }
        MeruSegmented(listOf(7, 30, 90, 0), span, { span = it },
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            labelProvider = { if (it == 0) "All time" else "$it days" })
        key(topic, span) {
            LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 36.dp)) {
                if (report.points.isEmpty()) {
                    item {
                        Text("No entries in this period.", Modifier.padding(top = 20.dp))
                        TextButton(onClick = { span = 0 }) { Text("See all time") }
                    }
                } else {
                    item { TimeChart(report, is24) }
                    item { Weekdays(report) }
                    if (report.food.isNotEmpty()) item { FoodBars(report.food.take(5)) }
                    item { Heading("History") }
                    items(report.points.asReversed(), key = { it.entry.id }) { point ->
                        val e = point.entry
                        val status = if (e.sessionId in state.checks) "Checked off" else "Logged only"
                        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(point.date.format(dates), style = MaterialTheme.typography.titleSmall)
                                Text(listOf(status, e.what).filter { it.isNotBlank() }.joinToString(" · "),
                                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            }
                            Text(clockWords(point.minute, is24), style = MaterialTheme.typography.labelLarge)
                        }
                        HorizontalDivider(color = colors.outlineVariant.copy(alpha = .55f))
                    }
                }
            }
        }
        if (converting == topic.key && existing.isEmpty()) {
            val choices = state.events.filter { it.topic == topic && it.sessionId !in state.checks &&
                Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() == today }
            ConvertDialog(topic, choices, is24, zone, onDismiss = { converting = null }) { row ->
                repo.convertLog(topic, row)
                converting = null
                val status = if (row == null) "Today is open." else "Today is checked off."
                android.widget.Toast.makeText(context, "Created daily ${topic.title}. $status History kept.", android.widget.Toast.LENGTH_LONG).show()
                onCreated()
            }
        }
    }
}

@Composable
private fun ConvertDialog(
    topic: LogTopic, choices: List<DayLogEntity>, is24: Boolean, zone: ZoneId,
    onDismiss: () -> Unit, onCreate: suspend (DayLogEntity?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<DayLogEntity?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Create a daily ${topic.title} habit?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Tracking starts today. Your earlier entries stay in this report and won’t count as missed days or check-offs.")
                if (choices.isNotEmpty()) {
                    Heading("Today")
                    (listOf(null) + choices).forEach { row ->
                        val time = row?.let { Instant.ofEpochMilli(it.at).atZone(zone) }
                        val title = if (time == null) "Leave today open" else
                            "Check off at " + clockWords(time.hour * 60 + time.minute, is24) +
                                row.what.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(selected == row, enabled = !busy, role = Role.RadioButton, onClick = { selected = row }),
                            verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected == row, onClick = null)
                            Text(title, Modifier.padding(start = 12.dp))
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try { onCreate(selected) }
                    catch (e: IllegalArgumentException) { error = e.message; busy = false; selected = null }
                }
            }) { Text("Create habit") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Heading(title: String) {
    Text(title.uppercase(), Modifier.padding(top = 22.dp, bottom = 10.dp),
        style = MeruMono.kicker, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun TimeChart(report: LogReport, is24: Boolean) {
    val t = report.times ?: return
    val colors = MaterialTheme.colorScheme
    val count = report.points.size
    val dayCount = report.days
    val dates = remember { DateTimeFormatter.ofPattern("d MMM") }
    val length = ChronoUnit.DAYS.between(report.start, report.end)
    val label = if (count == 1) "Time logged" else "Median time"
    val summary = if (count == 1) "1 entry" else "$count entries on $dayCount " + if (dayCount == 1) "day" else "days"
    val range = if (t.lo == t.hi) null else clockRange(t.lo, t.hi, is24)
    val earliest = t.lo
    val latest = t.hi + if (t.hi < t.lo) 1440 else 0
    val top = earliest / 60 * 60 - 30
    val bottom = (latest / 60 + 1) * 60 + 30
    val accent = colors.secondary
    Column(Modifier.fillMaxWidth().background(colors.surfaceContainerLow, RoundedCornerShape(22.dp)).padding(16.dp)) {
        Text(label.uppercase(), style = MeruMono.kicker, color = colors.onSurfaceVariant)
        Text(clockWords(t.median, is24), style = MaterialTheme.typography.headlineLarge, color = accent)
        Text(summary + (range?.let { "  ·  $it" } ?: ""), style = MaterialTheme.typography.bodySmall)
        if (count < 2) return@Column
        Spacer(Modifier.height(16.dp))
        Row(Modifier.height(146.dp)) {
            Column(Modifier.fillMaxHeight().padding(end = 10.dp), verticalArrangement = Arrangement.SpaceBetween) {
                listOf(top, (top + bottom) / 2, bottom).forEach {
                    Text(clockWords(it, is24), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
            Canvas(Modifier.weight(1f).fillMaxHeight().padding(vertical = 8.dp, horizontal = 4.dp)
                .semantics { contentDescription = "Time by date, one dot per entry. Exact times are in History." }) {
                fun y(minute: Int): Float {
                    val m = if (minute < earliest) minute + 1440 else minute
                    return (m - top).toFloat() / (bottom - top) * size.height
                }
                for (i in 0..2) {
                    val y = size.height * i / 2
                    drawLine(colors.outlineVariant, Offset(0f,y), Offset(size.width,y), 1.dp.toPx())
                }
                val mid = y(t.median)
                drawLine(accent.copy(alpha = .7f), Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),4.dp.toPx())))
                report.points.forEach {
                    val x = if (length == 0L) size.width else size.width * ChronoUnit.DAYS.between(report.start, it.date) / length
                    drawCircle(accent, (if (count > 60) 2.5.dp else 4.dp).toPx(), Offset(x, y(it.minute)))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Spacer(Modifier.width(56.dp))
            Text(if (length == 0L) "" else report.start.format(dates), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
            Text("Today", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun Weekdays(report: LogReport) {
    val colors = MaterialTheme.colorScheme
    Heading("Days logged by weekday")
    val max = report.weekdays.max().coerceAtLeast(1)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        report.weekdays.forEachIndexed { i, n ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(n.toString(), style = MaterialTheme.typography.labelMedium)
                Box(Modifier.padding(vertical = 6.dp).height(56.dp).fillMaxWidth()
                    .background(colors.surfaceVariant, RoundedCornerShape(6.dp)), contentAlignment = Alignment.BottomCenter) {
                    if (n > 0) Box(Modifier.fillMaxWidth().fillMaxHeight(n.toFloat() / max)
                        .background(if (n == max) colors.secondary else colors.primary, RoundedCornerShape(6.dp)))
                }
                Text(listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")[i], style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun FoodBars(food: List<Pair<String, Int>>) {
    Heading("Most logged")
    food.forEach { (name, count) ->
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name.replaceFirstChar { it.uppercase() }, Modifier.weight(.4f), style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(progress = { count.toFloat() / food.first().second },
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.weight(.6f).height(6.dp), gapSize = 0.dp, drawStopIndicator = {})
            Text(count.toString(), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}
