package com.chiraglabs.meru.ui.calendar

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.calendar.Access
import com.chiraglabs.meru.calendar.CalendarEditor
import com.chiraglabs.meru.calendar.CalendarRead
import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.calendar.Choice
import com.chiraglabs.meru.calendar.GoogleCalendar
import com.chiraglabs.meru.ui.components.AppPanel
import com.chiraglabs.meru.ui.components.MeruSegmented
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.MeruSwitch
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.voice.VoiceCalendar
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The events between two moments, read again whenever the calendar changes or the person comes back. */
@Composable
fun rememberEvents(google: GoogleCalendar, from: Long, until: Long, retry: Int = 0): CalendarRead {
    val chosen by google.choices.state.collectAsStateWithLifecycle()
    var visit by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { visit++ }
    // Which days, from which calendars, the last read was for: other days wait for theirs.
    val asked = Triple(from, until, chosen.calendars)
    val readFor = remember { arrayOfNulls<Any>(1) }
    val read by produceState(
        if (chosen.calendars.isEmpty()) CalendarRead(Access.NONE) else CalendarRead(Access.ON, loading = true),
        google, chosen.calendars, from, until, retry, visit,
    ) {
        if (chosen.calendars.isEmpty()) {
            value = CalendarRead(Access.NONE)
            return@produceState
        }
        if (readFor[0] != asked) value = value.copy(loading = true)
        value = withContext(Dispatchers.IO) { google.read(from, until) }
        readFor[0] = asked
        google.changes.collect { value = withContext(Dispatchers.IO) { google.read(from, until) } }
    }
    // Waiting for a calendar ends by itself.
    LaunchedEffect(read.again) {
        val at = read.again ?: return@LaunchedEffect
        delay((at - google.clock()).coerceIn(0, 180_000) + 50)
        visit++
    }
    return read
}

/**
 * Turning calendars on, from the offer, a notice or Settings: Android's permission, then the
 * chooser, or what to do when there's no Google account. Returns the call that starts it.
 * Calendars already chosen come straight back, unless this is where they're [changed].
 */
@Composable
fun rememberCalendarConnect(google: GoogleCalendar, changed: Boolean = false): () -> Unit {
    val context = LocalContext.current
    val app = context.applicationContext as MeruApp
    val chosen by google.choices.state.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(false) }
    var visit by remember { mutableIntStateOf(0) }
    var askedAt by remember { mutableLongStateOf(0L) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { visit++ }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        when {
            yes -> open = changed || chosen.calendars.isEmpty()
            // Refused before, Android answers at once without asking: only its own page for Meru can turn it on.
            SystemClock.elapsedRealtime() - askedAt < 400 -> context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
            )
        }
    }
    if (open) {
        val sources by produceState<List<CalendarSource>?>(null, visit) { value = withContext(Dispatchers.IO) { google.sources() } }
        val found = sources
        when {
            found == null -> Unit
            found.isEmpty() -> NoAccountSheet(
                onSettings = context::openSyncSettings,
                // Calendars chosen before are gone with their account: stop asking after them too.
                onNotNow = { google.choices.save(emptyList()); open = false },
                onDismiss = { open = false },
            )
            else -> ChooseSheet(
                app, found, chosen.calendars, onSynced = { visit++ }, onSave = { google.choices.save(it); open = false },
                // What was already switched here isn't lost on the way to a new one.
                onFollow = { if (it != chosen.calendars) google.choices.save(it); open = false; app.follow.open() }, onDismiss = { open = false },
            )
        }
    }
    return {
        if (google.allowed()) open = true else {
            VoiceCalendar.settle(context)
            askedAt = SystemClock.elapsedRealtime()
            ask.launch(Manifest.permission.READ_CALENDAR)
        }
    }
}

/**
 * Turns sync on for calendars by their keys, asking Android for the right to change calendars first
 * if it has to. [onDone] gets the ones the phone didn't turn on.
 */
