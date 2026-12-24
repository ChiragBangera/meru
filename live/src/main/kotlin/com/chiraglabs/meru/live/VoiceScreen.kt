package com.chiraglabs.meru.live

import android.app.TimePickerDialog
import android.content.Intent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import java.util.Locale

internal fun routeIcon(route: String) = when (route) {
    "earpiece" -> LiveIcons.Hearing
    "speaker" -> LiveIcons.VolumeUp
    else -> LiveIcons.Headphones
}

@Composable
internal fun Heading(text: String) = Text(text, fontWeight = FontWeight.Bold, fontSize = 23.sp, modifier = Modifier.padding(bottom = 12.dp))

@Composable
internal fun Note(text: String) = Text(text, fontSize = 14.sp, lineHeight = 20.sp, color = Dim, modifier = Modifier.padding(vertical = 6.dp))

@Composable
internal fun Option(icon: ImageVector, name: String, selected: Boolean = false, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = action)
        .padding(horizontal = 6.dp, vertical = 17.dp), verticalAlignment = Alignment.CenterVertically) {
        val tint = if (selected) Gold else White
        Icon(icon, null, tint = tint)
        Text(name, Modifier.padding(start = 16.dp).weight(1f), color = tint, fontWeight = FontWeight.SemiBold)
        if (selected) Icon(LiveIcons.Check, null, tint = Gold)
    }
}

@Composable
private fun Round(icon: ImageVector, label: String, side: Int = 48, color: Color = Raised, tint: Color = White, action: () -> Unit) {
    val context = LocalContext.current
    Box(Modifier.size(side.dp).clip(CircleShape).background(color).clickable(role = Role.Button) {
            LiveHaptics.tap(context, strong = side >= 90)
            action()
        },
        contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = tint, modifier = Modifier.size((if (side >= 90) 42 else if (side >= 76) 34 else if (side >= 60) 28 else 23).dp))
    }
}

