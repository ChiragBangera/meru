package com.chiraglabs.meru.ui.settings

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.live.LiveWidget
import com.chiraglabs.meru.live.Voice
import com.chiraglabs.meru.ui.components.AppPanel
import com.chiraglabs.meru.ui.calendar.rememberCalendarConnect
import com.chiraglabs.meru.ui.components.AppRow
import com.chiraglabs.meru.ui.components.ChoiceSheet
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.SectionLabel
import com.chiraglabs.meru.ui.components.SheetScaffold
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.voice.rememberVoiceCalendar
import com.chiraglabs.meru.voice.VoiceCalendar
import kotlinx.coroutines.launch

/** What Talk back does as it stands now: one meaning at a time. */
internal fun talkBackLine(on: Boolean) = if (on) "Also says what it saved" else "Saves quietly and shows a tick"

/** Voice's Google Calendar row. On means it works: allowed here and by Android, with a calendar to look in. */
internal enum class VoiceCalendarRow(val on: Boolean, val line: String) {
    OFF(false, "Events you mention go into Meru as tasks"),
    CHOOSE(false, "Choose a calendar first"),
    ON(true, "Finds, adds and changes events when you ask");

    companion object { fun of(yes: Boolean, permitted: Boolean, shown: Int) = if (!yes || !permitted) OFF else if (shown == 0) CHOOSE else ON }
}

/** Settings › Calendar. Android said yes and nothing is picked yet: that's a step to take, not off. */
internal fun calendarValue(access: Boolean, shown: Int) = if (!access) "Off" else if (shown == 0) "Choose" else "$shown shown"

/** Voice on the main Settings page: what people change, and the way to the rest. */
@Composable
internal fun VoiceRows(onOpenVoice: () -> Unit, onDayLog: () -> Unit) {
    val context = LocalContext.current
    val voice = remember { Voice.of(context) }
    AppRow(
        title = "Talk to Meru",
        subtitle = if (voice.ready) "Key, voice and sound" else "Say what you did and Meru saves it",
        value = if (voice.ready) null else "Set up",
        valueColor = MaterialTheme.colorScheme.secondary,
        divider = false,
        chevron = true,
        onClick = onOpenVoice,
    )
    SwitchRow("Talk back", talkBackLine(voice.talkBack), voice.talkBack) { voice.talkBack = it }
    AppRow("Voice widget", subtitle = "Tap it, say it, see the tick", value = "Add", onClick = { pinVoiceWidget(context) })
    AppRow("Day log", subtitle = "See entries and correct times", chevron = true, onClick = onDayLog)
}

private fun pinVoiceWidget(context: Context) {
    val pinned = runCatching {
        val manager = AppWidgetManager.getInstance(context)
        manager.isRequestPinAppWidgetSupported &&
            manager.requestPinAppWidget(ComponentName(context, LiveWidget::class.java), null, null)
    }.getOrDefault(false)
    if (!pinned) Toast.makeText(context, "Hold an empty spot on your home screen, then choose Widgets › Meru.", Toast.LENGTH_LONG).show()
}

private enum class VoiceSheet { GoogleKey, SearchKey, Voice, Sound, Pause, Model }

/**
 * Settings › Talk to Meru: the keys, then how it sounds. Choices are kept as they're made; only
 * a key has a button. [startAfter]: the mic was tapped before there was a key, so talk once saved.
 */
