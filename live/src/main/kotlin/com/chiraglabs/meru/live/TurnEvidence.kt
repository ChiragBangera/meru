package com.chiraglabs.meru.live

import android.os.SystemClock
import org.json.JSONObject

/** Sentence identity, the actual transcript and the existing late-transcription window.
 * The socket thread and the waiting action use the same session monitor as before. */
internal class TurnEvidence(
    initial: String,
    private val audio: () -> CallAudio?,
    private val lock: Any,
    private val stopped: () -> Boolean,
    private val newSentence: () -> Unit,
) {
    /** What backs a number: the instructions (brief, date), every action result, the user's words. */
    private val evidence = StringBuilder(initial)
    /** The last sentence that was saved and when: the same words again at once ask for nothing new. */
    private var savedWords = ""
    private var savedWordsAt = 0L
    @Volatile var repeated = false
        private set
    @Volatile private var youNewTurn = true
    /** Counts the things you said: every action one sentence led to carries the same number. */
    @Volatile var utterance = 0
        private set
    /** When the last action of this sentence was asked for (0: none yet). */
    @Volatile private var actedAt = 0L
    /** Google noticed your voice since the last action or finished reply. */
    @Volatile private var spokeSince = false
    private val youText = StringBuilder()
    /** Where the words that came after the last action begin. They were joined to its sentence, and may turn out to be a new one. */
    private var joinedAt = 0
    private class Said(val id: Int, val words: String, var asked: Boolean)
    private val pastUser = ArrayDeque<Said>()
    /** Live's own question followed what is being said now. */
    private var asked = false

    /** The last slot always belongs to the current turn, even when its words are missing.
     * Removing a blank here would present a previous request as current consent. */
    fun heard(): List<String> = synchronized(pastUser) {
        val current = youText.toString().trim()
        if (utterance == 0 && current.isEmpty()) emptyList() else pastUser.map { it.words } + current
    }

    /** The sentences a change to an event may be based on: this one, and the ones before it that Live's own questions followed. */
    fun counts(): List<String> = synchronized(pastUser) {
        val current = youText.toString().trim()
        if (utterance == 0 && current.isEmpty()) emptyList() else pastUser.takeLastWhile { it.asked }.map { it.words } + current
    }

    /** Live asked something about sentence [about]. They may have answered before it finished asking. */
    fun questioned(about: Int = utterance) = synchronized(pastUser) {
        if (about == utterance) asked = true else pastUser.lastOrNull { it.id == about }?.asked = true
    }

    private fun rememberUser() = synchronized(pastUser) {
        youText.toString().trim().takeIf { it.isNotEmpty() }?.let {
            synchronized(evidence) { evidence.append('\n').append(it) }
            pastUser.addLast(Said(utterance, it, asked)); while (pastUser.size > 3) pastUser.removeFirst()
        }
        asked = false
    }

    val current: String get() = youText.toString()
    fun result(result: JSONObject) { synchronized(evidence) { evidence.append('\n').append(result.toString()) } }
    fun forNumbers() = synchronized(evidence) { evidence.toString() } + "\n" + youText
    fun undone() { savedWords = ""; repeated = false }
    fun activity() { spokeSince = true }
    fun finished() { spokeSince = false }
    fun nextInput() { youNewTurn = true }

    fun input(text: String): Boolean {
        val fresh = youNewTurn && !stillThatSentence()
        if (fresh) { newSentence(); youNewTurn = false }
        youText.append(text)
        noteWords()
        TestLog.d("heard${if (fresh) " (new sentence)" else ""}: \"$text\"")
        return fresh
    }

    fun typed(text: String) {
        youText.append(text)
        noteWords()
        youNewTurn = false
    }

    fun actionRequested(): Int? {
        if (youNewTurn && spokeSince) return utterance
        acted()
        return null
    }

    fun acted() { actedAt = SystemClock.elapsedRealtime(); spokeSince = false; joinedAt = youText.length }

    fun begin(wroteSinceUser: Boolean, undid: Boolean, resetTurnChecks: () -> Unit) {
        rememberUser()
        if (wroteSinceUser) {
            savedWords = if (undid) "" else plain(youText.toString())
            savedWordsAt = actedAt
        }
        repeated = false
        youText.setLength(0)
        joinedAt = 0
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

    /**
     * An action can overtake the words that asked for it. Never judge it by the sentence before.
     * Words already joined to that sentence that ask for this action ([asksForIt]) are the ones it came from.
     */
    fun awaitWords(before: Int, asksForIt: (String) -> Boolean) {
        fun joined() = synchronized(lock) { youText.substring(joinedAt.coerceAtMost(youText.length)) }
        var waited = 0
        while (utterance == before && !stopped() && !asksForIt(joined()) && waited < WORDS_WAIT_MS) { Thread.sleep(20); waited += 20 }
        synchronized(lock) {
            if (utterance != before) return
            val own = joined()
            if (asksForIt(own)) {
                youText.setLength(joinedAt)
                newSentence()
                youNewTurn = false
                youText.append(own)
                noteWords()
                return
            }
            TestLog.d("an action came without its words")
            newSentence()
        }
    }

    private companion object {
        /** How long after an action the rest of its sentence may still arrive. */
        const val LATE_WORDS_MS = 3000L
        /** How long an action waits for the words it came from. */
        const val WORDS_WAIT_MS = 1000
    }
}

internal fun plain(text: String) = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.joinToString(" ")
