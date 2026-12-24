package com.chiraglabs.meru.live

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics

/**
 * Voice as Meru sees it: what to show, what a tap does, and the few settings. Meru draws all of
 * it with its own pieces, so there is one app. Every value is Compose state: read it and the
 * screen follows. The same session also drives the widget.
 */
class Voice private constructor(context: Context) {
    enum class State { Off, Connecting, Listening, Working, Speaking, Asking, Muted, Paused, Saved, Ended }

    companion object {
        @Volatile internal var one: Voice? = null
        fun of(context: Context): Voice = one ?: synchronized(this) { one ?: Voice(context.applicationContext).also { one = it } }

        internal fun stateOf(phase: Phase, active: Boolean, done: Boolean): State = when (phase) {
            Phase.Ready -> State.Off
            Phase.Connecting -> State.Connecting
            Phase.Listening -> if (done) State.Saved else State.Listening
            Phase.Working -> State.Working
            Phase.Speaking -> State.Speaking
            Phase.Asking -> State.Asking
            Phase.Muted -> if (done) State.Saved else State.Muted
            Phase.Paused -> State.Paused
            Phase.Done -> if (active) State.Listening else State.Ended
        }

        /** Set up, so it can be asked something. Read from its settings alone, for a reminder with no screen. */
        fun isSetUp(context: Context): Boolean = context.getSharedPreferences("meru_live", 0).let { LiveSettings.load(it).accepted && it.contains("sealed.key") }

        val voices = listOf("Kore", "Zephyr", "Puck", "Charon", "Aoede")
        val pauses = listOf(800, 1200, 1800, 2500)
        /** Where Meru's voice comes out, and what to call it. */
        val sounds = listOf("auto" to "Auto", "speaker" to "Speaker", "earpiece" to "To my ear")
    }

    private val app = context
    private val call = Live.call(context)
    private var keys by mutableIntStateOf(0)

    // --- the session ---

    /** A call is live: talk, or hang up. False while it is paused. */
    val on get() = call.active
    /** Nothing was meant for Meru for a while, or a phone call took the microphone. [start] goes on with the same call, [end] ends it. */
    val paused get() = call.paused
    /** The microphone sends only while it is held. */
    val holding get() = call.holdMode
    /** The microphone is off until a tap or a hold, also while Meru asks something. */
    val muted get() = call.active && call.muted && !call.typing
    val state get() = stateOf(call.phase, call.active, call.chat.doneLine != null)
    /** Your words as you say them, or Meru's when it answers or asks. Never an error. */
    val words get() = call.chat.caption
    /** What was just saved, or undone. */
    val done get() = call.doneLine
    /** What Meru shows about an event, or a timed task, just asked about: the words, the choices and the buttons. */
    val card get() = call.chat.card
    val error get() = call.chat.error
    val savedCount get() = call.chat.saved.size
    val canUndo get() = call.canUndo && call.chat.receiptVisible
    val typing get() = call.typing
    val sending get() = call.sending
    /** The phone stays awake while somebody is speaking and Meru is open. */
    fun shownOn(keepAwake: (Boolean) -> Unit) { call.screen = keepAwake; keepAwake(call.stirs) }

    /** True if that was the screen showing it. Android can stop an old screen after the next one has started. */
    fun leftBy(keepAwake: (Boolean) -> Unit): Boolean = (call.screen === keepAwake).also { if (it) call.screen = null }