@Composable
internal fun rememberStartSync(editor: CalendarEditor, onDone: (List<String>) -> Unit): (List<String>) -> Unit {
    val scope = rememberCoroutineScope()
    var wanted by rememberSaveable { mutableStateOf(emptyList<String>()) }
    fun start() {
        val keys = wanted
        scope.launch { onDone(withContext(Dispatchers.IO) { keys.filterNot(editor::startSync) }) }
    }
    val ask = rememberWriteAccess { start() }
    return { keys -> wanted = keys; if (editor.allowed()) start() else ask() }
}

/** Android's page with the switch for the whole phone and one for each account. */
internal fun Context.openSyncSettings() { runCatching { startActivity(Intent(Settings.ACTION_SYNC_SETTINGS)) } }

/** Under the calendars to show: whether voice can use them too. */
internal fun voiceNote(on: Boolean) =
    if (on) "Voice can use the calendars you show here. Its switch is in Settings, under Talk to Meru."
    else "Voice has its own switch in Settings, under Talk to Meru. Showing calendars here doesn’t let it see them."

/** "Close", "Not now": the quiet way out under a sheet's main button. */
@Composable
fun QuietButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)) }
}

@Composable
private fun NoAccountSheet(onSettings: () -> Unit, onNotNow: () -> Unit, onDismiss: () -> Unit) {
    MeruSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 12.dp)) {
            SheetTitle("No Google calendars on this phone", Modifier.padding(top = 18.dp, bottom = 6.dp))
            Text(
                "Add your Google account in Android’s settings, then come back. Your habits and tasks work without it.",
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            PrimaryButton("Open Android settings", onSettings)
            Spacer(Modifier.height(8.dp))
            QuietButton("Not now", onNotNow)
        }
    }
}

/** An account with one calendar needs no switch for all of them. */
internal fun hasAllSwitch(account: List<CalendarSource>) = account.size > 1

internal fun allShown(account: List<CalendarSource>, picked: Map<String, Choice>) = account.all { it.key in picked }

/** Everything in an account on or off at once. What was set for one of them stays, and so do the other accounts. */
internal fun showAll(account: List<CalendarSource>, picked: Map<String, Choice>, on: Boolean): Map<String, Choice> =
    if (on) picked + account.filter { it.key !in picked }.associate { it.key to Choice(it.key, it.name, false) } else picked - account.map { it.key }.toSet()

/** A calendar's row in the chooser, with what it opens to under it. */
@Composable
private fun SourceRow(source: CalendarSource, choice: Choice?, opened: Boolean, reminders: Int, refused: Boolean, google: GoogleCalendar, onOpen: () -> Unit, onChange: (Choice?) -> Unit, onSync: () -> Unit, onStop: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val side = if (largeText()) 14.dp else 42.dp
    fun turn(yes: Boolean) = onChange(if (yes) Choice(source.key, source.name, false) else null)
    val words = if (refused && choice != null && !source.syncOn) "Sync didn’t turn on. Google Calendar’s own settings can do it." else sourceWords(source, choice, reminders)
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = if (choice == null) "Show this calendar" else "More choices") { if (choice == null) turn(true) else onOpen() }
                .heightIn(min = 56.dp).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EventMark(source.color, 16.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(source.name, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold))
                words?.let { Text(it, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = scheme.onSurfaceVariant) }
            }
        }
        Spacer(Modifier.width(12.dp))
        MeruSwitch(choice != null, ::turn, Modifier.semantics { contentDescription = "Show ${source.name}" })
    }
    if (choice == null) return
    if (!source.syncOn) Row(Modifier.padding(start = side, end = 14.dp, bottom = 12.dp)) { SmallButton("Turn on sync", filled = false, onClick = onSync) }
    if (opened) {
        SourceChoices(source, choice, google, about = true, onChange)
        if (source.followed) QuietLink("Stop following", Modifier.padding(start = side - 10.dp, bottom = 6.dp), onStop)
    }
}

