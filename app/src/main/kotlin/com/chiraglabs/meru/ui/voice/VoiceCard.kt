package com.chiraglabs.meru.ui.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.chiraglabs.meru.live.EventCard
import com.chiraglabs.meru.live.EventCardActions
import com.chiraglabs.meru.live.EventCardLines
import com.chiraglabs.meru.live.Voice
import com.chiraglabs.meru.live.VoiceRing
import com.chiraglabs.meru.live.VoiceWave
import com.chiraglabs.meru.live.openFor
import com.chiraglabs.meru.ui.focus.Focus
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.rememberReduceMotion
import kotlinx.coroutines.delay

/** Asks Meru something with a tap, in words of Meru's own. Null until voice is set up. */
val LocalAskMeru = staticCompositionLocalOf<((String) -> Unit)?> { null }

internal fun micAllowed(context: Context) =
    context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** Android asks for the mic only so often. After that, only its own settings page can allow it. */
private fun openAppSettings(context: Context) {
    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
}

private val CardShape = RoundedCornerShape(28.dp)
private val InkCard = InkSaffron.Ink

/**
 * The one way in: the mic, the widget before it's set up, and Settings all come here. Asks for
 * the microphone the first time, and opens the settings page if there's no key. Without the
 * microphone you can still type. Goes on with a paused call. Never ends one: only a red button does.
 */
@Composable
fun rememberVoiceStart(voice: Voice, onSetUp: () -> Unit): (String?) -> Unit {
    val context = LocalContext.current
    fun allowed(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var asked by rememberSaveable { mutableStateOf<String?>(null) }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        voice.permissionChanged()
        // Allowed just now, so to be heard: also in a call that was typed until then.
        if (ok) { voice.talk(); voice.start() } else voice.startTyping()
        asked?.let(voice::ask)
        asked = null
    }
    return { words ->
        when {
            callFace(voice.on, voice.paused) == CallFace.END -> words?.let(voice::ask)
            !voice.ready -> onSetUp()
            !allowed(Manifest.permission.RECORD_AUDIO) -> { asked = words; mic.launch(Manifest.permission.RECORD_AUDIO) }
            else -> {
                // The session's notification has its End button; Android 13 asks once, by itself.
                if (Build.VERSION.SDK_INT >= 33 && !allowed(Manifest.permission.POST_NOTIFICATIONS)) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
                if (words == null) voice.start() else voice.ask(words)
            }
        }
    }
}

/**
 * Talking to Meru, over whatever page you're on. The card slides in at the top; the page stays
 * live underneath, so you see the thing you named tick itself. Dark ink in both themes, like the
 * focusing bar: something is running now.
 * [place]: the page has the bottom mic, which is the red button then. Elsewhere the card has it.
 * [goOn]: goes on after a pause.
 * [onSheet]: a button that needs one of Meru's own sheets, like choosing calendars.
 */
@Composable
fun VoiceCard(voice: Voice, place: () -> Boolean, goOn: () -> Unit, modifier: Modifier = Modifier, onSheet: (EventCard.Button) -> Unit = {}) {
    // An ended session stays a moment, so its result and Undo can be used.
    var seen by remember { mutableStateOf(false) }
    val state = voice.state
    val card = voice.card
    // A paused call waits for a tap, however long.
    val open = voice.on || voice.paused
    LaunchedEffect(open, state, voice.error, voice.done, card) {
        if (open) { seen = true; return@LaunchedEffect }
        if (!seen) return@LaunchedEffect
        // Something to tap needs time to read first; so does a refusal.
        val tappable = card != null && (card.buttons.isNotEmpty() || card.choices.isNotEmpty())
        delay(when {
            voice.error == null && tappable -> 10_000L
            voice.error != null || card?.kind == EventCard.Kind.FAIL -> 6_000L
            voice.savedCount > 0 || card != null -> 3_000L
            else -> 0L
        })
        seen = false
    }
    val shown = open || seen
    val reduce = rememberReduceMotion()
    val grow = remember { Animatable(0f) }
    LaunchedEffect(shown) {
        if (shown) grow.animateTo(1f, if (reduce) MotionTokens.reduced() else MotionTokens.sheetIn())
        else if (grow.value > 0f) {
            grow.animateTo(0f, if (reduce) MotionTokens.reduced() else MotionTokens.sheetOut())
            voice.clear()
        }
    }
    if (!shown && grow.value == 0f) return

    Box(modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier
            .padding(start = 10.dp, end = 10.dp, top = 4.dp)
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .graphicsLayer { if (!reduce) translationY = (grow.value - 1f) * 24.dp.toPx() }) {
            // The shadow belongs to the open card; a shape in motion doesn't need one.
            Box(
                Modifier.matchParentSize().graphicsLayer {
                    alpha = ((grow.value - .7f) / .3f).coerceIn(0f, 1f)
                    // Fading it as one picture would cut the shadow off at the card's edges.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }.elevation(Elevation.E3, CardShape),
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = grow.value; clip = true; shape = CardShape }
                    .background(InkCard),
            ) {
                Inside(voice, state, place, goOn, onSheet) { if (voice.paused) voice.end(); seen = false }
            }
        }
    }
}

