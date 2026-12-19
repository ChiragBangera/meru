package com.chiraglabs.meru.live

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
internal fun SettingsPanel(call: LiveCall, start: Boolean, close: () -> Unit) {
    var options by remember { mutableStateOf(call.options) }
    var gemini by remember { mutableStateOf("") }
    var tavily by remember { mutableStateOf("") }
    var ready by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val browser = LocalUriHandler.current
    val prefs = call.prefs
    LaunchedEffect(Unit) {
        runCatching {
            withContext(Dispatchers.IO) { LiveKeys.read(prefs,"key") to LiveKeys.read(prefs,"tavily") }
        }.onSuccess { (g, t) -> gemini = g; tavily = t }
            .onFailure { error = "Re-enter your keys to replace the unreadable copy." }
        ready = true
    }
    Column(Modifier.fillMaxWidth().nestedScroll(KeepSheetStill).verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Heading(if (call.configured) "Settings" else "Set up Meru Live")
        Note("Meru’s data stays on this phone. Only during a session you start, Meru Live sends your voice or text, today’s summary and action results to Google, with your key. Web searches send search terms to Tavily or Wikipedia. Google reads relevant page excerpts.")
        if (devBuild) Note("Development build. Diagnostic tools can log conversation details on this device.")
        Row {
            TextButton(onClick = { browser.openUri("https://ai.google.dev/gemini-api/terms") }) { Text("Google terms") }
            TextButton(onClick = { browser.openUri("https://www.tavily.com/terms") }) { Text("Tavily terms") }
        }
        OutlinedTextField(gemini, { gemini = it }, Modifier.fillMaxWidth(), enabled = ready, singleLine = true,
            label = { Text("Gemini API key") }, visualTransformation = PasswordVisualTransformation())
        TextButton(onClick = { browser.openUri("https://aistudio.google.com/apikey") }) { Text("Get a key in Google AI Studio") }
        // Web search: in plain sight, not under Advanced (the owner couldn't find it there).
        OutlinedTextField(tavily, { tavily = it }, Modifier.fillMaxWidth(), enabled = ready, singleLine = true,
            label = { Text("Tavily key for web search (optional)") }, visualTransformation = PasswordVisualTransformation())
        TextButton(onClick = { browser.openUri("https://app.tavily.com") }) { Text("Get a free Tavily key (1,000 searches a month)") }
        CalendarRow()
        Choices("Voice", options.voice, listOf("Kore", "Zephyr", "Puck", "Charon", "Aoede")) { options = options.copy(voice = it) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Talk back")
                Note("Off: Meru speaks only to answer you or ask something; a saved change stays silent and shows Done on the widget. On: also says each change aloud.")
            }
            Switch(options.talkBack, { options = options.copy(talkBack = it) })
        }
        TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "Hide advanced settings" else "Advanced settings") }
        if (advanced) {
            OutlinedTextField(options.model, { options = options.copy(model = it) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Live model") })
            Choices("Wait after a pause", options.waitMs, listOf(800, 1200, 1800, 2500), { "${it / 1000.0} s" }) { options = options.copy(waitMs = it) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Mic boost", Modifier.weight(1f))
                Switch(options.boost, { options = options.copy(boost = it) })
            }
            if (devBuild) Choices("Data", options.pretend, listOf(false, true), { if (it) "Pretend" else "My Meru" }) {
                options = options.copy(pretend = it)
            }
        }
        if (!call.options.accepted) Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(options.accepted, { options = options.copy(accepted = it) })
            Text("I agree to send this data during sessions.")
        }
        error?.let { Note(it) }
        Button(onClick = {
            ready = false
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { LiveKeys.save(prefs, gemini.trim(), tavily.trim()) } }
                    .onSuccess {
                        call.options = options.copy(model = options.model.trim())
                        call.options.save(prefs)
                        call.chat.error = null
                        close()
                    }.onFailure { error = "The phone couldn’t store your keys securely."; ready = true }
            }
        }, enabled = ready && options.accepted && gemini.isNotBlank() && options.model.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(54.dp)) { Text(if (start) "Save and talk" else "Save") }
        if (call.configured) TextButton(enabled = ready, onClick = {
            LiveKeys.save(prefs, "", "")
            call.reset()
            call.options = options.copy(accepted = false)
            call.options.save(prefs)
            close()
        }) { Text("Remove saved keys") }
    }
}

@Composable
private fun <T> Choices(title: String, chosen: T, values: List<T>, label: (T) -> String = { it.toString() }, select: (T) -> Unit) {
    Text(title)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { option -> FilterChip(option == chosen, { select(option) }, { Text(label(option)) }) }
    }
}

/** The phone's calendar: off until the user allows it; then Meru Live reads it and can add to it. */
@Composable
private fun CalendarRow() {
    val context = androidx.compose.ui.platform.LocalContext.current
    fun granted() = listOf(android.Manifest.permission.READ_CALENDAR, android.Manifest.permission.WRITE_CALENDAR)
        .all { context.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED }
    var on by remember { mutableStateOf(granted()) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions(),
    ) { on = granted() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Phone calendar")
            Note(if (on) "Meru Live reads it and can add events to it." else "Off. Events go to Meru as tasks.")
        }
        if (on) Text("On", color = Gold) else TextButton(onClick = {
            ask.launch(arrayOf(android.Manifest.permission.READ_CALENDAR, android.Manifest.permission.WRITE_CALENDAR))
        }) { Text("Allow") }
    }
}

/**
 * Settings scrolls inside a sheet that can also be dragged. A hard upward scroll past the end
 * used to be handed on to the sheet, which tried to move and snapped back (jitter). Keep that
 * leftover here; pulling down from the top still reaches the sheet, so it still closes.
 */
private val KeepSheetStill = object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
    override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset,
        source: androidx.compose.ui.input.nestedscroll.NestedScrollSource) =
        if (available.y < 0) available.copy(x = 0f) else androidx.compose.ui.geometry.Offset.Zero

    override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity) =
        if (available.y < 0) available.copy(x = 0f) else androidx.compose.ui.unit.Velocity.Zero
}
