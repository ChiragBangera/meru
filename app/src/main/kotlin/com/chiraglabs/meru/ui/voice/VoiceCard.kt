package com.chiraglabs.meru.ui.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.chiraglabs.meru.live.EventCard
import com.chiraglabs.meru.live.EventCardActions
import com.chiraglabs.meru.live.EventCardLines
import com.chiraglabs.meru.live.Voice
import com.chiraglabs.meru.live.VoiceRing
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

/** The mic in a header: where it sits, so the card can grow out of it and go back into it. */
val LocalVoiceTap = staticCompositionLocalOf<(Offset?) -> Unit> { {} }

private fun micAllowed(context: Context) =
    context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** Android asks for the mic only so often. After that, only its own settings page can allow it. */
private fun openAppSettings(context: Context) {
    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
}

private val CardShape = RoundedCornerShape(28.dp)
private val InkCard = InkSaffron.Ink

/**
 * The one way in: the mic in a header, the widget before it's set up, and Settings all come
 * here. Asks for the microphone the first time, and opens the settings page if there's no key.
 * Without the microphone you can still type.
 */
@Composable
fun rememberVoiceStart(voice: Voice, onSetUp: () -> Unit): (String?) -> Unit {
    val context = LocalContext.current
    fun allowed(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var asked by rememberSaveable { mutableStateOf<String?>(null) }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        voice.permissionChanged()
        if (ok) voice.start() else voice.startTyping()
        asked?.let(voice::ask)
        asked = null
    }
    return { words ->
        when {
            voice.on -> if (words == null) voice.end() else voice.ask(words)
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
 * Talking to Meru, over whatever page you're on. The card grows out of the mic you tapped and
 * goes back into it; the page stays live underneath, so you see the thing you named tick itself.
 * Dark ink in both themes, like the focusing bar: something is running now.
 * [onSheet]: a button that needs one of Meru's own sheets, like choosing calendars.
 */
@Composable
fun VoiceCard(voice: Voice, mic: Offset?, modifier: Modifier = Modifier, onSheet: (EventCard.Button) -> Unit = {}) {
    // An ended session stays a moment, so its result and Undo can be used.
    var seen by remember { mutableStateOf(false) }
    val state = voice.state
    val card = voice.card
    LaunchedEffect(voice.on, state, voice.error, voice.done, card) {
        if (voice.on) { seen = true; return@LaunchedEffect }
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
    val shown = voice.on || seen
    val reduce = rememberReduceMotion()
    val grow = remember { Animatable(0f) }
    LaunchedEffect(shown) {
        if (shown) grow.animateTo(1f, if (reduce) MotionTokens.reduced() else MotionTokens.sheetIn())
        else if (grow.value > 0f) {
            grow.animateTo(0f, if (reduce) MotionTokens.reduced() else MotionTokens.sheetOut())
            voice.clear()
        }
    }
    BackHandler(enabled = voice.on) { voice.end() }
    if (!shown && grow.value == 0f) return

    var at by remember { mutableStateOf(Offset.Zero) }
    val micColor = MaterialTheme.colorScheme.primary
    Box(modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.padding(start = 10.dp, end = 10.dp, top = 4.dp).widthIn(max = 480.dp).fillMaxWidth()) {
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
                    .onGloballyPositioned { at = it.positionInRoot() }
                    .graphicsLayer {
                        val p = grow.value
                        clip = true
                        shape = if (reduce) CardShape else Bubble(p, (mic ?: Offset(at.x + size.width - 34.dp.toPx(), at.y + 26.dp.toPx())) - at)
                        if (reduce) alpha = p
                    }
                    .background(lerp(micColor, InkCard, if (reduce) 1f else (grow.value * 1.8f).coerceIn(0f, 1f))),
            ) {
                Box(Modifier.graphicsLayer { alpha = if (reduce) 1f else ((grow.value - .4f) / .6f).coerceIn(0f, 1f) }) {
                    Inside(voice, state, onSheet) { if (voice.on) voice.end(); seen = false }
                }
            }
        }
    }
}

/** From the mic's circle to the whole card. */
private class Bubble(private val p: Float, private val mic: Offset) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { 17.dp.toPx() }
        val corner = with(density) { 28.dp.toPx() }
        fun mix(a: Float, b: Float) = a + (b - a) * p
        return Outline.Rounded(RoundRect(
            Rect(mix(mic.x - r, 0f), mix(mic.y - r, 0f), mix(mic.x + r, size.width), mix(mic.y + r, size.height)),
            CornerRadius(mix(r, corner)),
        ))
    }
}

