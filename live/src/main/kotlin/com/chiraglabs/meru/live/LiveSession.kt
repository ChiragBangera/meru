package com.chiraglabs.meru.live

import android.os.SystemClock
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val URL =
    "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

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

/** Do not play setup instructions for a meal we just checked off without verifying it.
 * Only a lookup or action may establish the current state. Never change data here. */
internal class MealReplyGuard {
    @Volatile private var checked: String? = null
    @Volatile private var verified = false
    private var held = false
    private var retried = false

    fun nextTurn() {
        verified = false
        held = false
        retried = false
    }

    fun result(name: String, result: JSONObject) {
        if (result.has("error")) return
        if (name == "find" || name == "get_today" || result.optBoolean("ok")) verified = true
        if (Brain.changed(name, result)) checked = result.optString("checked_meal").ifBlank { null }
    }

    fun hold(words: String): Boolean {
        val meal = checked ?: return false
        if (!verified && !retried && Tools.requestedMealHabit(words) == meal) held = true
        return held
    }

    fun retry(): Boolean {
        if (!held || retried) return false
        held = false
        retried = true
        return true
    }

    fun interrupted() { held = false }
}

/**
 * One Gemini Live conversation over a raw WebSocket (no SDK), as the docs at
 * aistudio.google.com/docs/live-api describe it: setup, then mic audio as
 * realtimeInput, Gemini's voice back as 24 kHz PCM in serverContent.
 */