/** What an opened calendar can be set to. [about]: with how far its events go, or why it has no name. */
@Composable
internal fun SourceChoices(source: CalendarSource, choice: Choice, google: GoogleCalendar, about: Boolean, onChange: (Choice) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.padding(start = if (largeText()) 14.dp else 42.dp, end = 14.dp, bottom = 14.dp)) {
        // Someone who shares only when they're busy shares no titles to choose.
        if (!source.sharedAsBusy) MeruSegmented(
            options = listOf(false, true), selectedOption = choice.busyOnly, onSelect = { onChange(choice.copy(busyOnly = it)) },
            labelProvider = { if (it) "Only “Busy”" else "Show titles" }, height = 42.dp, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        )
        Row(
            Modifier.fillMaxWidth().toggleable(choice.takesUp, role = Role.Switch) { onChange(choice.copy(takesTime = it)) }.heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Takes up your time", style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold))
                Text(
                    if (choice.takesUp) "Meru plans around these times" else "Off, so Meru still calls these times free",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = scheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            MeruSwitch(choice.takesUp, null)
        }
        if (about && source.nameless) {
            HorizontalDivider(Modifier.padding(vertical = 10.dp), color = scheme.outlineVariant)
            SheetWords("It came without a name, so Meru shows its site. You can name it in Google Calendar on a computer.", size = 12f)
        } else if (about && source.followed) {
            // Not a word about it until the phone has answered.
            val coverage by produceState<String?>(null, source) { value = withContext(Dispatchers.IO) { coverageWords(google.coverage(source), LocalDate.now()) } }
            coverage?.let {
                HorizontalDivider(Modifier.padding(vertical = 10.dp), color = scheme.outlineVariant)
                SheetWords(it, size = 12f)
            }
        }
    }
}

/** A quiet way on from under a list. */
@Composable
private fun QuietLink(label: String, modifier: Modifier = Modifier, onClick: () -> Unit, icon: ImageVector = CalIcons.Right) = Row(
    modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 10.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
) {
    Text(label, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold))
    Icon(icon, null, Modifier.size(16.dp), tint = Roles.ink3)
}

@Composable
private fun ColumnScope.ChooseSheetBody(
    sources: List<CalendarSource>, before: Int, picked: Map<String, Choice>, reminders: Map<String, Int>, refused: List<String>, google: GoogleCalendar,
    onChange: (Map<String, Choice>) -> Unit, onSync: (String) -> Unit, onStop: (CalendarSource) -> Unit, onFollow: () -> Unit, onMissing: () -> Unit, onSave: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
        SheetTitle("Calendars to show", Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 2.dp))
        SheetWords("Tap a name for more choices.", Modifier.padding(horizontal = 20.dp))
        sources.groupBy { it.account }.forEach { (account, list) ->
            val style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp)
            if (!hasAllSwitch(list)) Text(account, style = style, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp).semantics { heading() })
            else Row(Modifier.padding(start = 20.dp, end = 34.dp, top = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(account, style = style, modifier = Modifier.weight(1f).semantics { heading() })
                Spacer(Modifier.width(12.dp))
                Text("All", style = style, color = scheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                MeruSwitch(allShown(list, picked), { onChange(showAll(list, picked, it)) }, Modifier.semantics { contentDescription = "Show all calendars in $account" })
            }
            AppPanel(Modifier.padding(horizontal = 4.dp)) {
                list.forEachIndexed { i, source ->
                    val key = source.key
                    if (i > 0) HorizontalDivider(color = scheme.outlineVariant)
                    SourceRow(
                        source, picked[key], opened == key, reminders[key] ?: 0, key in refused, google,
                        onOpen = { opened = key.takeIf { it != opened } },
                        onChange = { onChange(if (it == null) picked - key else picked + (key to it)) }, onSync = { onSync(key) }, onStop = { onStop(source) },
                    )
                }
            }
        }
        QuietLink("Follow a new calendar", Modifier.padding(start = 12.dp, top = 6.dp), onFollow, Icons.Rounded.Add)
        QuietLink("A calendar is missing?", Modifier.padding(start = 12.dp), onMissing)
        SheetWords(voiceNote(VoiceCalendar.on(LocalContext.current)), Modifier.padding(start = 22.dp, end = 22.dp, top = 6.dp), size = 12.5f)
    }
    PrimaryButton(showWords(picked.size, before), onSave, Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 16.dp), enabled = picked.isNotEmpty() || before > 0)
}

