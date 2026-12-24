package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the screen hears about. All calls come from OkHttp's thread. */
interface LiveEvents {
    fun status(text: String)
    fun you(text: String, newTurn: Boolean)
    fun gemini(text: String, newTurn: Boolean)
    /** You cut in: the reply on screen should end where the voice did. */
    fun geminiCut(heard: String)
    /** ms from your last word (phone's estimate) and from Google's end-of-speech, to the first sound back. */
    fun latency(fromLastWordMs: Long?, fromServerEndMs: Long?)
    fun tokens(total: Int)
    fun searched(queries: String)
    fun tool(name: String, args: JSONObject, result: JSONObject)
    fun ended(reason: String)
    /** Actions were asked for together and are about to be done; [acted] when all of them are, also after
     *  [LiveSession.stop]. Both come from the thread that does them, and several such groups can overlap. */
    fun acting(actions: List<String>) {}
    fun acted() {}
    /** An action that was still running when the session was stopped: it was done all the same. */
    fun late(name: String, result: JSONObject) {}
    /** Setup is done: input can go in. */
    fun ready() {}
    /** Nothing is due for what was just said: it isn't finished yet, or it wasn't meant for Meru. */
    fun hushed(unfinished: Boolean) {}
    /** Gemini took it for a goodbye. [LiveSession.leaving] says whether it still is one. */
    fun goodbye() {}
    /** Gemini finished answering (no tool call pending), with what it said. */
    fun idle(reply: String) {}
    /** Talk back off: a change was saved with no answer needed, so the turn is done now. */
    fun silentSaved() {}
    /** It said it was done, twice, and nothing was: the screen says so, since nothing will be spoken. */
    fun nothingDone() {}
    /** It said it changed something, but nothing was saved: the app sent it a correction. */
    fun claimCaught(reply: String) {}
    /** Tokens Google counted so far this session (each turn re-reads the whole context). */
    fun processed(total: Long) {}
}