class LiveSession(
    private val key: String,
    private val model: String,
    private val voice: String,
    private val systemText: String,
    private val toolDecls: JSONArray,
    private val search: Boolean,
    private val runTool: (String, JSONObject) -> JSONObject,
    private val audio: () -> CallAudio?,
    private val events: LiveEvents,
    /** How long you can pause before Gemini takes its turn. */
    private val waitMs: Int = 1200,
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
    /** Test hook: a local WebSocket instead of Gemini. */
    private val socketUrl: String = URL,
) {
    /** What backs a number: the instructions (brief, date), every action result, the user's words. */
    private val evidence = StringBuilder(systemText)
    @Volatile private var numbersSent = false
    @Volatile private var languageSent = false
    // Since the user last spoke: did any action change Meru, and was a correction already sent?
    @Volatile private var wroteSinceUser = false
    @Volatile private var claimSent = false
    /** This turn asked a question of Meru (report, today, stats, web lookup): its answer is spoken. */
    @Volatile private var queryAnswered = false
    /** A tool needs an answer from the user, failed, or changed nothing worth relaying: speak. */
    @Volatile private var needsSpeech = false
    /** What the last change left in Meru, in its own words, and whether a question was asked since. */
    @Volatile private var standing: String? = null
    @Volatile private var asked = false
    /** It has answered you at least once, so "thanks" is for that. */
    @Volatile private var answered = false
    /** The last sentence that was saved and when: the same words again at once ask for nothing new. */
    private var savedWords = ""
    private var savedWordsAt = 0L
    @Volatile private var undid = false
    @Volatile private var repeated = false
    /** The turn was closed locally after a silent save; a later empty model turn must not close it again. */
    @Volatile private var silentFinished = false
    /** A command's reply waiting to see whether a tool settles it; dropped if it was only chatter. */
    private val heldText = StringBuilder()
    private val heldAudio = ArrayList<ByteArray>()
    private var heldNewTurn = false
    private val mealGuard = MealReplyGuard()
    @Volatile private var mealAnswered = false
    @Volatile private var mealPrompted = false
    @Volatile private var toolInModelTurn = false
    @Volatile private var pendingTools = 0
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    @Volatile private var ws: WebSocket? = null
    @Volatile private var ready = false
    @Volatile private var stopped = false
    @Volatile private var handle: String? = null
    @Volatile private var reconnects = 0

    // Turn bookkeeping for the latency numbers.
    @Volatile private var awaitingFirstAudio = true
    @Volatile private var turnEndedAt = 0L
    @Volatile private var serverEndAt = 0L
    @Volatile private var youNewTurn = true
    @Volatile private var geminiNewTurn = true

    @Volatile private var connectAt = 0L
    @Volatile private var lastUsage = ""
    /** Each reply re-reads the whole conversation; this adds up what Google counted, turn by turn. */
    @Volatile private var lastTotal = 0
    @Volatile private var processed = 0L
    private val youText = StringBuilder()
    private val pastUser = ArrayDeque<String>()

    /** What the user actually said lately (transcribed or typed), newest last: the app checks claims of consent against it. */
    fun heard(): List<String> = synchronized(pastUser) { pastUser.toList() + youText.toString().trim() }
        .let { all -> if (wordless) all else all.filter { it.isNotBlank() } }

    private fun rememberUser() = synchronized(pastUser) {
        youText.toString().trim().takeIf { it.isNotEmpty() }?.let {
            synchronized(evidence) { evidence.append('\n').append(it) }
            pastUser.addLast(it); while (pastUser.size > 3) pastUser.removeFirst()
        }
    }
    private val geminiText = StringBuilder()

    /** Counts the things you said: every action one sentence led to carries the same number. */
    @Volatile var utterance = 0
        private set
    /** When the last action of this sentence was asked for (0: none yet). */
    @Volatile private var actedAt = 0L
    /** Google noticed your voice since the last action or finished reply. */
    @Volatile private var spokeSince = false
    /** The last thing it did was look something up for this request: the action it's for comes next. */
    @Volatile private var lookingUp = false
    /** Everything asked for so far is saved: nothing left to do or say. */
    private val allSaved get() = wroteSinceUser && !lookingUp
    /** Actions of this sentence that were refused. Once the same request works, there's nothing to say about it. */
    private val failed = mutableListOf<Failed>()

    private class Failed(val name: String, val args: JSONObject, val error: String) {
        private fun JSONObject.target() = listOf("habit", "for", "task", "label", "title", "what").firstNotNullOfOrNull { k -> optString(k).trim().ifBlank { null } }

        /** Another try at the same thing, perhaps with the tool the error named. Two things in one sentence are not. */
        fun retriedBy(name: String, args: JSONObject): Boolean {
            if (Regex("\\b${Regex.escape(name)}\\b").containsMatchIn(error)) return true
            val a = this.args.target()
            val b = args.target()
            if (a != null && b != null) return a.equals(b, true)
            val mine = plain(this.args.optString("said"))
            val its = plain(args.optString("said"))
            return name == this.name || mine.isNotEmpty() && its.isNotEmpty() && (mine in its || its in mine)
        }
    }

    /** You spoke, but the words never came: then nothing you said asks for the action. */
    @Volatile private var wordless = false

    private fun newSentence() {
        rememberUser()
        if (wroteSinceUser) {
            savedWords = if (undid) "" else plain(youText.toString())
            savedWordsAt = actedAt
        }
        repeated = false
        wordless = false
        youText.setLength(0)
        resetTurnChecks()
        actedAt = 0L
        utterance++
    }

    /**
     * Google promises no order between your words and what they lead to. Words that come after an
     * action, with nothing said since, are the rest of the sentence that asked for it.
     */
    private fun stillThatSentence(): Boolean {
        val t = actedAt
        return t > 0 && !spokeSince && (audio()?.lastVoiceAt ?: 0L) <= t && SystemClock.elapsedRealtime() - t < LATE_WORDS_MS
    }

    private fun noteWords() {
        val now = plain(youText.toString())
        repeated = now.isNotEmpty() && now == savedWords && !Tools.MORE.containsMatchIn(now) &&
            SystemClock.elapsedRealtime() - savedWordsAt < Tools.ECHO_MS
    }

    /** What you're saying asks for nothing: "okay, thanks" after a save or an answer, or what was just saved, said again. */
    fun needsNothing(): Boolean = !asked && (repeated || (standing != null || answered) && TalkBackRules.isNod(youText.toString()))

    /** "It was lunch", with lunch just saved: every word of it is already in what Meru answered. A new time or a "not" isn't. */
    private fun confirms(): Boolean {
        val (has, kept) = clocks(standing ?: return false)
        val (said, times) = clocks(youText.toString())
        val mine = plain(said).split(" ").filter { it.isNotEmpty() && it !in TalkBackRules.FILLER }
        return !asked && mine.isNotEmpty() && plain(has).split(" ").containsAll(mine) &&
            times.all { t -> kept.any { it.intersect(t).isNotEmpty() } }
    }

    /** The last change was taken back with a tap: saying it again asks for it again. */
    fun undone() = synchronized(this) { savedWords = ""; repeated = false; standing = null; undid = true }

    /** An action can overtake the words that asked for it. Never judge it by the sentence before. */
    private fun awaitWords(before: Int) {
        var waited = 0
        while (utterance == before && !stopped && waited < WORDS_WAIT_MS) { Thread.sleep(20); waited += 20 }
        synchronized(this) {
            if (utterance != before) return
            TestLog.d("an action came without its words")
            newSentence()
            wordless = true
        }
    }

    fun start() {
        TestLog.d("starting: model $model, google search ${if (search) "on" else "off"}")
        connect(null)
    }

    private fun connect(resume: String?) {
        ready = false
        connectAt = SystemClock.elapsedRealtime()
        events.status(if (resume == null) "Connecting…" else "Reconnecting…")
        val req = Request.Builder().url("$socketUrl?key=$key").build()
        ws = client.newWebSocket(req, Listener(resume))
    }

    private fun setupJson(resume: String?): String {
        val setup = JSONObject()
            .put("model", "models/$model")
            .put(
                "generationConfig", JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig", JSONObject().put(
                            "voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice)),
                        ),
                    ),
            )
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemText))))
            // Google Search for facts it can't know (next season's races), plus Meru's own actions.
            .put("tools", JSONArray().apply {
                if (search) put(JSONObject().put("googleSearch", JSONObject()))
                put(JSONObject().put("functionDeclarations", toolDecls))
            })
            // Notice you starting to talk sooner, so cutting in works over the speaker.
            .put(
                "realtimeInputConfig", JSONObject().put(
                    "automaticActivityDetection", JSONObject().put("startOfSpeechSensitivity", "START_SENSITIVITY_HIGH")
                        // Don't take a thinking pause as the end of the turn.
                        .put("endOfSpeechSensitivity", "END_SENSITIVITY_LOW")
                        .put("silenceDurationMs", waitMs),
                ),
            )
            .put("inputAudioTranscription", JSONObject())
            .put("outputAudioTranscription", JSONObject())
            // Past the 15-minute audio limit: drop the oldest turns instead of ending.
            .put("contextWindowCompression", JSONObject().put("slidingWindow", JSONObject()))
            .put("sessionResumption", if (resume != null) JSONObject().put("handle", resume) else JSONObject())
        return JSONObject().put("setup", setup).toString()
    }

    /** Tokens split by what they were, e.g. "TEXT 96 AUDIO 0": shows whether a voice reply was written at all. */
    private fun byKind(details: JSONArray?): String = details?.let { d ->
        (0 until d.length()).joinToString(" ") { i -> d.getJSONObject(i).let { "${it.optString("modality")} ${it.optInt("tokenCount")}" } }
    } ?: "?"

    /** 40 ms of mic audio. Dropped until Google says setup is complete. */
    fun sendMic(pcm16k: ByteArray) {
        if (!ready || stopped) return
        val b64 = Base64.encodeToString(pcm16k, Base64.NO_WRAP)
        ws?.send("{\"realtimeInput\":{\"audio\":{\"data\":\"$b64\",\"mimeType\":\"audio/pcm;rate=16000\"}}}")
    }

    /** The mic was let go (hold to talk): Google answers now instead of waiting for silence. */
    fun endAudio() {
        if (!ready || stopped) return
        ws?.send("{\"realtimeInput\":{\"audioStreamEnd\":true}}")
    }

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
        ws?.send(
            JSONObject().put(
                "clientContent", JSONObject()
                    .put("turns", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", note)))))
                    .put("turnComplete", false),
            ).toString(),
        )
    }

    private fun resetTurnChecks() {
        wroteSinceUser = false
        lookingUp = false
        claimSent = false
        languageSent = false
        numbersSent = false
        queryAnswered = false
        needsSpeech = false
        silentFinished = false
        heldText.setLength(0)
        heldAudio.clear()
        heldNewTurn = false
        mealGuard.nextTurn()
        mealAnswered = false
        mealPrompted = false
        synchronized(failed) { failed.clear() }
    }

    /** Typed input (the evals): the same as speaking it, without the audio. */
    fun sendText(text: String) {
        newSentence()
        youText.append(text)
        noteWords()
        youNewTurn = false
        TestLog.d("typed: $text")
        note(text, turnComplete = true, fromApp = false)
    }

    private fun note(text: String, turnComplete: Boolean, fromApp: Boolean = true) {
        ws?.send(
            JSONObject().put(
                "clientContent", JSONObject()
                    .put("turns", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", text)))))
                    .put("turnComplete", turnComplete),
            ).toString(),
        )
    }

    fun stop() {
        stopped = true
        ws?.close(1000, "bye")
        ws = null
    }

    private inner class Listener(private val resume: String?) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send(setupJson(resume))
        }

        override fun onMessage(webSocket: WebSocket, text: String) = handle(webSocket, text)

        override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) = handle(webSocket, bytes.utf8())

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (webSocket !== ws) return
            TestLog.d("closed $code $reason")
            ended("Closed ($code) ${reason.ifBlank { "" }}".trim())
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (webSocket !== ws) return
            TestLog.d("failure ${response?.code} ${t.message}")
            ended("Connection failed: ${response?.code ?: ""} ${t.message ?: t.javaClass.simpleName}".trim())
        }
    }

    private fun ended(reason: String) {
        ready = false
        if (stopped) return
        val h = handle
        if (h != null && reconnects < 5) {
            reconnects++
            connect(h)
        } else {
            events.ended(reason)
        }
    }

    private var geminiSpoke = false

    /** Logcat cuts a line at about 4,000 characters: long tool results go out in parts. */
    private fun logLong(msg: String) {
        if (msg.length <= 3500) { TestLog.d(msg); return }
        msg.chunked(3500).forEachIndexed { i, part -> TestLog.d((if (i == 0) "" else "  …${i + 1}: ") + part) }
    }

    private fun handle(socket: WebSocket, text: String) {
        val msg = runCatching { JSONObject(text) }.getOrNull() ?: return
        msg.optJSONObject("usageMetadata")?.let { u ->
            u.optInt("totalTokenCount", -1).takeIf { it >= 0 }?.let {
                events.tokens(it)
                lastTotal = u.optInt("totalTokenCount")
                lastUsage = "total ${u.optInt("totalTokenCount")} prompt ${u.optInt("promptTokenCount")} response ${u.optInt("responseTokenCount")} tool ${u.optInt("toolUsePromptTokenCount")}" +
                    " | in ${byKind(u.optJSONArray("promptTokensDetails"))} out ${byKind(u.optJSONArray("responseTokensDetails"))}"
            }
        }

        if (msg.has("setupComplete")) {
            ready = true
            reconnects = 0
            TestLog.d("setup complete in ${SystemClock.elapsedRealtime() - connectAt} ms")
            events.status("Listening")
            events.ready()
            return
        }
        msg.optJSONObject("goAway")?.let {
            // The ~10-minute connection limit is close: move to a fresh connection now.
            TestLog.d("goAway ${it.optString("timeLeft")}")
            val h = handle
            if (h != null && !stopped) {
                val old = socket
                connect(h)
                old.close(1000, "moving")
            }
            return
        }
        msg.optJSONObject("sessionResumptionUpdate")?.let {
            if (it.optBoolean("resumable") && it.optString("newHandle").isNotEmpty()) handle = it.optString("newHandle")
            return
        }
        msg.optJSONObject("voiceActivity")?.let {
            TestLog.d("voice ${it.optString("type").ifEmpty { it.toString() }}")
            spokeSince = true
            if (it.optString("type") == "ACTIVITY_END") serverEndAt = SystemClock.elapsedRealtime()
        }
        msg.optJSONObject("toolCall")?.let { tc ->
            toolInModelTurn = true
            val alone = synchronized(this) { ++pendingTools == 1 }
            // Decided here, in the order Google sent it: the end of this turn can overtake the thread below.
            val wordsDueAfter = synchronized(this) {
                if (youNewTurn && spokeSince) utterance
                else { actedAt = SystemClock.elapsedRealtime(); spokeSince = false; null }
            }
            // Off the socket thread: a web search can take seconds, and audio must keep flowing.
            Thread {
            if (wordsDueAfter != null) {
                awaitWords(wordsDueAfter)
                actedAt = SystemClock.elapsedRealtime()
                spokeSince = false
            }
            val calls = tc.optJSONArray("functionCalls") ?: JSONArray()
            val responses = JSONArray()
            val failedBefore = synchronized(failed) { failed.toList() }
            var looked = false
            for (i in 0 until calls.length()) {
                val c = calls.getJSONObject(i)
                val tool = c.optString("name")
                val (name, args) = Brain.resolve(tool, c.optJSONObject("args") ?: JSONObject())
                val result = runCatching { runTool(name, args) }
                    .getOrElse { JSONObject().put("error", it.message ?: "failed") }
                mealGuard.result(name, result)
                if (name in QUERY_TOOLS) queryAnswered = true
                // What you asked for is so, whether this call did it, an earlier one did, or you said no.
                val settled = isWrite(name, result) || Brain.alreadyDone(name, result) ||
                    name in Brain.WRITES && result.optBoolean("ok") && TalkBackRules.isRefusal(youText.toString())
                if (settled) synchronized(failed) {
                    // Only what the answer before this one refused can have been tried again.
                    if (failed.removeAll { it in failedBefore && it.retriedBy(name, args) } && failed.isEmpty()) needsSpeech = false
                }
                if (result.has("error")) synchronized(failed) { failed += Failed(name, args, result.optString("error")) }
                if (result.optBoolean("needs_answer") || result.optBoolean("needs_confirmation") || result.has("error") ||
                    (result.optJSONArray("problems")?.length() ?: 0) > 0 ||
                    (result.has("changed") && !result.optBoolean("changed") && result.optString("say").isNotBlank() && !settled && !wroteSinceUser)) {
                    needsSpeech = true
                }
                if (settled) {
                    wroteSinceUser = true
                    standing = result.optString("say").ifBlank { null }
                    asked = false
                    undid = name == "undo"
                }
                if (name !in Brain.WRITES && name !in QUERY_TOOLS) looked = true
                if (result.optString("resolved_as", name) == "log" &&
                    (result.optBoolean("needs_answer") || result.optBoolean("ok"))) mealAnswered = true
                synchronized(evidence) { evidence.append('\n').append(result.toString()) }
                events.tool(name, args, result)
                logLong("tool $name $args -> $result")
                responses.put(JSONObject().put("id", c.optString("id")).put("name", tool).put("response", Brain.forModel(result)))
            }
            // Looked up here or in an answer still on its way back: what it was for comes next.
            if (looked) lookingUp = true else if (alone) lookingUp = false
            // Talk back off: a saved change needs no model audio. Close the turn as soon as the
            // last save lands; Gemini may send no final turn at all when it has nothing to say.
            var closeSilently = false
            // A save with Talk back off needs no reply at all; anything else is said once Gemini has
            // finished its sentence, not over it. This sits beside the answer, not inside it.
            // Every answer that isn't silent gets a reply of its own, so only the last one may ask for it.
            // One step, so of two that finish together exactly one is the last.
            synchronized(this) {
                val last = --pendingTools == 0
                closeSilently = last && TalkBackRules.isSilent(talkBack, allSaved, queryAnswered, needsSpeech)
                if (closeSilently) silentFinished = true
                for (i in 0 until responses.length()) responses.getJSONObject(i).put("scheduling",
                    if (last && !closeSilently && i == responses.length() - 1) "WHEN_IDLE" else "SILENT")
                socket.send(JSONObject().put("toolResponse", JSONObject().put("functionResponses", responses)).toString())
            }
            if (closeSilently) events.silentSaved()
            }.start()
            return
        }
        msg.optJSONObject("toolCallCancellation")?.let {
            TestLog.d("tool cancelled ${it.optJSONArray("ids")}")
            return
        }
        val sc = msg.optJSONObject("serverContent") ?: return
        sc.optJSONObject("groundingMetadata")?.let { g ->
            TestLog.d("searched: ${g.optJSONArray("webSearchQueries")} sources ${g.optJSONArray("groundingChunks")?.length() ?: 0}")
            events.searched(g.optJSONArray("webSearchQueries")?.let { a -> (0 until a.length()).joinToString(" · ") { a.optString(it) } } ?: "")
        }

        sc.optJSONObject("inputTranscription")?.optString("text")?.takeIf { it.isNotEmpty() }?.let {
            synchronized(this) {
                val fresh = youNewTurn && !stillThatSentence()
                if (fresh) { newSentence(); youNewTurn = false }
                youText.append(it)
                noteWords()
                TestLog.d("heard${if (fresh) " (new sentence)" else ""}: \"$it\"")
                wordless = false
                events.you(it, fresh)
            }
        }
        // A plain meal report must reach the log tool first: don't play chatter or guesses before it does.
        val mealReportWaiting = !mealAnswered && !mealPrompted && Tools.isMealReport(youText.toString())
        val withheld = (sc.has("outputTranscription") || sc.has("modelTurn")) &&
            (mealGuard.hold(youText.toString()) || mealReportWaiting)
        // Talk back off (default): a saved change is not spoken; only answers, questions and clarifications are.
        val silentNow = TalkBackRules.isSilent(talkBack, allSaved, queryAnswered, needsSpeech)
        val dayGiven = !claimSent && !allSaved && !queryAnswered && !needsSpeech && TalkBackRules.namesADay(youText.toString())
        val holdNow = dayGiven || TalkBackRules.holds(talkBack, allSaved, queryAnswered, needsSpeech, TalkBackRules.isCommand(youText.toString()))
        if (silentNow) {
            heldText.setLength(0)
            heldAudio.clear()
        } else if (!holdNow && (heldText.isNotEmpty() || heldAudio.isNotEmpty())) {
            flushHeld()
        }
        if (!withheld) sc.optJSONObject("outputTranscription")?.optString("text")?.takeIf { it.isNotEmpty() }?.let {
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
        if (!withheld) sc.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
            for (i in 0 until parts.length()) {
                val data = parts.getJSONObject(i).optJSONObject("inlineData")?.optString("data") ?: continue
                if (silentNow) continue
                if (holdNow) {
                    val pcm = Base64.decode(data, Base64.DEFAULT)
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
                val pcm = Base64.decode(data, Base64.DEFAULT)
                replyReceived += pcm.size
                synchronized(marks) { marks.add(replyReceived to geminiText.length) }
                if (!muteTurn) audio()?.play(pcm)
            }
        }
        if (sc.optBoolean("interrupted")) {
            TestLog.d("interrupted (you cut in) after gemini said: ${geminiText.toString().takeLast(60)}")
            audio()?.flush()
            muteTurn = false
            events.status("Listening (you cut in)")
        }
        if (sc.optBoolean("turnComplete")) {
            var droppedReply = ""
            // "Yes" or "thanks" after a save, the same thing again, or "never mind": there is nothing to do and nothing to say.
            val nod = !talkBack && (needsNothing() || confirms())
            val over = !talkBack && !wroteSinceUser && !needsSpeech && (nod || TalkBackRules.isRefusal(youText.toString()))
            val finalReply = !toolInModelTurn && synchronized(this) { pendingTools == 0 }
            // You said what and which day: a question first is one too many. Asked again, it is asked out loud.
            val needless = dayGiven && finalReply && heldText.contains('?')
            if (heldText.isNotEmpty() || heldAudio.isNotEmpty()) {
                val held = heldText.toString().trim()
                when (if (nod && over || needless) TalkBackRules.Held.DROP else if (talkBack) TalkBackRules.Held.SPEAK else TalkBackRules.held(held, talkBack, allSaved, queryAnswered, needsSpeech)) {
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
            TestLog.d("turn done | you: ${youText.toString().trim()} | gemini: ${reply.ifEmpty { if (droppedReply.isNotEmpty()) "(held, not spoken)" else "(no words, tool call)" }}")
            geminiSpoke = false
            processed += lastTotal
            TestLog.d("tokens: $lastUsage | session so far $processed")
            events.processed(processed)
            toolInModelTurn = false
            // A single spoken answer can span a tool boundary. Its second half may
            // replay the unverified setup question even after a successful lookup.
            if (sc.optBoolean("interrupted")) mealGuard.interrupted()
            if (finalReply && reply.isNotEmpty()) { answered = true; if (reply.contains('?')) asked = true }
            if (finalReply && over && reply.isEmpty()) {
                events.silentSaved()
            } else if (needless) {
                claimSent = true
                TestLog.d("day check: \"$droppedReply\" was not played; a day is enough")
                note(
                    "[Note from the app, not spoken by the user: your question was not played. A day is enough. If they said what and " +
                        "which day, save it now as they said it with the right tool, with no time: don't look it up. If they didn't, ask again.]",
                    turnComplete = true,
                )
            } else if (finalReply && droppedReply.isNotEmpty() && claimSent) {
                if (Claims.soundsSaved(droppedReply)) {
                    TestLog.d("talk back check: still nothing done; saying so on screen")
                    events.nothingDone()
                } else events.idle("")
            } else if (finalReply && droppedReply.isNotEmpty()) {
                // Talk back kept an unrequested statement quiet: make sure the action really happened.
                claimSent = true
                TestLog.d("talk back check: \"$droppedReply\" was not played; asking it to act now")
                events.claimCaught(droppedReply)
                note(
                    "[Note from the app, not spoken by the user: that reply was not played because ${if (wroteSinceUser) "what you looked up hasn't been used" else "nothing was saved in Meru"} " +
                        "for this request. ${standing?.let { "Meru still has this from before: \"$it\" If they want that different, change it with its tool. " } ?: ""}" +
                        "If the user asked for it, do it now with the right tool${TalkBackRules.rightTool(youText.toString())}. If no tool can do it, tell them plainly it wasn't done.]",
                    turnComplete = true,
                )
            } else if (finalReply && mealGuard.retry()) {
                mealPrompted = true
                TestLog.d("meal check: withheld unverified setup reply")
                note("[App: Your reply was not played. Verify the requested habit with find. If checked, say only that it is already done today. Do not create or change anything.]", turnComplete = true)
            } else if (finalReply) {
                val correction = if (claimCheck && !wroteSinceUser && !mealPrompted && !sc.optBoolean("interrupted"))
                    Tools.mealCorrection(youText.toString(), reply, mealAnswered) else null
                if (correction != null) {
                    // At most one correction per utterance, even if the model repeats its question.
                    mealPrompted = true
                    TestLog.d("meal check: $correction")
                    note("[Note from the app, not spoken by the user: $correction]", turnComplete = true)
                } else if (latinOnly && !languageSent && OTHER_SCRIPT.containsMatchIn(reply)) {
                    languageSent = true
                    TestLog.d("language check: reply not in the user's language; asking it to say it again")
                    note("[Note from the app, not spoken by the user: you replied in another language. The user doesn't speak it. Say that again in the user's language, the one in your instructions.]", turnComplete = true)
                } else if (claimCheck && !wroteSinceUser && !claimSent && Claims.found(reply)) {
                    // It said it changed something; nothing did. Make it fix that out loud.
                    claimSent = true
                    TestLog.d("claim check: \"$reply\" but nothing was saved; asking it to correct")
                    events.claimCaught(reply)
                    note(
                        "[Note from the app, not spoken by the user: you said something was changed, but nothing was saved in Meru " +
                            "for this request. If the user asked for it, do it now with the right tool. If no tool can do it, tell them plainly it wasn't done.]",
                        turnComplete = true,
                    )
                } else if (numberCheck && !numbersSent && reply.isNotEmpty() && !reply.endsWith("?") &&
                    Numbers.unbacked(reply, synchronized(evidence) { evidence.toString() } + "\n" + youText).isNotEmpty()) {
                    // A number with no source: an estimate, a sum it did itself, or a slip. Make it say only Meru's.
                    numbersSent = true
                    val bad = Numbers.unbacked(reply, synchronized(evidence) { evidence.toString() } + "\n" + youText)
                    TestLog.d("number check: ${bad.joinToString()} in \"$reply\" has no source; asking it to correct")
                    note(
                        "[Note from the app, not spoken by the user: you said ${bad.joinToString(", ")}, which isn't in anything Meru gave you " +
                            "or the user said. Correct it now, using only numbers and times from Meru's answers (ask report if you need one). " +
                            "If Meru doesn't have it, say you don't know.]",
                        turnComplete = true,
                    )
                } else {
                    val silentNowDone = TalkBackRules.isSilent(talkBack, allSaved, queryAnswered, needsSpeech)
                    if (!silentNowDone || !silentFinished) events.idle(reply)
                }
            }
            awaitingFirstAudio = true
            muteTurn = false
            // A tool call is part of the user's turn. Keep its last-word timestamp
            // until the audible response so latency includes the lookup and write.
            if (finalReply) { turnEndedAt = SystemClock.elapsedRealtime(); spokeSince = false }
            youNewTurn = true
            geminiNewTurn = true
            events.status("Listening")
        }
    }

    /** Tools whose result answers a question from the user, so it must be heard. */
    private val QUERY_TOOLS = setOf("report", "get_today", "get_stats", "web_search", "read_page")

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

    private companion object {
        /** How long after an action the rest of its sentence may still arrive. */
        const val LATE_WORDS_MS = 3000L
        /** How long an action waits for the words it came from. */
        const val WORDS_WAIT_MS = 1000
        /** Scripts other than Latin letters: CJK, Japanese, Korean, Indian, Cyrillic, Arabic, Thai. */
        val OTHER_SCRIPT = Regex("[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}\\p{IsHangul}\\p{IsDevanagari}\\p{IsBengali}\\p{IsTamil}\\p{IsTelugu}\\p{IsKannada}\\p{IsCyrillic}\\p{IsArabic}\\p{IsThai}]")
    }
}