    /** Start talking. The mic permission and a key must be there already. */
    fun start() {
        if (justHungUp()) return
        if (call.demo) call.reset()
        // Somebody who was typing goes on typing.
        if (!(call.paused && call.typing)) call.showVoice()
        call.start()
    }
    private var hungUpAt = -Tap.TOO_SOON
    /** The button is a call button again before an impatient second tap lands. */
    private fun justHungUp() = !call.active && SystemClock.elapsedRealtime() - hungUpAt < Tap.TOO_SOON
    /** Asked with a tap: in the session that's on, or a new one that listens after it. */
    fun ask(words: String) { if (call.demo) call.reset(); if (!call.active) call.showVoice(); call.sendText(words) }
    /** The same session without the mic, for when it isn't allowed or you can't talk. */
    fun startTyping() { if (call.demo) call.reset(); call.showTranscript(); call.start() }
    fun end() = call.end()
    /** The red button in the app. An impatient second tap right after the start isn't a hang-up. */
    fun hangUp() { if (call.sinceStart >= Tap.TOO_SOON) { call.end(); hungUpAt = SystemClock.elapsedRealtime() } }
    /** A scripted session on a pretend day, to look at: no key, no connection, no mic, nothing saved. */
    fun preview() = call.preview()
    fun undo() = call.undo()
    fun choose(choice: EventCard.Choice) { call.answer(choice.id) }
    /** Add on the dates sheet. Null: no session is on, and the card it left goes, as it asks about these. False: it's busy just now. */
    fun addDates(): Boolean? = if (call.active) call.answer(DatesDesk.ADD) else { clear(); null }
    /** "Show it" was tapped, and Meru shows that calendar now. */
    fun shownNow() = call.chat.shownNow()
    /** "Turn on" was answered with yes in Meru's sheet: do what was asked before it. */
    fun carryOn(button: EventCard.Button) { call.answer(button.value) }
    /** A button's tap. True when it was for the voice session; the rest open something ([openFor]) or a sheet of Meru's. */
    fun press(button: EventCard.Button): Boolean {
        when (button.act) {
            EventCard.Act.ANSWER -> call.answer(button.value)
            EventCard.Act.UNDO -> call.undo()
            else -> return false
        }
        return true
    }
    fun toggleMute() = call.toggleMute()
    fun holdStart() { if (justHungUp()) return; if (call.demo) call.reset(); call.showVoice(); call.holdStart() }
    fun holdEnd() = call.holdEnd()
    fun type() = call.showTranscript()
    fun talk() = call.showVoice()
    fun composing() = call.composing()
    fun send(text: String) = call.sendText(text)
    /** Back to nothing, once an ended session has been seen. */
    fun clear() { if (!call.active && !call.paused) call.reset() }
    fun tapFeel(strong: Boolean = false) = LiveHaptics.tap(app, strong)

    // --- settings: each is kept the moment it changes ---

    val ready get() = keys.let { call.configured }
    val hasGoogleKey get() = keys.let { call.prefs.contains("sealed.key") || call.prefs.contains("key") }
    val hasSearchKey get() = keys.let { call.prefs.contains("sealed.tavily") || call.prefs.contains("tavily") }
    val development get() = devBuild

    private fun change(to: LiveSettings) { call.options = to; to.save(call.prefs) }
    var talkBack: Boolean
        get() = call.options.talkBack
        set(v) = change(call.options.copy(talkBack = v))
    var voice: String
        get() = call.options.voice
        set(v) = change(call.options.copy(voice = v))
    var pauseMs: Int
        get() = call.options.waitMs
        set(v) = change(call.options.copy(waitMs = v))
    var micBoost: Boolean
        get() = call.options.boost
        set(v) = change(call.options.copy(boost = v))
    var model: String
        get() = call.options.model
        set(v) = change(call.options.copy(model = v.trim().ifEmpty { LiveSettings().model }))
    var sound: String
        get() = call.options.route
        set(v) = call.route(v)

    /** Keep the Google key, encrypted on this phone. Saving it is the go-ahead to send a session to Google. */
    fun saveGoogleKey(key: String): Boolean = keep("key", key) { change(call.options.copy(accepted = true)) }
    fun saveSearchKey(key: String): Boolean = keep("tavily", key) {}

    private fun keep(name: String, key: String, then: () -> Unit): Boolean = runCatching {
        LiveKeys.saveOne(call.prefs, name, key.trim())
        then()
        call.chat.error = null
        keys++
        permissionChanged()
    }.isSuccess

    fun removeKeys() {
        LiveKeys.save(call.prefs, "", "")
        call.reset()
        change(call.options.copy(accepted = false))
        keys++
        permissionChanged()
    }

    /** The mic was just allowed: the widget can start by itself from now on. */
    fun permissionChanged() = Thread { runCatching { LiveWidget.refresh(app) } }.start()

    /** Green is only for what worked: an error leaves the ring grey. */
    internal val phase get() = call.phase.let { now ->
        val quiet = now == Phase.Listening || now == Phase.Done || now == Phase.Asking
        when {
            error != null && !on -> Phase.Muted
            quiet -> when (card?.kind) {
                EventCard.Kind.DONE -> Phase.Done
                EventCard.Kind.ASK -> Phase.Asking
                EventCard.Kind.FAIL -> Phase.Muted
                EventCard.Kind.ANSWER, null -> now
            }
            else -> now
        }
    }
    internal fun volume() = call.volume()
    internal fun loudness() = call.loudness()
}

/** The living ring: listening, hearing you, working, done. Decoration only; the words beside it say the same. */
@Composable
fun VoiceRing(voice: Voice, modifier: Modifier = Modifier) =
    VoiceRing(voice.phase, voice::volume, modifier.clearAndSetSemantics { }, pixels = 288)