@Composable
internal fun VoiceScreen(call: LiveCall, talk: () -> Unit, panel: (Sheet) -> Unit) {
    val chat = call.chat
    val phase = call.phase
    val done = phase == Phase.Done
    val accent = when (phase) {
        Phase.Done -> Color(0xff86dabb)
        Phase.Asking -> Color(0xffdaaaff)
        Phase.Muted, Phase.Paused -> Dim
        Phase.Speaking -> Color(0xffffda89)
        else -> Gold
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            val route = call.options.route
            Row(Modifier.height(48.dp).clip(CircleShape).background(Raised).clickable(role = Role.Button) { panel(Sheet.Route) }
                .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(routeIcon(route), null, Modifier.size(20.dp))
                Text(outputs[route] ?: "Auto", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Icon(LiveIcons.ExpandMore, null, Modifier.size(17.dp))
            }
            Spacer(Modifier.weight(1f))
            val captions = call.options.captions
            Round(LiveIcons.ClosedCaption, if (captions) "Hide captions" else "Show captions",
                color = if (captions) Color(0xff362617) else Raised, tint = if (captions) Gold else White) {
                call.options = call.options.copy(captions = !captions).also { it.save(call.prefs) }
            }
            Spacer(Modifier.width(9.dp))
            Round(LiveIcons.MoreVert, "More options") { panel(Sheet.Menu) }
        }

        // After a session ends, go back to a clean start: a new session re-reads less than a
        // long one. Saved changes stay on screen a little longer, with their Undo.
        if (done && !call.demo && chat.error == null) LaunchedEffect(chat) {
            kotlinx.coroutines.delay(if (chat.saved.isEmpty() && chat.card == null) 2_500 else 10_000)
            if (!call.active && call.phase == Phase.Done) call.reset()
        }
        val scale by animateFloatAsState(when (phase) { Phase.Done -> .68f; Phase.Asking -> .84f; else -> 1f })
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            VoiceRing(phase, call::volume, Modifier.widthIn(max = 410.dp).fillMaxWidth(scale).fillMaxHeight())
            if (done && chat.error == null) Icon(LiveIcons.Check, null, tint = accent, modifier = Modifier.size(40.dp))
        }

        val scroll = rememberScrollState()
        LaunchedEffect(phase) { scroll.scrollTo(0) }
        Column(Modifier.widthIn(max = 500.dp).heightIn(max = if (done) 326.dp else 280.dp).verticalScroll(scroll).padding(horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(when (phase) {
                    Phase.Done -> if (chat.error == null) LiveIcons.CheckCircleOutline else LiveIcons.Close
                    Phase.Muted -> LiveIcons.MicOff
                    Phase.Asking -> LiveIcons.ChatBubbleOutline
                    Phase.Connecting, Phase.Working -> LiveIcons.HourglassTop
                    else -> LiveIcons.GraphicEq
                }, null, Modifier.size(20.dp), tint = accent)
                val label = when {
                    call.demo -> "Demo · ${phase.label}"
                    call.options.pretend -> "Pretend · ${phase.label}"
                    else -> phase.label
                }
                Text(label, color = accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            when {
                done -> {
                    chat.card?.let { EventPanel(it, call) }
                    val saved = chat.saved
                    Caption(when (saved.size) { 0 -> "No changes saved"; 1 -> "1 change saved"; else -> "${saved.size} changes saved" })
                    if (chat.card == null) saved.asReversed().forEachIndexed { i, turn -> Receipt(turn, i == 0 && call.canUndo, call::undo) }
                    Note("${chat.tokens} tokens this session")
                }
                phase == Phase.Ready -> Caption(if (call.configured) "Tap the mic, or hold it to talk" else "Tap the mic to set up")
                phase == Phase.Muted -> Caption(if (call.holdMode) "Hold the mic to talk" else "Tap the mic to resume")
                else -> {
                    val card = chat.card
                    if (card != null) EventPanel(card, call)
                    else if (call.options.captions || phase == Phase.Asking) {
                        val words = chat.caption
                        val text = if (words.length > 120) "…" + words.takeLast(115).substringAfter(' ') else words
                        Caption(text + if (phase == Phase.Listening && words.isNotBlank() && chat.turns.lastOrNull()?.user == true) "│" else "")
                    }
                    if (card == null && chat.receiptVisible && chat.lastChange >= 0) Receipt(chat.turns[chat.lastChange], call.canUndo, call::undo)
                    if (chat.reminderChoice && phase == Phase.Asking) ReminderChoices(call)
                }
            }
            chat.error?.let { Text(it, color = Color(0xffffab9d), fontSize = 14.sp, textAlign = TextAlign.Center) }
            if (phase == Phase.Ready && !call.configured) TextButton(onClick = call::preview) { Text("Try offline demo") }
            if (phase == Phase.Ready || done) UpdatePill()
        }

        Row(Modifier.padding(top = 36.dp, bottom = 40.dp).widthIn(max = 480.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(27.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            if (done && call.demo) {
                Button(onClick = if (call.demo) call::preview else talk, enabled = !call.undoing,
                    modifier = Modifier.weight(1f).height(60.dp)) {
                    Icon(if (call.demo) LiveIcons.Replay else LiveIcons.Mic, null)
                    Spacer(Modifier.width(10.dp))
                    Text(if (call.demo) "Replay demo" else "Keep talking", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
                if (call.demo) Round(LiveIcons.Close, "Leave demo", 54) { call.reset() }
                else Round(LiveIcons.Forum, "Transcript", 54, action = call::showTranscript)
            } else {
                Round(LiveIcons.Keyboard, "Type instead", 62, action = call::showTranscript)
                Box(Modifier.size(116.dp).background(Gold.copy(alpha = .08f), CircleShape), contentAlignment = Alignment.Center) {
                    HoldMic(call, talk)
                }
                if (call.active) Round(LiveIcons.CallEnd, "End session", 62, Color(0xffe75d52)) { call.end() }
                else Box {
                    // Not set up yet: a red dot says where to go (red is for what needs you).
                    Round(LiveIcons.Settings, if (call.configured) "Settings" else "Settings, set up needed", 62) { panel(Sheet.Settings) }
                    if (!call.configured) Box(Modifier.align(Alignment.TopEnd).padding(3.dp).size(13.dp)
                        .background(Ink, CircleShape).padding(2.dp).background(Color(0xffe5483b), CircleShape))
                }
            }
        }
    }
}

@Composable
private fun Caption(text: String) {
    Text(text, Modifier.widthIn(max = 292.dp).fillMaxWidth(), fontSize = 25.sp, lineHeight = 33.sp, textAlign = TextAlign.Center,
        style = LocalTextStyle.current.copy(lineBreak = LineBreak.Heading),
        letterSpacing = (-.55).sp, fontWeight = FontWeight.Medium, color = White)
}

/** What Meru answered about an event. Its calendars and its Android settings are Meru's, so those buttons open Meru. */
@Composable
private fun EventPanel(card: EventCard, call: LiveCall) {
    val context = LocalContext.current
    val meru = remember { RealMeru.installed(context) }
    val tint = when (card.kind) { EventCard.Kind.DONE -> Color(0xff86dabb); EventCard.Kind.ASK, EventCard.Kind.ANSWER -> Gold; EventCard.Kind.FAIL -> Color(0xffffab9d) }
    Column(Modifier.fillMaxWidth().background(Raised, RoundedCornerShape(19.dp)).padding(14.dp)) {
        Text(card.kicker, color = tint, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = .6.sp)
        Text(card.line, fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold)
        EventCardLines(card)
        if (card.undo && call.canUndo) TextButton(onClick = call::undo, contentPadding = PaddingValues(0.dp)) { Text("Undo") }
        EventCardActions(card, { call.answer(it.id) }, { b ->
            when (b.act) {
                EventCard.Act.ANSWER -> call.answer(b.value)
                EventCard.Act.UNDO -> call.undo()
                EventCard.Act.OPEN_SITE -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, b.value.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)) }
                // Meru opens links itself, and only after a tap: this fills its field.
                EventCard.Act.LOOK_INSIDE -> meru?.let { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, ("webcal://" + b.value.substringAfter("://")).toUri()).setPackage(it)) } }
                else -> if (b.act == EventCard.Act.SEE_DATES && !call.answer(DatesDesk.SEE)) Unit else if (!context.openFor(b, meru ?: context.packageName) && meru != null)
                    context.packageManager.getLaunchIntentForPackage(meru)?.let { runCatching { context.startActivity(it.placed(b)) } }
            }
        })
    }
}