@Composable
private fun Inside(voice: Voice, state: Voice.State, onSheet: (EventCard.Button) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var noMic by remember { mutableStateOf(!micAllowed(context)) }
    LifecycleResumeEffect(Unit) { noMic = !micAllowed(context); onPauseOrDispose { } }
    val error = voice.error
    val kept = InkSaffron.KeptDark
    // Meru's own words about an event, until you say the next thing.
    val card = voice.card.takeIf { error == null }
    val (kicker, tint) = when {
        error != null -> "Couldn't do that" to InkSaffron.DangerDark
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
        else -> "Listening" to Focus.SaffronLight
    }
    val done = voice.done
    val line = when {
        error != null -> error
        card != null -> card.line
        (state == Voice.State.Saved || state == Voice.State.Ended) && done != null -> done
        state == Voice.State.Ended -> ""
        state == Voice.State.Muted -> "Tap the ring to talk"
        noMic && voice.typing && voice.words.isEmpty() -> "Meru can’t use the mic. You can type, or tap the mic to allow it."
        else -> voice.words.let { if (it.length > 140) "…" + it.takeLast(130).substringAfter(' ') else it }
    }
    Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 8.dp, top = 8.dp, bottom = 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            TalkRing(voice, state)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (if (card != null) card.kind == EventCard.Kind.DONE else state == Voice.State.Saved && error == null) {
                        Icon(Icons.Rounded.Check, null, tint = kept, modifier = Modifier.padding(end = 5.dp).size(16.dp))
                    }
                    Text(
                        kicker.uppercase(),
                        style = MeruMono.kicker.copy(fontSize = 12.sp),
                        color = tint,
                        maxLines = 1,
                        modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    if (voice.on) {
                        Tool(if (voice.typing) Icons.Rounded.Mic else Icons.Rounded.Keyboard, if (voice.typing) "Talk instead" else "Type instead") {
                            if (!voice.typing) voice.type() else if (noMic) openAppSettings(context) else voice.talk()
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    // The top corner, as near the mic as every page allows: end it without looking for the button.
                    Tool(if (voice.on) Icons.Rounded.Stop else Icons.Rounded.Close, if (voice.on) "End" else "Close", strong = voice.on, action = onClose)
                }
                if (line.isNotEmpty()) {
                    Text(
                        line,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold),
                        color = Focus.Ink,
                        maxLines = if (card != null) 6 else 4,
                        overflow = TextOverflow.Ellipsis,
                        // Read out what was saved or went wrong, not your own words as they arrive.
                        modifier = Modifier.padding(end = 8.dp, bottom = 2.dp)
                            .then(if (line == error || line == done || card != null) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
                    )
                }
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

/** Tap to mute or go on, hold to talk and let go for Meru to act. */
@Composable
private fun TalkRing(voice: Voice, state: Voice.State) {
    val muted = state == Voice.State.Muted
    Box(
        Modifier
            .size(84.dp)
            .clip(CircleShape)
            // Typing, or over: the ring only shows what is happening.
            .then(if (!voice.on || voice.typing) Modifier else Modifier.semantics {
                role = Role.Button
                contentDescription = if (muted) "Mic is off. Tap to talk" else "Mic is on. Tap to turn it off"
                onClick { voice.toggleMute(); true }
            })
            .pointerInput(voice) {
                awaitEachGesture {
                    awaitFirstDown()
                    if (!voice.on || voice.typing) return@awaitEachGesture
                    var tapped: Boolean? = null
                    withTimeoutOrNull(280) { tapped = waitForUpOrCancellation() != null }
                    when (tapped) {
                        true -> { voice.tapFeel(strong = true); voice.toggleMute() }
                        false -> Unit
                        null -> {
                            voice.tapFeel(strong = true)
                            voice.holdStart()
                            do { val e = awaitPointerEvent() } while (e.changes.any { it.pressed })
                            voice.holdEnd()
                            voice.tapFeel()
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        VoiceRing(voice, Modifier.fillMaxSize())
        val card = voice.card.takeIf { voice.error == null }
        if (if (card != null) card.kind == EventCard.Kind.DONE else state == Voice.State.Saved || (state == Voice.State.Ended && voice.savedCount > 0 && voice.error == null)) {
            Icon(Icons.Rounded.Check, null, tint = InkSaffron.KeptDark, modifier = Modifier.size(34.dp))
        }
    }
}

@Composable
private fun Tool(icon: ImageVector, label: String, strong: Boolean = false, action: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (strong) Focus.Paper else Color.White.copy(alpha = 0.10f))
            .clickable(role = Role.Button, onClick = action),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = if (strong) Focus.InkOnPaper else Focus.Ink, modifier = Modifier.size(22.dp)) }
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
        Tool(Icons.Rounded.ArrowUpward, "Send", strong = draft.isNotBlank(), action = ::send)
    }
}