private val CLOCK = Regex("""\b(\d{1,2})(?::(\d{2}))?(?:\s*([ap])\.?\s?m\b\.?)?""", RegexOption.IGNORE_CASE)

/** The text without its times, and each time as minutes of the day. "1:00" with no am or pm can be either. */
private fun clocks(text: String): Pair<String, List<Set<Int>>> {
    val times = mutableListOf<Set<Int>>()
    val rest = CLOCK.replace(text) { m ->
        val (h, min, half) = m.destructured
        if (min.isEmpty() && half.isEmpty()) return@replace m.value
        val hour = h.toInt()
        val hours = when {
            half.equals("a", true) -> setOf(hour % 12)
            half.equals("p", true) -> setOf(hour % 12 + 12)
            hour in 1..12 -> setOf(hour % 12, hour % 12 + 12)
            else -> setOf(hour)
        }
        times += hours.map { it * 60 + (min.toIntOrNull() ?: 0) }.toSet()
        " "
    }
    return rest to times
}

/** Only the words: "Lunch, at 1:00." and "lunch at 1:00" are the same sentence. */
private fun plain(text: String) = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.joinToString(" ")

/** When talk back is off (the default), decide what is heard and what is saved quietly. */
internal object TalkBackRules {
    enum class Held { SILENT, SPEAK, DROP }

