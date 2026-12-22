package com.chiraglabs.meru.ui.calendar

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.CalendarContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.calendar.CalendarEditor
import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.calendar.GoogleCalendar
import com.chiraglabs.meru.calendar.Saved
import com.chiraglabs.meru.data.Lead
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.theme.MeruMono
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId

/** Where a new event can go right now. */
internal sealed interface EventPlace {
    data object Looking : EventPlace
    /** Android's calendar access is off for Meru. */
    data object NoAccess : EventPlace
    /** Nothing shown can be changed. */
    data object NoneWritable : EventPlace
    /** Not picked yet, or the one picked can't take events any more. */
    data class Ask(val places: List<CalendarSource>, val unlisted: String) : EventPlace
    data class Ready(val source: CalendarSource, val places: List<CalendarSource>) : EventPlace
}

/** Looks each time [wanted] turns on, the choice changes or the person comes back from settings. */
@Composable
internal fun rememberEventPlace(editor: CalendarEditor, google: GoogleCalendar, wanted: Boolean): Pair<EventPlace, () -> Unit> {
    val chosen by google.choices.state.collectAsStateWithLifecycle()
    var visit by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { visit++ }
    val place by produceState<EventPlace>(EventPlace.Looking, wanted, chosen, visit) {
        if (wanted) value = withContext(Dispatchers.IO) { placeNow(editor, google) }
    }
    return place to { visit++ }
}

private fun placeNow(editor: CalendarEditor, google: GoogleCalendar): EventPlace {
    if (!google.allowed()) return EventPlace.NoAccess
    val places = editor.places()
    if (places.isEmpty()) return EventPlace.NoneWritable
    val target = editor.target() ?: return EventPlace.Ask(places, unlistedWords(google.sources().filter { s -> google.choices.state.value.calendars.any { it.key == s.key } }))
    return if (editor.allowed()) EventPlace.Ready(target, places) else EventPlace.NoAccess
}

/** Asks Android for the right to change calendars. It says yes by itself when Meru may already read them. */
@Composable
internal fun rememberWriteAccess(onAnswer: (Boolean) -> Unit): () -> Unit {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), onAnswer)
    return { ask.launch(Manifest.permission.WRITE_CALENDAR) }
}

internal fun Context.openAppSettings() {
    runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
}

/** Whether the phone is online, so that Google can get a change soon. */
internal fun Context.online(): Boolean = runCatching {
    getSystemService(ConnectivityManager::class.java).let { it.getNetworkCapabilities(it.activeNetwork) }?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
}.getOrDefault(true)

/** Google Calendar, or whichever app shows calendars, at a moment. */
internal fun Context.openCalendarAt(moment: Long): Boolean {
    val view = Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath(moment.toString()).build())
    return listOf("com.google.android.calendar", null).any { app -> runCatching { startActivity(Intent(view).setPackage(app)) }.isSuccess }
}

@Composable
private fun PlaceList(places: List<CalendarSource>, picked: String?, onPick: (CalendarSource) -> Unit) {
    places.groupBy { it.account }.forEach { (account, list) ->
        Text(
            account, style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp),
            modifier = Modifier.padding(top = 18.dp, bottom = 8.dp).semantics { heading() },
        )
        Card(Modifier.selectableGroup()) {
            list.forEachIndexed { i, s -> RadioRow(s.name, "", s.key == picked, divider = i > 0, lead = { EventMark(s.color, 16.dp) }) { onPick(s) } }
        }
    }
}

/** Before Meru's first event: a yes, and where new events go. Nothing is written until this is answered. */
@Composable
internal fun FirstEventSheet(places: List<CalendarSource>, unlisted: String, onUse: (CalendarSource) -> Unit, onDismiss: () -> Unit) {
    var key by rememberSaveable { mutableStateOf(places.first().key) }
    val picked = places.firstOrNull { it.key == key } ?: places.first()
    MeruSheet(onDismissRequest = onDismiss) {
        SheetBody(buttons = {
            PrimaryButton("Use ${picked.name}", { onUse(picked) })
            QuietButton("Not now", onDismiss)
        }) {
            SheetTitle("Let Meru add events?", Modifier.padding(top = 14.dp))
            SheetWords("Until now Meru only read your calendars. Pick where new events go. You can change it for each one.", Modifier.padding(top = 4.dp))
            PlaceList(places, picked.key) { key = it.key }
            if (unlisted.isNotEmpty()) SheetWords(unlisted, Modifier.padding(horizontal = 2.dp, vertical = 12.dp), size = 12.5f)
            Spacer(Modifier.height(2.dp))
        }
    }
}