@Composable
internal fun VoicePage(onBack: () -> Unit, startAfter: Boolean = false, onReady: () -> Unit = {}) {
    val context = LocalContext.current
    val browser = LocalUriHandler.current
    val voice = remember { Voice.of(context) }
    val repo = (context.applicationContext as MeruApp).repository
    val scope = rememberCoroutineScope()
    val habits by repo.allHabits.collectAsStateWithLifecycle(initialValue = emptyList())
    var sheet by remember { mutableStateOf(if (startAfter && !voice.ready) VoiceSheet.GoogleKey else null) }
    var more by remember { mutableStateOf(false) }
    val google = (context.applicationContext as MeruApp).googleCalendar
    val chosen by google.choices.state.collectAsStateWithLifecycle()
    fun allowed() = VoiceCalendar.on(context) to VoiceCalendar.permitted(context)
    var may by remember { mutableStateOf(allowed()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { may = allowed() }
    val calendar = VoiceCalendarRow.of(may.first, may.second, chosen.calendars.size)
    val chooseCalendars = rememberCalendarConnect(google, changed = true)
    val letVoice = rememberVoiceCalendar { on ->
        may = allowed()
        // Voice sees only what Meru shows, so with nothing shown there's one more thing to pick.
        if (on && google.choices.state.value.calendars.isEmpty()) chooseCalendars()
    }
    BackHandler(onBack = onBack)

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).padding(bottom = 32.dp),
    ) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("SETTINGS", style = MeruMono.kicker.copy(fontSize = 12.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            "Talk to Meru",
            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 20.dp).semantics { heading() },
        )

        SectionLabel("Keys")
        AppPanel {
            AppRow(
                "Google key", subtitle = "Free from Google, kept on this phone", divider = false,
                value = if (voice.hasGoogleKey) "Added" else "Add",
                valueColor = if (voice.hasGoogleKey) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.secondary,
                onClick = { sheet = VoiceSheet.GoogleKey },
            )
            AppRow(
                "Web search key", subtitle = "Optional: lets Meru look things up",
                value = if (voice.hasSearchKey) "Added" else "Add",
                valueColor = if (voice.hasSearchKey) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.secondary,
                onClick = { sheet = VoiceSheet.SearchKey },
            )
        }

        SectionLabel("How it talks")
        AppPanel {
            SwitchRow("Talk back", talkBackLine(voice.talkBack), voice.talkBack, divider = false) { voice.talkBack = it }
            AppRow("Voice", value = voice.voice, onClick = { sheet = VoiceSheet.Voice })
            AppRow("Sound", value = Voice.sounds.firstOrNull { it.first == voice.sound }?.second ?: "Auto", onClick = { sheet = VoiceSheet.Sound })
            SwitchRow("Google Calendar", calendar.line, calendar.on) { on ->
                if (!on) { VoiceCalendar.set(context, false); may = allowed() } else if (calendar == VoiceCalendarRow.CHOOSE) chooseCalendars() else letVoice()
            }
        }

        // Only habits the person told Meru to keep out of; ticking is what it does anyway.
        val logOnly = habits.filter { !it.deleted && it.liveAction == "log" }
        if (logOnly.isNotEmpty()) {
            SectionLabel("Logged, not ticked")
            AppPanel {
                logOnly.forEachIndexed { i, habit ->
                    AppRow(
                        habit.title, subtitle = "Only goes in Day log", divider = i > 0, value = "Tick it too",
                        valueColor = MaterialTheme.colorScheme.secondary,
                        onClick = { scope.launch { repo.forgetLiveAction(habit.id) } },
                    )
                }
            }
        }

        SectionLabel("More")
        AppPanel {
            AppRow("Fine tuning", divider = false, value = if (more) "Hide" else "Show", onClick = { more = !more })
            AnimatedVisibility(more) {
                Column {
                    AppRow("Wait after a pause", subtitle = "Longer if it cuts you off", value = seconds(voice.pauseMs), onClick = { sheet = VoiceSheet.Pause })
                    SwitchRow("Mic boost", "For a quiet voice", voice.micBoost) { voice.micBoost = it }
                    AppRow("Google model", value = voice.model, onClick = { sheet = VoiceSheet.Model })
                }
            }
            if (voice.hasGoogleKey || voice.hasSearchKey) {
                AppRow("Remove keys", subtitle = "Voice stops until you add one again", value = "Remove", valueColor = MaterialTheme.colorScheme.error, onClick = voice::removeKeys)
            }
        }

        Text(
            "Only while you talk, your voice or text, today's list and the results go to Google with your key. Searches go to Tavily or Wikipedia. The rest of Meru stays on this phone.",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 18.dp),
        )
        Row(Modifier.padding(horizontal = 10.dp)) {
            Link("Google terms") { browser.openUri("https://ai.google.dev/gemini-api/terms") }
            Link("Tavily terms") { browser.openUri("https://www.tavily.com/terms") }
        }
    }

    when (sheet) {
        VoiceSheet.GoogleKey -> TextSheet(
            title = "Google key", hint = "Paste your key", secret = true, primary = "Agree and save",
            about = "While you talk, your voice or text, today's list and the results are sent to Google with this key.",
            link = "Get a free key" to { browser.openUri("https://aistudio.google.com/apikey") },
            onSave = { key -> voice.saveGoogleKey(key).also { if (it) onReady() } }, onDismiss = { sheet = null },
        )
        VoiceSheet.SearchKey -> TextSheet(
            title = "Web search key", hint = "Paste your Tavily key", secret = true, primary = "Save",
            about = "Only what you ask to look up is sent to Tavily. Without a key, Meru can still use Wikipedia.",
            link = "Get a free key" to { browser.openUri("https://app.tavily.com") },
            onSave = voice::saveSearchKey, onDismiss = { sheet = null },
        )
        VoiceSheet.Model -> TextSheet(
            title = "Google model", hint = "gemini-4-live", secret = false, primary = "Save", start = voice.model,
            about = "Change this only if Google renames it.", link = null,
            onSave = { voice.model = it; true }, onDismiss = { sheet = null },
        )
        VoiceSheet.Voice -> ChoiceSheet("Voice", Voice.voices.map { it to null }, Voice.voices.indexOf(voice.voice), { voice.voice = Voice.voices[it] }, { sheet = null })
        VoiceSheet.Sound -> ChoiceSheet(
            "Sound", listOf("Auto" to "Headphones if they're on, else the speaker", "Speaker" to null, "To my ear" to "Like a phone call"),
            Voice.sounds.indexOfFirst { it.first == voice.sound }, { voice.sound = Voice.sounds[it].first }, { sheet = null },
        )
        VoiceSheet.Pause -> ChoiceSheet("Wait after a pause", Voice.pauses.map { seconds(it) to null }, Voice.pauses.indexOf(voice.pauseMs), { voice.pauseMs = Voice.pauses[it] }, { sheet = null })
        null -> Unit
    }
}