/** Coordinates one conversation. Only the compatibility constructor selects Gemini. */
class LiveSession internal constructor(
    options: SessionOptions,
    factory: VoiceProviderFactory,
    private val runTool: (String, JSONObject) -> JSONObject,
    private val audio: () -> CallAudio?,
    private val events: LiveEvents,
    /** Whether an action changed Meru (so a reply claiming a change can be checked). */
    private val isWrite: (String, JSONObject) -> Boolean = { _, _ -> false },
    /** Catch replies that claim a change nothing made. English wording only, for now. */
    claimCheck: Boolean = false,
    /** The user's language is written in Latin letters: a reply in another script gets sent back (15 Dec: Mandarin to an English speaker). */
    latinOnly: Boolean = false,
    /** Strict: numbers and times in a reply must come from Meru's answers or the user's words ([Numbers]). */
    numberCheck: Boolean = false,
    /** Talk back option: off = speak only answers and clarifications; successful changes stay silent. */
    talkBack: Boolean = false,
    /** The phone's time, given with every answer. Null: none is given. */
    private val clock: (() -> LocalDateTime)? = null,
) {
    constructor(
        key: String,
        model: String,
        voice: String,
        systemText: String,
        toolDecls: JSONArray,
        search: Boolean,
        runTool: (String, JSONObject) -> JSONObject,
        audio: () -> CallAudio?,
        events: LiveEvents,
        /** How long you can pause before Gemini takes its turn. */
        waitMs: Int = 1200,
        /** Whether an action changed Meru (so a reply claiming a change can be checked). */
        isWrite: (String, JSONObject) -> Boolean = { _, _ -> false },
        /** Catch replies that claim a change nothing made. English wording only, for now. */
        claimCheck: Boolean = false,
        /** The user's language is written in Latin letters: a reply in another script gets sent back (15 Dec: Mandarin to an English speaker). */
        latinOnly: Boolean = false,
        /** Strict: numbers and times in a reply must come from Meru's answers or the user's words ([Numbers]). */
        numberCheck: Boolean = false,
        /** Talk back option: off = speak only answers and clarifications; successful changes stay silent. */
        talkBack: Boolean = false,
        /** Test hook: a local WebSocket instead of Gemini. */
        socketUrl: String = GEMINI_SOCKET_URL,
        clock: (() -> LocalDateTime)? = null,
        /** The instructions as they are now, for when the conversation has to start anew. */
        renew: () -> String = { systemText },
    ) : this(
        SessionOptions(model, voice, systemText, toolDecls, search, waitMs),
        VoiceProviderFactory { config, emit -> GeminiConnection(key, socketUrl, config, renew, emit = emit) },
        runTool, audio, events, isWrite, claimCheck, latinOnly, numberCheck, talkBack, clock,
    )

    private val provider = factory.create(options, ::receive)
    private val unavailable = provider.capabilities.missing(options)
    @Volatile private var stopped = false

    private val words = TurnEvidence(options.systemText, audio, this, { stopped }, ::newSentence, ::joined)
    val utterance: Int get() = words.utterance
    fun heard(): List<String> = words.heard()
    fun counts(): List<String> = words.counts()
    private val said = Spoken()
    /** What Meru said aloud, as far as they heard it, newest last. */
    fun spoken(): List<String> = said.all()

    private val results = TurnResults(this, words, events, talkBack, isWrite, claimCheck, latinOnly, numberCheck, provider::correct, { clock?.invoke()?.let(::stamp).orEmpty() })
    private val media = ReplyBuffer(audio, events, results::forLog)
    /** The sentence the reply being heard is about; -1 between replies. */
    private var about = -1
    @Volatile private var lastUsage = ""
    /** Each reply re-reads the whole conversation; this adds up what Google counted, turn by turn. */
    @Volatile private var lastTotal = 0
    @Volatile private var processed = 0L

    private fun newSentence(): Unit = results.newSentence(media::newSentence)
    private fun joined(): Unit = results.reset(media::newSentence)
    /** They said goodbye, and nothing since. */
    val leaving get() = synchronized(this) { results.leaving }
    val owes get() = results.owes
    /** Grows with every new connection: an answer can come too late for the one that asked. */
    @Volatile private var line = 0
    @Volatile private var met = false
    fun told(text: String) = words.told(text)
    fun needsNothing() = results.needsNothing()
    fun undone() = results.undone()

    /** They tapped an answer on the card. The model hears what came of it, and says nothing about it. */
    fun tapped(result: JSONObject) {
        results.tapped(result)
        words.result(Brain.forModel(result))
        val say = result.optString("say").ifBlank { result.optString("error") }
        if (say.isNotBlank()) provider.correct("[Note from the app, not spoken by the user: they tapped an answer on the screen. $say Say nothing about it.]", false)
    }

    fun start() {
        if (unavailable != null) events.ended("Provider does not support $unavailable")
        else provider.start()
    }

    fun sendMic(pcm16k: ByteArray) = provider.sendMic(pcm16k)
    fun endAudio() = provider.endAudio()

    fun localBargeIn() {
        val heard = media.cut() ?: return
        // The reply had come in whole and was still playing.
        if (about < 0) said.cut(heard)
        // Tells Gemini where you really were, and (per the docs) stops the rest of this reply.
        val note = if (heard.isEmpty()) "[Note from the app, not spoken by the user: the user cut you off before hearing any of that reply. Treat it as unsaid.]"
            else "[Note from the app, not spoken by the user: the user cut you off. They only heard: \"$heard\". Everything after that was not heard. If they ask you to go on, continue right after that point.]"
        provider.correct(note, false)
    }

    /** Typed input (the evals): the same as speaking it, without the audio. */
    fun sendText(text: String) {
        newSentence()
        words.typed(text)
        TestLog.d("typed: $text")
        provider.sendText(text)
    }

    /** Closes the connection. What Meru is still doing is finished, and nothing reconnects until [resume]. */
    fun pause() {
        provider.pause()
        broken()
    }

    fun resume() = provider.resume()

    private fun broken() = synchronized(this) {
        line++
        about = -1
        results.broken()
        media.newSentence()
        media.nextTurn(false, words)
    }

    private fun stamp(at: LocalDateTime) = at.format(DateTimeFormatter.ofPattern("EEE yyyy-MM-dd HH:mm", Locale.ENGLISH))

    /** After midnight, and on a new connection. Only while nobody speaks: a note stops a reply. */
    fun tellTime() {
        val at = clock?.invoke() ?: return
        words.now = stamp(at)
        provider.correct("[Note from the app, not spoken by the user: it is now ${stamp(at)}. ${Brain.days(at)} ${results.soFar()} Say nothing about it.]", false)
    }

    fun stop() {
        stopped = true
        provider.stop()
    }

    /** Logcat cuts a line at about 4,000 characters: long tool results go out in parts. */
    private fun logLong(msg: String) {
        if (msg.length <= 3500) { TestLog.d(msg); return }
        msg.chunked(3500).forEachIndexed { i, part -> TestLog.d((if (i == 0) "" else "  …${i + 1}: ") + part) }
    }

    private fun receive(event: ProviderEvent) {
        if (stopped) return
        when (event) {
            is ProviderEvent.Connecting -> {
                if (event.resuming) broken()
                events.status(if (event.resuming) "Reconnecting…" else "Connecting…")
            }
            is ProviderEvent.Ended -> events.ended(event.reason)
            is ProviderEvent.Usage -> {
                events.tokens(event.total)
                lastTotal = event.total
                lastUsage = event.detail
            }
            ProviderEvent.Ready -> {
                // Before the words that were kept: they may say "in an hour".
                if (met) tellTime()
                met = true
                events.status("Listening")
                events.ready()
            }
            is ProviderEvent.Activity -> {
                TestLog.d("voice ${event.description}")
                synchronized(this) { words.activity(!event.ended); if (!event.ended) results.spoken() }
                if (event.ended) media.speechEnded()
            }
            is ProviderEvent.Cancelled -> TestLog.d("tool cancelled ${JSONArray(event.ids)}")
            is ProviderEvent.Grounding -> {
                TestLog.d("searched: ${JSONArray(event.queries)} sources ${event.sources}")
                events.searched(event.queries.joinToString(" · "))
            }
            is ProviderEvent.Actions -> actions(event)
            is ProviderEvent.Content -> content(event)
        }
    }

    private fun actions(event: ProviderEvent.Actions) {
        val silence = event.calls.firstOrNull { it.name == ActionCatalogue.SILENT }
        val real = event.calls.filter { it.name != ActionCatalogue.SILENT && it.name != ActionCatalogue.END }
        if (event.calls.any { it.name == ActionCatalogue.END }) {
            synchronized(this) { results.leave() }
            events.goodbye()
        }
        fun fine(call: ActionCall) = ActionReply(call, timed(JSONObject().put("ok", true)))
        val unfinished = silence != null && silence.args.optString("reason").contains("unfinished")
        if (silence != null && (unfinished || real.isEmpty())) {
            synchronized(this) {
                words.hush(if (unfinished) Quiet.UNFINISHED else Quiet.NOT_FOR_ME)
                results.hush()
                if (!unfinished) results.passedOver()
            }
            media.hush()
            event.respond(event.calls.map { if (it in real) ActionReply(it, JSONObject().put("error", "not done: they haven't finished")) else fine(it) })
            events.hushed(unfinished)
            return
        }
        if (real.isEmpty()) return event.respond(event.calls.map(::fine))
        val rest = event.calls - real.toSet()
        perform(if (rest.isEmpty()) event else event.copy(calls = real, respond = { event.respond(it + rest.map(::fine)) }))
    }

    /** The answer as Gemini gets it, with the time. */
    private fun timed(answer: JSONObject): JSONObject = clock?.invoke()?.let { at ->
        words.now = stamp(at)
        JSONObject(answer.toString()).put("now", words.now)
    } ?: answer

    private fun perform(event: ProviderEvent.Actions) {
        val alone = results.startBatch(media.spoken())
        // Decided here, in the order Google sent it: the end of this turn can overtake the thread below.
        val wordsDueAfter = synchronized(this) { words.actionRequested() }
        // Off the socket thread: a web search can take seconds, and audio must keep flowing.
        Thread {
            events.acting(event.calls.map { Brain.resolve(it.name, it.args).first })
            try { act(event, alone, wordsDueAfter) } finally { events.acted() }
        }.start()
    }

    private fun act(event: ProviderEvent.Actions, alone: Boolean, wordsDueAfter: Int?) {
        if (wordsDueAfter != null) {
            words.awaitWords(wordsDueAfter) { said -> event.calls.all { it.name == "undo" } && results.asksToUndo(said) }
            words.acted()
        }
        val responses = mutableListOf<ActionReply>()
        val batch = results.Batch(alone)
        val on = line
        var saved = false
        // What was found belongs in what is saved, whichever was asked for first.
        for (call in event.calls.sortedBy { it.name !in TurnResults.WEB }) {
            val (name, args) = Brain.resolve(call.name, call.args)
            val result = runCatching { runTool(name, args) }
                .getOrElse { JSONObject().put("error", it.message ?: "failed") }
            batch.record(name, args, result)
            words.result(Brain.forModel(result))
            if (!stopped) events.tool(name, args, result) else events.late(name, result)
            logLong(if (name in EventActions.ALL || result.optString("resolved_as") in EventActions.ALL) eventLogLine(name, result) else "tool $name $args -> $result")
            if (isWrite(name, result)) saved = true
            responses += ActionReply(call, timed(Brain.forModel(result)))
        }
        responses.sortBy { event.calls.indexOf(it.call) }
        if (batch.finish(event, responses) && !stopped) events.silentSaved()
        // The connection that asked is gone, and the one there is now doesn't know.
        if (on != line && saved) provider.correct("[Note from the app, not spoken by the user: what they asked for before the connection broke is saved. Look it up with find if you need it. Say nothing about it.]", false)
    }

    private fun content(sc: ProviderEvent.Content) {
        if (sc.hasOutput && about < 0) about = words.utterance
        sc.input?.let {
            synchronized(this) {
                val heard = words.input(it)
                if (heard == null) { results.passedOver(); if (!results.owes) results.hush() } else events.you(heard.text, heard.fresh)
            }
        }
        val policy = results.policy(sc.hasOutput)
        media.accept(sc, policy)
        if (sc.complete) {
            val finish = results.finish(policy.dayGiven, media.heldQuestion)
            val droppedReply = media.settle { results.held(finish.drop, it) }
            val reply = media.spoken()
            TestLog.d("turn done | you: ${words.current.trim()} | gemini: ${reply.ifEmpty { if (droppedReply.isNotEmpty()) "(held, not spoken)" else "(no words, tool call)" }.let(results::forLog)}")
            media.clearSpoken()
            said.add(if (reply.isEmpty()) "" else media.heardPart ?: reply)
            processed += lastTotal
            TestLog.d("tokens: $lastUsage | session so far $processed")
            events.processed(processed)
            results.complete(finish, sc.interrupted, reply, droppedReply, if (about < 0) words.utterance else about)
            about = -1
            media.nextTurn(finish.finalReply, words)
            events.status("Listening")
        }
    }
}

/** What a log may keep of an action on their calendar: never a name, a place or a time. */
internal fun eventLogLine(name: String, result: JSONObject): String {
    val n = result.optJSONArray("events")?.length()
    return "tool $name -> " + when {
        result.has("error") -> "refused"
        result.optBoolean("needs_answer") -> "asked"
        n != null -> "$n event${if (n == 1) "" else "s"}"
        else -> "ok"
    } + (result.optJSONArray("problems")?.length()?.let { ", $it problem${if (it == 1) "" else "s"}" } ?: "")
}