/** Another calendar for this one event. */
@Composable
internal fun PickCalendarSheet(places: List<CalendarSource>, now: String, title: String, words: String, onPick: (CalendarSource) -> Unit, onDismiss: () -> Unit) {
    var key by rememberSaveable { mutableStateOf(now) }
    MeruSheet(onDismissRequest = onDismiss) {
        SheetBody(buttons = { PrimaryButton("Done", { places.firstOrNull { it.key == key }?.let(onPick) ?: onDismiss() }) }) {
            SheetTitle(title, Modifier.padding(top = 14.dp))
            SheetWords(words, Modifier.padding(top = 4.dp))
            PlaceList(places, key) { key = it.key }
            Spacer(Modifier.height(2.dp))
        }
    }
}

/** Settings › Calendar › New events go to. */
@Composable
internal fun NewEventsSheet(editor: CalendarEditor, google: GoogleCalendar, onDismiss: () -> Unit) {
    val (place, again) = rememberEventPlace(editor, google, wanted = true)
    val write = rememberWriteAccess { again() }
    fun use(source: CalendarSource) { google.choices.aim(source.key); if (!editor.allowed()) write() }
    val connect = rememberCalendarConnect(google, changed = true)
    val context = androidx.compose.ui.platform.LocalContext.current
    when (place) {
        EventPlace.Looking -> Unit
        is EventPlace.Ask -> FirstEventSheet(place.places, place.unlisted, { use(it); onDismiss() }, onDismiss)
        is EventPlace.Ready -> PickCalendarSheet(place.places, place.source.key, "New events go to", "You can change it for each one.", { use(it); onDismiss() }, onDismiss)
        else -> MeruSheet(onDismissRequest = onDismiss) {
            SheetBody(buttons = { QuietButton("Close", onDismiss) }) {
                if (place == EventPlace.NoAccess) NoAccessNote("add") { context.openAppSettings() } else NoneWritableNote(connect)
            }
        }
    }
}

@Composable
internal fun NoAccessNote(verb: String, onSettings: () -> Unit) =
    Note("Meru can’t $verb events", "Android has calendar access turned off for Meru.", "Open Android settings" to onSettings)

@Composable
internal fun NoneWritableNote(onChoose: () -> Unit) =
    Note("No calendar here can take events", "The ones you show can only be seen. Show another, or keep it in Meru.", "Choose calendars" to onChoose)

@Composable
private fun WhichCalendar(source: CalendarSource) = Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
    EventMark(source.color, 14.dp)
    Spacer(Modifier.width(8.dp))
    Text(source.name, style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The event is in the calendar, its reminder isn't. [added] is false after a change to an event that was there. */
@Composable
internal fun NoReminderSheet(source: CalendarSource, title: String, lead: Int, begin: Long, is24: Boolean, busy: Boolean, added: Boolean, onRetry: () -> Unit, onLeave: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val at = Lead.at(lead, begin)?.let { "the " + clockWords(CalendarModel.minuteOf(it, it, zone), is24) + " reminder" } ?: "the change to its reminder"
    MeruSheet(onDismissRequest = onLeave) {
        SheetBody(buttons = {
            PrimaryButton("Try the reminder again", onRetry, enabled = !busy)
            QuietButton(if (added) "Leave it without one" else "Leave it as it is", onLeave)
        }) {
            WhichCalendar(source)
            SheetTitle(title, Modifier.padding(top = 4.dp))
            Note(if (added) "Added, but without its reminder" else "Saved, but not its reminder", "The event is in ${source.name}. Google Calendar didn’t take $at.")
        }
    }
}

/** The phone gave no clear answer: look, rather than add it twice. */
@Composable
internal fun NotSureSheet(unsure: Saved.Unsure, is24: Boolean, busy: Boolean, onCheck: () -> Unit, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val draft = unsure.trace.draft
    val zone = ZoneId.systemDefault()
    val time = if (draft.allDay) "all day" else rangeWords(draft.begin, draft.end, is24, zone)
    MeruSheet(onDismissRequest = onDismiss) {
        SheetBody(buttons = {
            PrimaryButton("Check again", onCheck, enabled = !busy)
            LineButton("Open Google Calendar", Icons.AutoMirrored.Rounded.OpenInNew, onOpen)
            QuietButton("Close", onDismiss)
        }) {
            SheetTitle("Meru can’t tell if it was added", Modifier.padding(top = 18.dp, bottom = 6.dp))
            SheetWords("${draft.title}, $time in ${unsure.trace.source.name}. Look before adding it again, so you don’t get two.", size = 14f)
        }
    }
}

/** The day above a sheet's name: "TUE 22 DEC", "WORK · NAME@COMPANY.COM". */
@Composable
internal fun Kicker(text: String) = Text(
    text, style = MeruMono.kicker.copy(fontSize = 11.sp, letterSpacing = 0.6.sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
)