private fun seconds(ms: Int) = (ms / 1000.0).toString().removeSuffix(".0") + " s"

@Composable
private fun Link(text: String, onClick: () -> Unit) = Text(
    text,
    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
    color = MaterialTheme.colorScheme.secondary,
    modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 13.dp),
)

/** One thing to paste or type. A key already saved is never shown, only replaced. */
@Composable
private fun TextSheet(
    title: String, hint: String, secret: Boolean, primary: String, about: String, link: Pair<String, () -> Unit>?,
    onSave: (String) -> Boolean, onDismiss: () -> Unit, start: String = "",
) {
    var text by remember { mutableStateOf(start) }
    var failed by remember { mutableStateOf(false) }
    val ink = MaterialTheme.colorScheme.onSurface
    MeruSheet(onDismissRequest = onDismiss) {
        SheetScaffold(title = title, onClose = onDismiss, primaryLabel = primary, primaryEnabled = text.isNotBlank(), onPrimary = {
            if (onSave(text)) onDismiss() else failed = true
        }) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface).padding(horizontal = 16.dp, vertical = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it; failed = false },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = ink),
                        cursorBrush = SolidColor(ink),
                        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text, autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = title },
                        decorationBox = { field ->
                            if (text.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = Roles.ink3)
                            field()
                        },
                    )
                }
                Text(
                    if (failed) "This phone couldn't store the key. Try again." else about,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
                // Its tap area starts a little left, so the words line up with the text above.
                if (link != null) Box(Modifier.offset(x = (-12).dp)) { Link(link.first, link.second) }
            }
        }
    }
}