@Composable
private fun Inside(voice: Voice, state: Voice.State, place: () -> Boolean, goOn: () -> Unit, onSheet: (EventCard.Button) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var noMic by remember { mutableStateOf(!micAllowed(context)) }
    LifecycleResumeEffect(Unit) { noMic = !micAllowed(context); onPauseOrDispose { } }
    val error = voice.error
    val kept = InkSaffron.KeptDark
    // Meru's own words about an event, until you say the next thing.
    val card = voice.card.takeIf { error == null }
    val paused = state == Voice.State.Paused
    val (kicker, tint) = when {
        error != null -> "Couldn't do that" to InkSaffron.DangerDark
        paused -> "Paused" to Focus.ink(.6f)
        card != null -> card.kicker to when (card.kind) {
            EventCard.Kind.DONE -> kept
            EventCard.Kind.ASK, EventCard.Kind.ANSWER -> Focus.SaffronLight
            EventCard.Kind.FAIL -> InkSaffron.DangerDark
        }
        state == Voice.State.Saved -> "Done" to kept
        state == Voice.State.Ended -> (if (voice.savedCount > 0) "Done" else "Ended") to (if (voice.savedCount > 0) kept else Focus.ink(.6f))
        state == Voice.State.Connecting -> "One moment" to Focus.ink(.6f)
        state == Voice.State.Working -> "Working" to Focus.SaffronLight
        state == Voice.State.Speaking -> "Meru" to Focus.SaffronLight
        state == Voice.State.Asking -> "Your turn" to Focus.SaffronLight
        state == Voice.State.Muted -> "Mic off" to Focus.ink(.6f)
        voice.typing -> "Type to Meru" to Focus.SaffronLight
        else -> "Hearing you" to Focus.SaffronLight
    }
    val done = voice.done
    val silent = silentLine(state, voice.holding, voice.muted)
    val line = when {
        error != null -> error
        paused -> silent.orEmpty()
        card != null -> card.line
        (state == Voice.State.Saved || state == Voice.State.Ended) && done != null -> done
        state == Voice.State.Ended -> ""
        state == Voice.State.Muted -> silent.orEmpty()
        noMic && voice.typing && voice.words.isEmpty() -> "Meru can’t use the mic. You can type, or tap the mic to allow it."
        else -> voice.words.let { if (it.length > 140) "…" + it.takeLast(130).substringAfter(' ') else it }
    }
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            TalkRing(voice, state, goOn, Modifier.padding(top = 14.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!paused && if (card != null) card.kind == EventCard.Kind.DONE else state == Voice.State.Saved && error == null) {
                        Icon(Icons.Rounded.Check, null, tint = kept, modifier = Modifier.padding(end = 5.dp).size(16.dp))
                    }
                    Text(
                        kicker.uppercase(),
                        style = MeruMono.kicker.copy(fontSize = 13.sp, letterSpacing = 1.sp),
                        color = tint,
                        maxLines = 1,
                        modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    if (voice.on) {
                        Tool(if (voice.typing) Icons.Rounded.Mic else Icons.Rounded.Keyboard, if (voice.typing) "Talk instead" else "Type instead") {
                            if (!voice.typing) voice.type() else if (noMic) openAppSettings(context) else voice.talk()
                        }
                    }
                    when (cardCorner(voice.on, voice.paused, place())) {
                        CardCorner.NOTHING -> Unit
                        CardCorner.HANG_UP -> {
                            Spacer(Modifier.width(8.dp))
                            Tool(Icons.Rounded.CallEnd, callLabel(CallFace.END), InkSaffron.CallEnd, Color.White, voice::hangUp)
                        }
                        CardCorner.CLOSE -> {
                            if (voice.paused && !place()) {
                                Tool(Icons.Rounded.Mic, callLabel(CallFace.CALL), Focus.Paper, Focus.InkOnPaper, goOn)
                                Spacer(Modifier.width(8.dp))
                            }
                            Tool(Icons.Rounded.Close, "Close", action = onClose)
                        }
                    }
                }
                if (line.isNotEmpty()) {
                    Text(
                        line,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium),
                        color = Focus.Ink,
                        maxLines = if (card != null) 6 else 4,
                        overflow = TextOverflow.Ellipsis,
                        // Read out what was saved or went wrong, not your own words as they arrive.
                        modifier = Modifier.offset(y = (-2).dp).padding(end = 8.dp)
                            .then(if (line == error || line == done || card != null) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
                    )
                }
                // Said or saved something, with the microphone off: how to answer.
                if (silent != null && silent != line && !paused && error == null) Text(silent, style = MaterialTheme.typography.bodyMedium, color = Focus.ink(.6f), modifier = Modifier.padding(end = 8.dp))
                // What was saved keeps its place under a pause, with its Undo.
                val before = if (paused && error == null) card?.line ?: done else null
                if (before != null) Text(before, style = MaterialTheme.typography.bodyMedium, color = Focus.ink(.6f), modifier = Modifier.padding(end = 8.dp))
                if (card != null) EventCardLines(card, Modifier.padding(end = 8.dp))
                if (voice.canUndo && if (card != null) card.undo else done != null && error == null && state != Voice.State.Asking) {
                    Text(
                        "Undo",
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold),
                        color = Focus.SaffronLight,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button) { voice.undo() }
                            .heightIn(min = 44.dp)
                            .padding(end = 16.dp, top = 12.dp),
                    )
                }
            }
        }
        if (card != null) EventCardActions(card, voice::choose, { b -> if (!voice.press(b) && !context.openFor(b)) onSheet(b) }, Modifier.padding(end = 2.dp))
        if (voice.typing && voice.on) TypeField(voice)
    }
}

