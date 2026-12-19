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
    fun heard(): List<String> = synchronized(pastUser) { pastUser.toList() + youText.toString().trim() }.filter { it.isNotBlank() }

    private fun rememberUser() = synchronized(pastUser) {
        youText.toString().trim().takeIf { it.isNotEmpty() }?.let {
            synchronized(evidence) { evidence.append('\n').append(it) }
            pastUser.addLast(it); while (pastUser.size > 3) pastUser.removeFirst()
        }
    }
    private val geminiText = StringBuilder()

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
    }

    /** Typed input (the evals): the same as speaking it, without the audio. */
    fun sendText(text: String) {
        rememberUser()
        youText.setLength(0); youText.append(text)
        youNewTurn = false
        resetTurnChecks()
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
                lastUsage = "total ${u.optInt("totalTokenCount")} prompt ${u.optInt("promptTokenCount")} response ${u.optInt("responseTokenCount")} tool ${u.optInt("toolUsePromptTokenCount")}"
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
            if (it.optString("type") == "ACTIVITY_END") serverEndAt = SystemClock.elapsedRealtime()
        }
        msg.optJSONObject("toolCall")?.let { tc ->
            toolInModelTurn = true
            synchronized(this) { pendingTools++ }
            // Off the socket thread: a web search can take seconds, and audio must keep flowing.
            Thread {
            val calls = tc.optJSONArray("functionCalls") ?: JSONArray()
            val responses = JSONArray()
            for (i in 0 until calls.length()) {
                val c = calls.getJSONObject(i)
                val name = c.optString("name")
                val args = c.optJSONObject("args") ?: JSONObject()
                val result = runCatching { runTool(name, args) }
                    .getOrElse { JSONObject().put("error", it.message ?: "failed") }
                mealGuard.result(name, result)
                if (name in QUERY_TOOLS) queryAnswered = true
                if (result.optBoolean("needs_answer") || result.optBoolean("needs_confirmation") || result.has("error") ||
                    (result.optJSONArray("problems")?.length() ?: 0) > 0 ||
                    (result.has("changed") && !result.optBoolean("changed") && result.optString("say").isNotBlank() && !wroteSinceUser)) {
                    needsSpeech = true
                }
                if (isWrite(name, result)) wroteSinceUser = true
                if (result.optString("resolved_as", name) == "log" &&
                    (result.optBoolean("needs_answer") || result.optBoolean("ok"))) mealAnswered = true
                synchronized(evidence) { evidence.append('\n').append(result.toString()) }
                events.tool(name, args, result)
                logLong("tool $name $args -> $result")
                responses.put(
                    JSONObject().put("id", c.optString("id")).put("name", name)
                        // Say it once Gemini has finished its sentence, not over it.
                        .put("response", JSONObject(result.toString()).put("scheduling", "WHEN_IDLE")),
                )
            }
            // Talk back off: a saved change needs no model audio. Close the turn as soon as the
            // save lands; Gemini may send no final turn at all when it has nothing to say.
            val closeSilently = TalkBackRules.isSilent(talkBack, wroteSinceUser, queryAnswered, needsSpeech)
            if (closeSilently) silentFinished = true
            socket.send(JSONObject().put("toolResponse", JSONObject().put("functionResponses", responses)).toString())
            synchronized(this) { pendingTools-- }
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
            if (youNewTurn) { rememberUser(); youText.setLength(0); resetTurnChecks() }
            youText.append(it)
            events.you(it, youNewTurn)
            youNewTurn = false
        }
        // A plain meal report must reach the log tool first: don't play chatter or guesses before it does.
        val mealReportWaiting = !mealAnswered && !mealPrompted && Tools.isMealReport(youText.toString())
        val withheld = (sc.has("outputTranscription") || sc.has("modelTurn")) &&
            (mealGuard.hold(youText.toString()) || mealReportWaiting)
        // Talk back off (default): a saved change is not spoken; only answers, questions and clarifications are.
        val silentNow = TalkBackRules.isSilent(talkBack, wroteSinceUser, queryAnswered, needsSpeech)
        val holdNow = TalkBackRules.holds(talkBack, wroteSinceUser, queryAnswered, needsSpeech, TalkBackRules.isCommand(youText.toString()))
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
            if (heldText.isNotEmpty() || heldAudio.isNotEmpty()) {
                val held = heldText.toString().trim()
                when (TalkBackRules.held(held, talkBack, wroteSinceUser, queryAnswered, needsSpeech)) {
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
            val finalReply = !toolInModelTurn && synchronized(this) { pendingTools == 0 }
            toolInModelTurn = false
            // A single spoken answer can span a tool boundary. Its second half may
            // replay the unverified setup question even after a successful lookup.
            if (sc.optBoolean("interrupted")) mealGuard.interrupted()
            if (finalReply && droppedReply.isNotEmpty() && !claimSent) {
                // Talk back kept an unrequested statement quiet: make sure the action really happened.
                claimSent = true
                TestLog.d("talk back check: \"$droppedReply\" was not played; asking it to act now")
                events.claimCaught(droppedReply)
                note(
                    "[Note from the app, not spoken by the user: that reply was not played because nothing was saved in Meru " +
                        "for this request. If the user asked for it, do it now with the right tool. If no tool can do it, tell them plainly it wasn't done.]",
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
                } else if (numberCheck && !numbersSent && reply.isNotEmpty() &&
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
                    val silentNowDone = TalkBackRules.isSilent(talkBack, wroteSinceUser, queryAnswered, needsSpeech)
                    if (!silentNowDone || !silentFinished) events.idle(reply)
                }
            }
            awaitingFirstAudio = true
            muteTurn = false
            // A tool call is part of the user's turn. Keep its last-word timestamp
            // until the audible response so latency includes the lookup and write.
            if (finalReply) turnEndedAt = SystemClock.elapsedRealtime()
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
        /** Scripts other than Latin letters: CJK, Japanese, Korean, Indian, Cyrillic, Arabic, Thai. */
        val OTHER_SCRIPT = Regex("[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}\\p{IsHangul}\\p{IsDevanagari}\\p{IsBengali}\\p{IsTamil}\\p{IsTelugu}\\p{IsKannada}\\p{IsCyrillic}\\p{IsArabic}\\p{IsThai}]")
    }
}

/** When talk back is off (the default), decide what is heard and what is saved quietly. */
internal object TalkBackRules {
    enum class Held { SILENT, SPEAK, DROP }

    private val QUESTION_START = Regex("""^(what|when|where|who|which|why|how|do|does|did|is|are|was|were|can|could|will|would|should|have|has|tell me|show me|give me)\b""")
    private val FAILURE_WORDS = Regex("""\b(can't|cannot|couldn't|unable|failed|fail|not found|no such|don't have|do not have|doesn't have|isn't|wasn't|didn't|error|sorry)\b""")

    /** A request, not a question: "add water", "pause Run", "I had lunch", "Yes". */
    fun isCommand(text: String): Boolean {
        val t = text.trim().lowercase()
        if (t.isEmpty() || t.endsWith("?") || t.endsWith("？")) return false
        return !QUESTION_START.containsMatchIn(t)
    }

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