@Composable
private fun ChooseSheet(app: MeruApp, sources: List<CalendarSource>, before: List<Choice>, onSynced: () -> Unit, onSave: (List<Choice>) -> Unit, onFollow: (List<Choice>) -> Unit, onDismiss: () -> Unit) {
    // Nothing is ticked for the person.
    var picked by remember { mutableStateOf(before.filter { c -> sources.any { it.key == c.key } }.associateBy { it.key }) }
    var refused by remember { mutableStateOf(emptyList<String>()) }
    var missing by rememberSaveable { mutableStateOf(false) }
    var stopping by remember { mutableStateOf<CalendarSource?>(null) }
    fun all() = sources.mapNotNull { s -> picked[s.key]?.copy(name = s.name) }
    val kept by app.eventReminders.state.collectAsStateWithLifecycle()
    val reminders = remember(kept) { app.eventReminders.counts() }
    // A calendar removed while this is open can't stay ticked.
    LaunchedEffect(sources) { picked = picked.filterKeys { k -> sources.any { it.key == k } } }
    val startSync = rememberStartSync(app.calendarEditor) { refused = it; onSynced() }
    MeruSheet(onDismissRequest = onDismiss) {
        ChooseSheetBody(
            sources, before.size, picked, reminders, refused, app.googleCalendar,
            onChange = { picked = it }, onSync = { startSync(listOf(it)) }, onStop = { stopping = it }, onFollow = { onFollow(all()) }, onMissing = { missing = true },
        ) { onSave(all()) }
    }
    // "Hide it" is a yes already: it doesn't wait for the list's own button.
    stopping?.let { s ->
        StopFollowingSheet(s, onHide = { app.googleCalendar.choices.run { save(state.value.calendars.filter { it.key != s.key }) }; picked = picked - s.key; stopping = null }, onDismiss = { stopping = null })
    }
    if (missing) MissingSheet(sources, app.googleCalendar.phoneSyncs()) { missing = false }
}

/** Which accounts Meru looked in, and where to look for a calendar that isn't there. */
@Composable
private fun MissingSheet(sources: List<CalendarSource>, phoneSyncs: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    MeruSheet(onDismissRequest = onDismiss) {
        SheetBody(buttons = {
            PrimaryButton("Open Google Calendar", { context.openCalendarAt(System.currentTimeMillis()) }, Modifier.fillMaxWidth())
            LineButton("Open Android settings", Icons.AutoMirrored.Rounded.OpenInNew, context::openSyncSettings)
            QuietButton("Close", onDismiss)
        }) {
            SheetTitle("A calendar is missing?", Modifier.padding(top = 14.dp))
            SheetWords("Meru lists the Google calendars that have reached this phone. One you just followed on a computer can take a while.", Modifier.padding(top = 4.dp, bottom = 14.dp))
            Card { sources.groupBy { it.account }.entries.forEachIndexed { i, (account, list) -> PartRow(account, hereWords(list.size, phoneSyncs), divider = i > 0) } }
            SheetWords("Still not here? Look at calendar.google.com and see which account it’s in.", Modifier.padding(start = 2.dp, end = 2.dp, top = 12.dp), size = 12.5f)
        }
    }
}
