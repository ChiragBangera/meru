package com.chiraglabs.meru.live

import android.os.SystemClock
import org.json.JSONObject

/** Sentence identity, the actual transcript and the existing late-transcription window.
 * The socket thread and the waiting action use the same session monitor as before. */
internal enum class Quiet { UNFINISHED, NOT_FOR_ME }

/** Some of your words as the screen should show them. [fresh]: they begin a new sentence. */
internal class HeardWords(val text: String, val fresh: Boolean)

internal class TurnEvidence(
    initial: String,
    private val audio: () -> CallAudio?,
    private val lock: Any,
    private val stopped: () -> Boolean,
    private val newSentence: () -> Unit,
    /** More of a sentence that was left unfinished: it is judged afresh, with all its words. */
    private val joined: () -> Unit,
) {
    /** What backs a number: the instructions (brief, date), every action result, the user's words. */
    private val evidence = StringBuilder(initial)
    private val start = initial.length
    /** The last sentence that was saved and when: the same words again at once ask for nothing new. */
    private var savedWords = ""
    private var savedWordsAt = 0L
    @Volatile var repeated = false
        private set
    @Volatile private var youNewTurn = true
    /** Counts the things you said: every action one sentence led to carries the same number. */
    @Volatile var utterance = 0
        private set
    /** Counts the times you began to speak, also when that only went on with a sentence. */
    @Volatile private var arrived = 0
    /** Where the words of the last time you spoke begin; past zero when they went on with an unfinished sentence. */
    private var turnFrom = 0
    /** Until then, what is said next belongs to the unfinished sentence. Zero: there is none. */
    private var joinUntil = 0L
    /** What is still arriving wasn't meant for Meru. */
    private var ignoring = false
    /** Gemini did nothing at all with the last words. Unless an action follows after all, they weren't for Meru. */
    private var doubtful = false
    /** Judged before the words themselves came. */
    private var early: Quiet? = null
    private var earlyAt = 0L
    /** When somebody began to speak again after words that were judged and are still on their way (0: nobody). */
    private var againAt = 0L
    private var spoken = false
    /** The time Meru gave last: that, and not every minute of a long call, may be read out. */
    @Volatile var now = ""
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
        val current = own().trim()
        if (utterance == 0 && current.isEmpty()) emptyList() else pastUser.map { it.words } + current
    }

    /** The sentences a change to an event may be based on: this one, and the ones before it that Live's own questions followed. */
    fun counts(): List<String> = synchronized(pastUser) {
        val current = own().trim()
        if (utterance == 0 && current.isEmpty()) emptyList() else pastUser.takeLastWhile { it.asked }.map { it.words } + current
    }

    /** Live asked something about sentence [about]. They may have answered before it finished asking. */
    fun questioned(about: Int = utterance) = synchronized(pastUser) {
        if (about == utterance) asked = true else pastUser.lastOrNull { it.id == about }?.asked = true
    }

    private fun rememberUser() = synchronized(pastUser) {
        own().trim().takeIf { it.isNotEmpty() }?.let {
            told(it)
            pastUser.addLast(Said(utterance, it, asked)); while (pastUser.size > 3) pastUser.removeFirst()
        }
        asked = false
    }

    /** "Hmm, let me think", and then "yes" to Live's question: the answer is a sentence of its own. */
    private fun own(): String {
        val all = youText.toString()
        if (turnFrom !in 1 until all.length || pastUser.lastOrNull()?.asked != true) return all
        val then = all.substring(turnFrom).trim()
        val answers = ANSWER.matches(then) || TalkBackRules.isNod(then) || TalkBackRules.isRefusal(then)
        return if (answers && THINKING.matches(all.substring(0, turnFrom).trim())) then else all
    }

    val current: String get() = synchronized(pastUser) { own() }
    fun result(result: JSONObject) = told(result.toString())
    fun told(text: String) = synchronized(evidence) {
        evidence.append('\n').append(text)
        // A call can last for hours: what was said in the first of them no longer backs anything.
        if (evidence.length > start + KEPT * 2) evidence.delete(start, evidence.length - KEPT)
        Unit
    }
    fun forNumbers() = synchronized(evidence) { evidence.toString() } + "\n" + youText + "\n" + now
    fun undone() { savedWords = ""; repeated = false }
    /**
     * Google noticed your voice. Words that were judged before they came can still be on their way when
     * somebody speaks again. Once that is over too, what comes is new.
     */
    fun activity(begins: Boolean) {
        if (!begins) anew()
        else if (early != null) againAt = SystemClock.elapsedRealtime()
        else if (ignoring) youNewTurn = true
        spokeSince = true
    }

    /** What comes from here on is not what was judged. */
    private fun anew() {
        if (againAt == 0L) return
        againAt = 0L
        early = null
        if (ignoring) youNewTurn = true
    }
    fun finished() { spokeSince = false }
    fun nextInput() { youNewTurn = true }

    /** Null: these words aren't for Meru, and leave no trace. */
    fun input(text: String): HeardWords? {
        val at = SystemClock.elapsedRealtime()
        if (at - againAt >= FIRST_WORDS_MS) anew()
        val why = early?.takeIf { at - earlyAt < LATE_WORDS_MS }
        if (!youNewTurn || why == null && stillThatSentence()) {
            if (ignoring) return null
            return add(text, false)
        }
        early = null
        youNewTurn = false
        if (why == Quiet.NOT_FOR_ME) {
            // An empty sentence of its own: nothing is judged by the one before. Half a sentence goes on waiting.
            if (joinUntil <= at) newSentence()
            arrived++
            ignoring = true
            settle(at)
            return null
        }
        ignoring = false
        spoken = true
        if (doubtful) forget(at)
        val goesOn = joinUntil > at
        joinUntil = 0L
        if (goesOn) {
            joined()
            if (youText.isNotEmpty() && !youText.last().isWhitespace()) youText.append(' ')
            turnFrom = youText.length
            actedAt = 0L
        } else newSentence()
        arrived++
        return add(if (goesOn) " ${text.trimStart()}" else text, !goesOn).also {
            if (why == Quiet.UNFINISHED) { joinUntil = at + JOIN_MS; settle(at) }
        }
    }

    private fun add(text: String, fresh: Boolean): HeardWords {
        youText.append(if (youText.isNotEmpty() && youText.last().isWhitespace()) text.trimStart() else text)
        noteWords()
        TestLog.d("heard${if (fresh) " (new sentence)" else ""}: \"$text\"")
        return HeardWords(text, fresh)
    }

    /** Nothing is due for what was just said: the sentence isn't finished, or it wasn't for Meru. */
    fun hush(why: Quiet) {
        val at = SystemClock.elapsedRealtime()
        // As in [actionRequested]: the words this is about are still on their way.
        if (youNewTurn && spokeSince) { early = why; earlyAt = at; againAt = 0L; return }
        // Said a second time, or about a sentence that has already led to something.
        if (youNewTurn && !doubtful && (ignoring || joinUntil > at || actedAt > 0)) return
        if (why == Quiet.NOT_FOR_ME) { forget(at); ignoring = true }
        else { doubtful = false; joinUntil = at + JOIN_MS }
        settle(at)
    }

    /** Gemini neither said nor did anything with your last words. False: there are none it could have missed. */
    fun doubt(): Boolean {
        if (!spoken || youNewTurn || ignoring || youText.substring(maxOf(turnFrom, joinedAt).coerceAtMost(youText.length)).isBlank()) return false
        doubtful = true
        return true
    }

    /** The connection broke in the middle of a sentence: the rest of it comes over the next one. */
    fun broken() {
        if (!youNewTurn && spoken && !ignoring && actedAt == 0L && youText.isNotBlank()) joinUntil = SystemClock.elapsedRealtime() + JOIN_MS
        youNewTurn = true
        spokeSince = false
    }

    private fun settle(at: Long) { actedAt = at; spokeSince = false; joinedAt = youText.length }

    private fun forget(at: Long) {
        youText.setLength(maxOf(turnFrom, joinedAt).coerceAtMost(youText.length))
        doubtful = false
        if (turnFrom > 0) joinUntil = at + JOIN_MS
    }

    fun typed(text: String) {
        youText.append(text)
        noteWords()
        youNewTurn = false
        spoken = false
    }

    /** The words that ask for what Gemini does now haven't come yet. */
    val wordsDue get() = youNewTurn && spokeSince

    fun actionRequested(): Int? {
        if (wordsDue) return arrived
        acted()
        return null
    }

    fun acted() { doubtful = false; joinUntil = 0L; settle(SystemClock.elapsedRealtime()) }

    fun begin(wroteSinceUser: Boolean, undid: Boolean, resetTurnChecks: () -> Unit) {
        if (doubtful) forget(0L)
        rememberUser()
        if (wroteSinceUser) {
            savedWords = if (undid) "" else plain(youText.toString())
            savedWordsAt = actedAt
        }
        repeated = false
        youText.setLength(0)
        joinedAt = 0
        turnFrom = 0
        joinUntil = 0L
        ignoring = false
        doubtful = false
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
        while (arrived == before && !stopped() && !asksForIt(joined()) && waited < WORDS_WAIT_MS) { Thread.sleep(20); waited += 20 }
        synchronized(lock) {
            if (arrived != before) return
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
        /** A whole answer, and nothing else: "yes, do that". */
        val ANSWER = Regex("""^(yes|yeah|yep|yup|sure|ok|okay|go ahead|(please )?do (it|that)|set (it|that))([,. !]+(please|sure|do (it|that)|set (it|that)|go ahead))*[,. !]*$""", RegexOption.IGNORE_CASE)
        /** Only the sound of thinking. "I'm not" is half of an answer itself. */
        val THINKING = Regex("""^(([hu]+m+|m+|uh+|er+m*|ah+|oh|well|so|wait|hang on|hold on|one (moment|second|sec|minute)|(just )?a (moment|second|sec|minute)|give me a (moment|second|sec|minute)|let me (think|see|check|have a look)|let's see)[,. !…]*)+$""", RegexOption.IGNORE_CASE)
        /** How long after an action the rest of its sentence may still arrive. */
        const val LATE_WORDS_MS = 3000L
        /** Google never has the first words of a sentence sooner than this: 1.2 s was the least in a hundred. */
        const val FIRST_WORDS_MS = 1000L
        /** How long an action waits for the words it came from. */
        const val WORDS_WAIT_MS = 1000
        /** How long an unfinished sentence waits for its other half. */
        const val JOIN_MS = 120_000L
        /** How much of what was said and answered is kept, in characters. */
        const val KEPT = 30_000
    }
}

internal fun plain(text: String) = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.joinToString(" ")
