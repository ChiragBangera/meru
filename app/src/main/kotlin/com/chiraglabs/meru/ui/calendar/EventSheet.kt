package com.chiraglabs.meru.ui.calendar

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.calendar.CalEvent
import com.chiraglabs.meru.calendar.GoogleCalendar
import com.chiraglabs.meru.ui.components.AppPanel
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.PrimaryButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/** A Google event, only to look at. [onGone] runs if it's deleted or moved while this is open. */
@Composable
fun EventSheet(event: CalEvent, overlaps: List<Pair<String, String>>, today: LocalDate, is24: Boolean, google: GoogleCalendar, onGone: () -> Unit, onNoApp: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    LaunchedEffect(event.key) {
        google.changes.onStart { emit(Unit) }.collect { if (!withContext(Dispatchers.IO) { google.stillThere(event) }) onGone() }
    }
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
                if (overlaps.isNotEmpty()) Detail("Overlaps", overlaps)
                Detail("Calendar", listOf(event.source.name to event.source.account.takeIf { it != event.source.name }.orEmpty()))
            }
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
                PrimaryButton("Open in Google Calendar", { if (context.openInCalendar(event)) onDismiss() else onNoApp() }, icon = Icons.AutoMirrored.Rounded.OpenInNew)
                Spacer(Modifier.height(8.dp))
                QuietButton("Close", onDismiss)
            }
        }
    }
}

@Composable
private fun Detail(name: String, lines: List<Pair<String, String>>, first: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    if (!first) HorizontalDivider(color = scheme.outlineVariant)
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(name, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 20.sp), color = scheme.onSurfaceVariant, modifier = Modifier.width(76.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            lines.forEach { (words, more) ->
                Text(words, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold))
                if (more.isNotEmpty()) Text(more, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = scheme.onSurfaceVariant)
            }
        }
    }
}

/** Google Calendar if it's there, else whichever app opens calendar events. */
private fun Context.openInCalendar(event: CalEvent): Boolean {
    val view = Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, event.id))
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.begin).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.end)
    return listOf("com.google.android.calendar", null).any { app -> runCatching { startActivity(Intent(view).setPackage(app)) }.isSuccess }
}
