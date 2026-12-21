package com.chiraglabs.meru.live

import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject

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
    /** Setup is done: input can go in. */
    fun ready() {}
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
    private val claimCheck: Boolean = false,
    /** The user's language is written in Latin letters: a reply in another script gets sent back (15 Dec: Mandarin to an English speaker). */
    private val latinOnly: Boolean = false,
    /** Strict: numbers and times in a reply must come from Meru's answers or the user's words ([Numbers]). */
    private val numberCheck: Boolean = false,
    /** Talk back option: off = speak only answers and clarifications; successful changes stay silent. */
    private val talkBack: Boolean = false,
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
    ) : this(
        SessionOptions(model, voice, systemText, toolDecls, search, waitMs),
        VoiceProviderFactory { config, emit -> GeminiConnection(key, socketUrl, config, emit) },
        runTool, audio, events, isWrite, claimCheck, latinOnly, numberCheck, talkBack,
    )

    private val provider = factory.create(options, ::receive)
    private val unavailable = provider.capabilities.missing(options)
    @Volatile private var stopped = false

    private val words = TurnEvidence(options.systemText, audio, this, { stopped }, ::newSentence)
    val utterance: Int get() = words.utterance
    fun heard(): List<String> = words.heard()

    private val results = TurnResults(this, words, events, talkBack, isWrite, claimCheck, latinOnly, numberCheck, provider::correct)
    /** A command's reply waiting to see whether a tool settles it; dropped if it was only chatter. */
    private val heldText = StringBuilder()
    private val heldAudio = ArrayList<ByteArray>()
    private var heldNewTurn = false
    // Turn bookkeeping for the latency numbers.
    @Volatile private var awaitingFirstAudio = true
    @Volatile private var turnEndedAt = 0L
    @Volatile private var serverEndAt = 0L
    @Volatile private var geminiNewTurn = true

    @Volatile private var lastUsage = ""
    /** Each reply re-reads the whole conversation; this adds up what Google counted, turn by turn. */
    @Volatile private var lastTotal = 0
    @Volatile private var processed = 0L
    private val geminiText = StringBuilder()

    private fun newSentence(): Unit = results.newSentence {
        heldText.setLength(0)
        heldAudio.clear()
        heldNewTurn = false
    }
    fun needsNothing() = results.needsNothing()
    fun undone() = results.undone()

    fun start() {
        if (unavailable != null) events.ended("Provider does not support $unavailable")
        else provider.start()
    }

    fun sendMic(pcm16k: ByteArray) = provider.sendMic(pcm16k)
    fun endAudio() = provider.endAudio()

    /** The phone heard you over Gemini: go quiet now and drop the rest of this reply. */
    @Volatile private var muteTurn = false
    private val marks = ArrayList<Pair<Long, Int>>()
    private var replyReceived = 0L

    fun localBargeIn() {
        if (muteTurn) return
        muteTurn = true
        val heardBytes = audio()?.replyHeardBytes() ?: 0L
        audio()?.flush()
        events.status("Listening (you cut in)")
        // What you actually heard: the words that had arrived with the audio played so far.
        val said = geminiText.toString()
        val heardLen = synchronized(marks) { marks.lastOrNull { it.first <= heardBytes }?.second ?: 0 }
        val heard = said.take(heardLen).trim()
        events.geminiCut(heard)
        TestLog.d("local barge-in: heard ${heardBytes / 48} ms of ${replyReceived / 48} ms | heard: \"$heard\" | not heard: \"${said.drop(heardLen).trim()}\"")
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
        note(text, turnComplete = true, fromApp = false)
    }

    private fun note(text: String, turnComplete: Boolean, fromApp: Boolean = true) {
        if (fromApp) provider.correct(text, turnComplete) else provider.sendText(text)
    }

    fun stop() {
        stopped = true
        provider.stop()
    }

    private var geminiSpoke = false

    /** Logcat cuts a line at about 4,000 characters: long tool results go out in parts. */
    private fun logLong(msg: String) {
        if (msg.length <= 3500) { TestLog.d(msg); return }
        msg.chunked(3500).forEachIndexed { i, part -> TestLog.d((if (i == 0) "" else "  …${i + 1}: ") + part) }
    }

    private fun receive(event: ProviderEvent) {
        if (stopped) return
        when (event) {
            is ProviderEvent.Connecting -> events.status(if (event.resuming) "Reconnecting…" else "Connecting…")
            is ProviderEvent.Ended -> events.ended(event.reason)
            is ProviderEvent.Usage -> {
                events.tokens(event.total)
                lastTotal = event.total
                lastUsage = event.detail
            }
            ProviderEvent.Ready -> {
                events.status("Listening")
                events.ready()
            }
            is ProviderEvent.Activity -> {
                TestLog.d("voice ${event.description}")
                words.activity()
                if (event.ended) serverEndAt = SystemClock.elapsedRealtime()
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
        val alone = results.startBatch()
        // Decided here, in the order Google sent it: the end of this turn can overtake the thread below.
        val wordsDueAfter = synchronized(this) { words.actionRequested() }
        // Off the socket thread: a web search can take seconds, and audio must keep flowing.
        Thread {
            if (wordsDueAfter != null) {
                words.awaitWords(wordsDueAfter)
                words.acted()
            }
            val responses = mutableListOf<ActionReply>()
            val batch = results.Batch(alone)
            for (call in event.calls) {
                val (name, args) = Brain.resolve(call.name, call.args)
                val result = runCatching { runTool(name, args) }
                    .getOrElse { JSONObject().put("error", it.message ?: "failed") }
                batch.record(name, args, result)
                words.result(result)
                if (!stopped) events.tool(name, args, result)
                logLong("tool $name $args -> $result")
                responses += ActionReply(call, Brain.forModel(result))
            }
            if (batch.finish(event, responses) && !stopped) events.silentSaved()
        }.start()
    }

    private fun content(sc: ProviderEvent.Content) {
        sc.input?.let {
            synchronized(this) {
                val fresh = words.input(it)
                events.you(it, fresh)
            }
        }
        val (withheld, silentNow, dayGiven, holdNow) = results.policy(sc.hasOutput)
        if (silentNow) {
            heldText.setLength(0)
            heldAudio.clear()
        } else if (!holdNow && (heldText.isNotEmpty() || heldAudio.isNotEmpty())) {
            flushHeld()
        }
        if (!withheld) sc.output?.let {
            when {
                silentNow -> Unit
                holdNow -> {
                    if (heldText.isEmpty() && heldAudio.isEmpty()) heldNewTurn = geminiNewTurn
                    heldText.append(it)
                }
                else -> {
                    if (geminiNewTurn) geminiText.setLength(0)
                    geminiText.append(it)
                    geminiSpoke = true
                    // After a cut-in, the rest of this reply was never heard: keep it off the screen.
                    if (!muteTurn) events.gemini(it, geminiNewTurn)
                    geminiNewTurn = false
                }
            }
        }
        if (!withheld) {
            for (pcm in sc.audio) {
                if (silentNow) continue
                if (holdNow) {
                    if (heldText.isEmpty() && heldAudio.isEmpty()) heldNewTurn = geminiNewTurn
                    heldAudio.add(pcm)
                    continue
                }
                if (awaitingFirstAudio) {
                    awaitingFirstAudio = false
                    audio()?.newReply()
                    replyReceived = 0
                    synchronized(marks) { marks.clear() }
                    val now = SystemClock.elapsedRealtime()
                    val last = audio()?.lastVoiceAt ?: 0L
                    val fromWord = if (last > turnEndedAt) now - last else null
                    val fromServer = if (serverEndAt > turnEndedAt) now - serverEndAt else null
                    TestLog.d("first audio: from last word ${fromWord}ms, from server end ${fromServer}ms (${audio()?.takePeak()})")
                    events.latency(fromWord, fromServer)
                    events.status("Speaking")
                }
                replyReceived += pcm.size
                synchronized(marks) { marks.add(replyReceived to geminiText.length) }
                if (!muteTurn) audio()?.play(pcm)
            }
        }
        if (sc.interrupted) {
            TestLog.d("interrupted (you cut in) after gemini said: ${geminiText.toString().takeLast(60)}")
            audio()?.flush()
            muteTurn = false
            events.status("Listening (you cut in)")
        }
        if (sc.complete) {
            var droppedReply = ""
            val finish = results.finish(dayGiven, heldText.contains('?'))
            if (heldText.isNotEmpty() || heldAudio.isNotEmpty()) {
                val held = heldText.toString().trim()
                when (results.held(finish.drop, held)) {
                    TalkBackRules.Held.SILENT -> {
                        heldText.setLength(0)
                        heldAudio.clear()
                    }
                    TalkBackRules.Held.SPEAK -> flushHeld()
                    TalkBackRules.Held.DROP -> {
                        droppedReply = held
                        heldText.setLength(0)
                        heldAudio.clear()
                    }
                }
            }
            val reply = if (geminiSpoke) geminiText.toString().trim() else ""
            TestLog.d("turn done | you: ${words.current.trim()} | gemini: ${reply.ifEmpty { if (droppedReply.isNotEmpty()) "(held, not spoken)" else "(no words, tool call)" }}")
            geminiSpoke = false
            processed += lastTotal
            TestLog.d("tokens: $lastUsage | session so far $processed")
            events.processed(processed)
            results.complete(finish, sc.interrupted, reply, droppedReply)
            awaitingFirstAudio = true
            muteTurn = false
            // A tool call is part of the user's turn. Keep its last-word timestamp
            // until the audible response so latency includes the lookup and write.
            if (finish.finalReply) { turnEndedAt = SystemClock.elapsedRealtime(); words.finished() }
            words.nextInput()
            geminiNewTurn = true
            events.status("Listening")
        }
    }

    /** Play back a command's reply that was held until we knew it was a question or a problem. */
    private fun flushHeld() {
        val text = heldText.toString()
        val chunks = heldAudio.toList()
        if (text.isEmpty() && chunks.isEmpty()) return
        val wasNew = heldNewTurn
        if (wasNew) geminiText.setLength(0)
        heldText.setLength(0)
        heldAudio.clear()
        if (text.isNotEmpty()) {
            geminiText.append(text)
            geminiSpoke = true
            events.gemini(text, wasNew)
            geminiNewTurn = false
        }
        if (chunks.isNotEmpty()) {
            geminiSpoke = true
            awaitingFirstAudio = false
            audio()?.newReply()
            replyReceived = 0
            synchronized(marks) { marks.clear() }
            events.status("Speaking")
            for (pcm in chunks) {
                replyReceived += pcm.size
                synchronized(marks) { marks.add(replyReceived to geminiText.length) }
                if (!muteTurn) audio()?.play(pcm)
            }
        }
    }
}
