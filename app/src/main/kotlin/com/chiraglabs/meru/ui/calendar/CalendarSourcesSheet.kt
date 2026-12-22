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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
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
import com.chiraglabs.meru.voice.VoiceCalendar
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
            else -> ChooseSheet(found, chosen.calendars, onSave = { google.choices.save(it); open = false }, onDismiss = { open = false })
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

@Composable
private fun ColumnScope.ChooseSheetBody(sources: List<CalendarSource>, before: Int, picked: Map<String, Boolean>, onChange: (Map<String, Boolean>) -> Unit, onSave: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
        SheetTitle("Calendars to show", Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 2.dp))
        Text(
            "Tap a name to show only “Busy” for it.", style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
            color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp),
        )
        sources.groupBy { it.account }.forEach { (account, list) ->
            Text(
                account, style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp),
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp).semantics { heading() },
            )
            AppPanel(Modifier.padding(horizontal = 4.dp)) {
                list.forEachIndexed { i, source ->
                    val on = source.key in picked
                    val busy = picked[source.key] == true
                    fun turn(yes: Boolean) = onChange(if (yes) picked + (source.key to false) else picked - source.key)
                    if (i > 0) HorizontalDivider(color = scheme.outlineVariant)
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 14.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f).clickable(
                                role = Role.Button,
                                onClickLabel = if (!on) "Show this calendar" else "Choose titles or only Busy",
                            ) { if (!on) turn(true) else if (!source.sharedAsBusy) opened = source.key.takeIf { it != opened } }.heightIn(min = 56.dp).padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            EventMark(source.color, 16.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(source.name, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold))
                                sourceWords(source, on, busy)?.let { Text(it, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = scheme.onSurfaceVariant) }
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        MeruSwitch(on, ::turn, Modifier.semantics { contentDescription = "Show ${source.name}" })
                    }
                    if (on && opened == source.key) {
                        MeruSegmented(
                            options = listOf(false, true), selectedOption = busy, onSelect = { onChange(picked + (source.key to it)) },
                            labelProvider = { if (it) "Only “Busy”" else "Show titles" }, height = 42.dp,
                            modifier = Modifier.fillMaxWidth().padding(start = 42.dp, end = 14.dp, bottom = 14.dp),
                        )
                    }
                }
            }
        }
        Text(
            voiceNote(VoiceCalendar.on(LocalContext.current)),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp), color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 14.dp),
        )
    }
    PrimaryButton(showWords(picked.size, before), onSave, Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 16.dp), enabled = picked.isNotEmpty() || before > 0)
}

@Composable
private fun ChooseSheet(sources: List<CalendarSource>, before: List<Choice>, onSave: (List<Choice>) -> Unit, onDismiss: () -> Unit) {
    // Name of the calendar to whether it shows only "Busy". Nothing is ticked for the person.
    var picked by remember { mutableStateOf(before.filter { c -> sources.any { it.key == c.key } }.associate { it.key to it.busyOnly }) }
    // A calendar removed while this is open can't stay ticked.
    LaunchedEffect(sources) { picked = picked.filterKeys { k -> sources.any { it.key == k } } }
    MeruSheet(onDismissRequest = onDismiss) {
        ChooseSheetBody(sources, before.size, picked, { picked = it }) {
            onSave(sources.mapNotNull { s -> picked[s.key]?.let { Choice(s.key, s.name, it) } })
        }
    }
}