/** The wave while it's your turn, the ring for the rest. Tap to mute or go on, hold to talk and let go for Meru to act. */
@Composable
private fun TalkRing(voice: Voice, state: Voice.State, goOn: () -> Unit, modifier: Modifier = Modifier) {
    val paused = voice.paused
    val resume by rememberUpdatedState(goOn)
    val card = voice.card.takeIf { voice.error == null }
    val saved = state != Voice.State.Paused && if (card != null) card.kind == EventCard.Kind.DONE else state == Voice.State.Saved || (state == Voice.State.Ended && voice.savedCount > 0 && voice.error == null)
    val context = LocalContext.current
    val muted = voice.muted
    Box(
        modifier
            .size(84.dp)
            // Typing, or over: the ring only shows what is happening.
            .then(if (!paused && (!voice.on || voice.typing)) Modifier else Modifier.semantics {
                role = Role.Button
                contentDescription = when {
                    paused -> "Paused. Tap to go on"
                    muted -> "Mic is off. Tap to talk"
                    else -> "Mic is on. Tap to turn it off"
                }
                onClick { if (voice.paused) resume() else voice.toggleMute(); true }
            })
            .pointerInput(voice) {
                awaitEachGesture {
                    awaitFirstDown()
                    if (!voice.paused && (!voice.on || voice.typing)) return@awaitEachGesture
                    when (pressKind()) {
                        Press.TAP -> { voice.tapFeel(strong = true); if (voice.paused) resume() else voice.toggleMute() }
                        Press.SLID_AWAY -> Unit
                        Press.HOLD -> if (micAllowed(context)) talkWhileHeld(voice)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(showsWave(state, voice.typing, saved, muted), Modifier.fillMaxSize(), MotionTokens.enterTween(MotionTokens.DurationFast), label = "voice.turn") { wave ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (wave) VoiceWave(voice, Modifier.size(84.dp, 44.dp)) else VoiceRing(voice, Modifier.fillMaxSize())
            }
        }
        if (saved) {
            Icon(Icons.Rounded.Check, null, tint = InkSaffron.KeptDark, modifier = Modifier.size(34.dp))
        }
    }
}

@Composable
private fun Tool(icon: ImageVector, label: String, back: Color = Color.White.copy(alpha = 0.10f), tint: Color = Focus.Ink, action: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(back)
            .clickable(role = Role.Button, onClick = action),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = tint, modifier = Modifier.size(22.dp)) }
}

/** For when you can't talk: the same commands, typed. */
@Composable
private fun TypeField(voice: Voice) {
    var draft by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun send() {
        if (draft.isBlank() || voice.sending) return
        voice.send(draft)
        draft = ""
    }
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, end = 2.dp).clip(RoundedCornerShape(22.dp)).background(Focus.Pill).padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicTextField(
            value = draft,
            onValueChange = { draft = it; voice.composing() },
            modifier = Modifier.weight(1f).focusRequester(focus).padding(vertical = 12.dp),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Focus.Ink),
            cursorBrush = SolidColor(Focus.SaffronLight),
            maxLines = 3,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
            decorationBox = { field ->
                if (draft.isEmpty()) Text("I had lunch at one", style = MaterialTheme.typography.bodyLarge, color = Focus.ink(.6f))
                field()
            },
        )
        if (draft.isBlank()) Tool(Icons.Rounded.ArrowUpward, "Send", action = ::send)
        else Tool(Icons.Rounded.ArrowUpward, "Send", Focus.Paper, Focus.InkOnPaper, ::send)
    }
}
