package com.chiraglabs.meru.ui.calendar

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.calendar.CalendarEditor
import com.chiraglabs.meru.calendar.EventNow
import com.chiraglabs.meru.calendar.GoogleCalendar
import com.chiraglabs.meru.calendar.Hold
import com.chiraglabs.meru.data.Lead
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.ui.components.AppPanel
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.PrimaryButton
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A Google event: what it is, and Edit when Meru may change it, or why Google Calendar is the
 * place to. Without [onEdit] it is only to look at. [onGone] runs if it's deleted or moved while this is open.
 */
@Composable
fun EventSheet(
    event: CalEvent, overlaps: List<Pair<String, String>>, today: LocalDate, is24: Boolean, google: GoogleCalendar, editor: CalendarEditor,
    onEdit: ((EventNow) -> Unit)?, onGone: () -> Unit, onNoApp: () -> Unit, onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    var now by remember(event.key) { mutableStateOf<EventNow?>(null) }
    LaunchedEffect(event.key) {
        google.changes.onStart { emit(Unit) }.collect {
            val (there, read) = withContext(Dispatchers.IO) { google.stillThere(event) to editor.open(event) }
            if (there && read != null) now = read else onGone()
        }
    }
    val openIt = { if (context.openInCalendar(event)) onDismiss() else onNoApp() }
    MeruSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                EventMark(event.source.color, 14.dp)
                Spacer(Modifier.width(8.dp))
                Text(event.source.name, style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                event.title, style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold),
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 14.dp).semantics { heading() },
            )
            AppPanel(Modifier.padding(horizontal = 4.dp)) {
                Detail("When", listOf(event.whenWords(today, is24, zone) to repeatWords(event.rule, event.firstDate(zone)).orEmpty()), first = true)
                if (event.place.isNotBlank()) Detail("Where", listOf(event.place to ""))
                now?.alerts?.takeIf { it.isNotEmpty() }?.let { Detail("Reminder", it.map { a -> alertWords(a, event.begin, event.allDay, is24, zone) }) }
                if (overlaps.isNotEmpty()) Detail("Overlaps", overlaps)
                Detail("Calendar", listOf(event.source.name to listOfNotNull(event.source.account.takeIf { it != event.source.name }, "follows a link".takeIf { event.source.followed }).joinToString(" · ")))
            }
            Column(Modifier.padding(horizontal = 20.dp)) {
                val read = now
                MeruReminder(event, read, is24)
                read?.let { holdWords(it.hold, it.guests) }?.let { Note(it.first, it.second) }
                Spacer(Modifier.height(16.dp))
                if (read?.hold == Hold.NONE && onEdit != null) {
                    PrimaryButton("Edit", { onEdit(read) })
                    Spacer(Modifier.height(8.dp))
                    LineButton("Open in Google Calendar", Icons.AutoMirrored.Rounded.OpenInNew, openIt)
                } else PrimaryButton("Open in Google Calendar", openIt, icon = Icons.AutoMirrored.Rounded.OpenInNew)
                Spacer(Modifier.height(8.dp))
                QuietButton("Close", onDismiss)
            }
        }
    }
}

/** "Remind me" for an event Meru can see but not change: Meru rings, and Google's calendar stays as it is. */
@Composable
private fun MeruReminder(event: CalEvent, read: EventNow?, is24: Boolean) {
    val app = LocalContext.current.applicationContext as MeruApp
    val all by app.eventReminders.state.collectAsStateWithLifecycle()
    val mine = remember(all, event) { app.eventReminders.of(event) }
    val now = System.currentTimeMillis()
    if (!meruRings(event, read, mine != null, now)) return
    val scope = rememberCoroutineScope()
    val usual = rememberUsualReminder()
    val (allowed, allow) = rememberMayRing()
    var picking by remember { mutableStateOf(false) }
    val asked = mine?.lead ?: Lead.NONE
    fun set(lead: Int) = app.eventReminders.set(event, lead)
    Card(Modifier.padding(top = 10.dp)) {
        if (allowed) RemindRow(
            asked, event.begin, is24, "Meru", divider = false, now = now,
            onStep = { set(if (asked == Lead.NONE) firstLead(usual, event.begin, now) else it) }, onOpen = { picking = true },
        ) else PartRow("Remind me", "Notifications are off for Meru", divider = false, lead = { BellIcon() }, wraps = true) {
            ValueButton("Turn on", "Turn on notifications", onClick = allow)
        }
    }
    if (allowed && mine != null) SheetWords("If the time changes, the reminder moves with it once Google tells this phone.", Modifier.padding(start = 2.dp, end = 2.dp, top = 10.dp), size = 12.5f)
    if (picking) ReminderSheet(
        event.title + ", " + clockWords(CalendarModel.minuteOf(event.begin, event.begin, ZoneId.systemDefault()), is24), if (mine == null) firstLead(usual, event.begin, now) else asked, event.begin, is24,
        onDone = { lead, always -> set(lead); picking = false; if (always) scope.launch { app.settings.setRemindBefore(lead) } }, onDismiss = { picking = false },
    )
}

@Composable
internal fun Detail(name: String, lines: List<Pair<String, String>>, first: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    if (!first) HorizontalDivider(color = scheme.outlineVariant)
    val said: @Composable () -> Unit = {
        Text(name, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 20.sp), color = scheme.onSurfaceVariant)
    }
    val values: @Composable () -> Unit = {
        lines.forEach { (words, more) ->
            Text(words, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold))
            if (more.isNotEmpty()) Text(more, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = scheme.onSurfaceVariant)
        }
    }
    val row = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 14.dp, vertical = 12.dp)
    if (largeText()) Column(row) { said(); values() }
    else Row(row) {
        Box(Modifier.width(76.dp)) { said() }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) { values() }
    }
}

/** Google Calendar if it's there, else whichever app opens calendar events. */
private fun Context.openInCalendar(event: CalEvent): Boolean {
    val view = Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, event.id))
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.begin).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.end)
    return listOf("com.google.android.calendar", null).any { app -> runCatching { startActivity(Intent(view).setPackage(app)) }.isSuccess }
}