    private val QUESTION_START = Regex("""^(what|when|where|who|which|why|how|do|does|did|is|are|was|were|can|could|will|would|should|have|has|tell me|show me|give me|find|look up|look for|search|list)\b""")
    private val FAILURE_WORDS = Regex("""\b(can't|cannot|couldn't|unable|failed|fail|not found|no such|don't have|do not have|doesn't have|isn't|wasn't|didn't|error|sorry)\b""")

    /** A request, not a question: "add water", "pause Run", "I had lunch", "Yes". */
    fun isCommand(text: String): Boolean {
        val t = text.trim().lowercase()
        if (t.isEmpty() || t.endsWith("?") || t.endsWith("？")) return false
        return !QUESTION_START.containsMatchIn(t)
    }

    private val REFUSAL = Regex("""^(no|nope|nah|no thanks|no thank you|cancel|cancel that|never mind|nevermind|forget it|leave it)$""")

    private const val NOD = "(yes|yeah|yep|yup|ok|okay|all right|alright|right|that's right|correct|sure|good|great|perfect|nice|cool|thanks|thank you|thanks a lot)"
    private val NODS = Regex("^$NOD([,.! ]+($NOD|meru|please))*$")

    /** Words that ask for nothing by themselves. */
    val FILLER = setOf("it", "that", "this", "was", "is", "s", "the", "a", "an", "i", "had", "have", "my", "for", "at", "and", "so", "yes", "yeah", "yep", "ok", "okay", "right")