@Composable
private fun Receipt(turn: Turn, undo: Boolean, onUndo: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Raised, RoundedCornerShape(19.dp)).padding(start = 14.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(if (turn.undone) LiveIcons.Replay else LiveIcons.CheckCircleOutline, null, tint = Gold, modifier = Modifier.size(20.dp))
        Text(if (turn.undone) "Undone" else turn.text, Modifier.weight(1f).padding(horizontal = 9.dp, vertical = 5.dp),
            fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
        if (undo) TextButton(onClick = onUndo) { Text("Undo") }
    }
}

@Composable
private fun ReminderChoices(call: LiveCall) {
    val context = LocalContext.current
    var reminder by remember { mutableStateOf<String?>(null) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Note("Meru tasks · No start time")
        if (reminder == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalButton(onClick = { reminder = "none" }) { Text("No reminder") }
                FilledTonalButton(onClick = {
                    val now = java.time.LocalTime.now()
                    TimePickerDialog(context, { _, h, m -> reminder = String.format(Locale.ROOT, "%02d:%02d", h, m) },
                        now.hour, now.minute, android.text.format.DateFormat.is24HourFormat(context)).show()
                }) { Text("Pick a time") }
            }
        } else {
            Button(onClick = { call.answerReminder(reminder) }) {
                Text(if (reminder == "none") "Add without reminder" else "Add with reminder at $reminder")
            }
        }
        Row {
            if (reminder != null) TextButton(onClick = { reminder = null }) { Text("Back") }
            TextButton(onClick = { call.answerReminder(null) }) { Text("Don’t add") }
        }
    }
}

@Composable
internal fun Transcript(call: LiveCall, talk: () -> Unit, settings: () -> Unit) {
    val chat = call.chat
    val scroll = rememberScrollState()
    val editor = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { if (!call.demo) editor.requestFocus() }
    var draft by remember { mutableStateOf("") }
    fun send() {
        if (!call.configured) { settings(); return }
        if (draft.isNotBlank() && !call.sending && !call.undoing) {
            call.sendText(draft)
            draft = ""
        }
    }
    LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Round(LiveIcons.ArrowBack, "Back to voice") { if (call.active) talk() else call.showVoice() }
            Text(if (call.demo) "Demo transcript" else "Transcript", fontSize = 21.sp, fontWeight = FontWeight.Bold)
            if (call.active) Round(LiveIcons.CallEnd, "End session", color = Color(0xffe75d52)) { call.end(); call.showVoice() }
            else Round(LiveIcons.Settings, "Settings", action = settings)
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(vertical = 19.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (chat.turns.isEmpty()) Note("Type to Meru here. The microphone stays off.")
            chat.turns.forEachIndexed { i, line ->
                when {
                    line.change -> Receipt(line, i == chat.lastChange && call.canUndo, call::undo)
                    line.user -> Text(line.text, Modifier.align(Alignment.End).fillMaxWidth(.86f).wrapContentWidth(Alignment.End)
                        .background(Color(0xff302c28), RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp)).padding(horizontal = 16.dp, vertical = 11.dp))
                    else -> Column {
                        Text("Meru", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(line.text, lineHeight = 24.sp)
                    }
                }
            }
            if (call.sending) Note("Working…")
            if (chat.reminderChoice && chat.phase == Phase.Asking) ReminderChoices(call)
            chat.error?.let { Note(it) }
        }
        if (call.demo) {
            Button(onClick = call::showVoice, modifier = Modifier.fillMaxWidth()) { Text("Back to demo") }
        } else {
            Row(Modifier.fillMaxWidth().background(Raised, RoundedCornerShape(30.dp)).padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                TextField(draft, { draft = it; call.composing() }, Modifier.weight(1f).focusRequester(editor), placeholder = { Text("Type to Meru…") },
                    maxLines = 4, colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }))
                if (draft.isBlank()) Round(LiveIcons.Mic, "Talk", color = Gold, tint = Ink, action = talk)
                else Round(LiveIcons.ArrowUpward, "Send", color = if (call.sending) Dim else Gold, tint = Ink, action = ::send)
            }
        }
    }
}

/** A newer Meru Live from GitHub: get it, or install it once it's downloaded and checked. */
@Composable
private fun UpdatePill() {
    val context = LocalContext.current
    when (val s = Updater.state) {
        is Updater.State.Available -> FilledTonalButton(onClick = { Updater.download(context, s.release) }) {
            Text("Download update ${s.release.version} (${s.release.size / 1_000_000} MB)")
        }
        is Updater.State.Downloading -> Note("Downloading update ${s.release.version}… ${s.percent}%")
        is Updater.State.Ready -> Button(onClick = { Updater.install(context) }) { Text("Update to ${s.release.version}") }
        Updater.State.Installing -> Note("Installing the update…")
        else -> Unit
    }
}
