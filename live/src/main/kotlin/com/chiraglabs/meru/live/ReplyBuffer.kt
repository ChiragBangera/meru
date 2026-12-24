package com.chiraglabs.meru.live

import android.os.SystemClock

/** Per-reply media. The original audio owner plays the chunks. Only playback
 * markers are synchronized, as they are shared with the local cut-in callback. */
internal class ReplyBuffer(
    private val audio: () -> CallAudio?,
    private val events: LiveEvents,
    private val forLog: (String) -> String,
) {
    /** A command's reply waiting to see whether a tool settles it; dropped if it was only chatter. */
    private val heldText = StringBuilder()
    private val heldAudio = ArrayList<ByteArray>()
    private var heldNewTurn = false
    // Turn bookkeeping for the latency numbers.
    @Volatile private var awaitingFirstAudio = true
    @Volatile private var turnEndedAt = 0L
    @Volatile private var serverEndAt = 0L
    @Volatile private var geminiNewTurn = true

    private val geminiText = StringBuilder()

    /** The phone heard you over Gemini: go quiet now and drop the rest of this reply. */
    @Volatile private var muteTurn = false
    private val marks = ArrayList<Pair<Long, Int>>()
    private var replyReceived = 0L

    private var geminiSpoke = false

    /** How much of the reply under way they heard before they cut in. Null: nobody did. */
    @Volatile var heardPart: String? = null
        private set

    /** The words that had arrived with the audio played so far. */
    private fun heardSoFar(): String {
        val bytes = audio()?.replyHeardBytes() ?: 0L
        return geminiText.toString().take(synchronized(marks) { marks.lastOrNull { it.first <= bytes }?.second ?: 0 }).trim()
    }

    fun speechEnded() { serverEndAt = SystemClock.elapsedRealtime() }

    fun newSentence() {
        heldText.setLength(0)
        heldAudio.clear()
        heldNewTurn = false
    }

    /** Gemini chose to stay silent: whatever it says beside that isn't heard. An answer from before may play on. */
    fun hush() {
        newSentence()
        if (awaitingFirstAudio) return
        muteTurn = true
        audio()?.flush()
    }

    fun cut(): String? {
        if (muteTurn) return null
        muteTurn = true
        val heardBytes = audio()?.replyHeardBytes() ?: 0L
        audio()?.flush()
        events.status("Listening (you cut in)")
        // What you actually heard: the words that had arrived with the audio played so far.
        val said = geminiText.toString()
        val heardLen = synchronized(marks) { marks.lastOrNull { it.first <= heardBytes }?.second ?: 0 }
        val heard = said.take(heardLen).trim()
        heardPart = heard
        events.geminiCut(heard)
        TestLog.d("local barge-in: heard ${heardBytes / 48} ms of ${replyReceived / 48} ms | heard: \"${forLog(heard)}\" | not heard: \"${forLog(said.drop(heardLen).trim())}\"")
        return heard
    }

    fun accept(sc: ProviderEvent.Content, policy: TurnResults.Policy) {
        val (withheld, silentNow, _, holdNow) = policy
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
            TestLog.d("interrupted (you cut in) after gemini said: ${forLog(geminiText.toString().takeLast(60))}")
            if (heardPart == null && audio() != null) heardPart = heardSoFar()
            audio()?.flush()
            muteTurn = false
            events.status("Listening (you cut in)")
        }
    }

    val heldQuestion get() = heldText.contains('?')

    fun settle(decide: (String) -> TalkBackRules.Held): String {
        var droppedReply = ""
        if (heldText.isNotEmpty() || heldAudio.isNotEmpty()) {
            val held = heldText.toString().trim()
            when (decide(held)) {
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
        return droppedReply
    }

    fun spoken(): String = if (geminiSpoke) geminiText.toString().trim() else ""
    fun clearSpoken() { geminiSpoke = false }

    fun nextTurn(finalReply: Boolean, words: TurnEvidence) {
        awaitingFirstAudio = true
        muteTurn = false
        heardPart = null
        // A tool call is part of the user's turn. Keep its last-word timestamp
        // until the audible response so latency includes the lookup and write.
        if (finalReply) { turnEndedAt = SystemClock.elapsedRealtime(); words.finished() }
        words.nextInput()
        geminiNewTurn = true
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