    private val LOG_ONLY = Regex("""\b(just|only) (log|record|save)\b""")

    /** For the few words whose action is easily missed: which one it is. */
    fun rightTool(words: String) = if (LOG_ONLY.containsMatchIn(words.lowercase())) ": log with kind reply and choice log" else ""

    private val ADD = Regex("""\b(add|put|create|schedule|book|set up|plan|remind)\b""")
    private val DAY = Regex("""\b(today|tonight|tomorrow|(mon|tues|wednes|thurs|fri|satur|sun)day|\d{1,2}(st|nd|rd|th))\b""")

    /** "Add a match on Saturday": what and when are both said, so there is nothing to ask first. */
    fun namesADay(words: String) = isCommand(words) && words.lowercase().let { ADD.containsMatchIn(it) && DAY.containsMatchIn(it) }

    /** "Yes", "okay, thanks": an answer to a question, or nothing at all if none was asked. */
    fun isNod(text: String): Boolean = NODS.matches(text.trim().trimEnd('.', '!', ',').lowercase())

    /** "No", "never mind": nothing happens, and that is what they asked for. */
    fun isRefusal(text: String): Boolean = REFUSAL.matches(text.trim().trimEnd('.', '!', ',').lowercase())

    /** A clarification or an error the user must hear. */
    fun looksLikeFailure(text: String): Boolean = FAILURE_WORDS.containsMatchIn(text.lowercase())

    /** A real change, no talk back and no question to answer: save silently. */
    fun isSilent(talkBack: Boolean, wrote: Boolean, queried: Boolean, needsSpeech: Boolean): Boolean =
        !talkBack && wrote && !queried && !needsSpeech

    /** Hold a command's reply while a tool decides whether it was a save, a question or just chatter. */
    fun holds(talkBack: Boolean, wrote: Boolean, queried: Boolean, needsSpeech: Boolean, command: Boolean): Boolean =
        !talkBack && !wrote && !queried && !needsSpeech && command

    fun held(text: String, talkBack: Boolean, wrote: Boolean, queried: Boolean, needsSpeech: Boolean): Held = when {
        isSilent(talkBack, wrote, queried, needsSpeech) -> Held.SILENT
        queried || needsSpeech || text.contains('?') || text.contains('？') || looksLikeFailure(text) -> Held.SPEAK
        else -> Held.DROP
    }
}
