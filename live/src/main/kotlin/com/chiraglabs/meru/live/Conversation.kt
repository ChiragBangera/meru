package com.chiraglabs.meru.live

import androidx.compose.runtime.*
import org.json.JSONObject

internal enum class Phase(val label: String) {
    Ready("Meru Live"), Connecting("Connecting…"), Listening("Listening"), Working("Working"),
    Speaking("Speaking"), Asking("Your turn"), Muted("Mic muted"), Paused("Paused"), Done("Session ended")
}

/** [kept]: Undo was tried and Meru can't take it back any more, so it stays saved. */
internal data class Turn(val user: Boolean, val text: String, val change: Boolean = false, val undone: Boolean = false, val kept: Boolean = false)

/** Presentation only. The action return value is authoritative, including a successful no-op. */
internal class Conversation {
    var phase by mutableStateOf(Phase.Ready)
    var caption by mutableStateOf("")
    var tokens by mutableLongStateOf(0L)
    var reminderChoice by mutableStateOf(false)
    private var logQuestion: String? = null
    var question by mutableStateOf(false)
    val turns = mutableStateListOf<Turn>()
    val saved get() = turns.filter { it.change && !it.undone }
    val lastChange get() = turns.indexOfLast { it.change && !it.undone && !it.kept }
    /** Bumped by every save or undo, and by "already done", so the widget can show Done briefly. */
    var completed by mutableIntStateOf(0)
        private set
    var receiptVisible by mutableStateOf(false)
    /** The last thing done, in a few words ("Lunch checked off at 13:00"), until you say the next thing. */
    var doneLine by mutableStateOf<String?>(null)
        private set
    private var lastDone: String? = null
    /** What Meru shows for an answer about an event, or a timed task, until you say the next thing. Drawn only in the app itself. */
    var card by mutableStateOf<EventCard?>(null)
        private set
    private var lastCard: EventCard? = null
    var error by mutableStateOf<String?>(null)

    /** Everything on the screen before the last words, in case they turn out not to be for Meru. */
    private class Before(chat: Conversation) {
        val turns = chat.turns.toList()
        val caption = chat.caption
        val question = chat.question
        val logQuestion = chat.logQuestion
        val reminderChoice = chat.reminderChoice
        val receipt = chat.receiptVisible
        val done = chat.doneLine
        val card = chat.card
        val error = chat.error
    }
    private var before: Before? = null
    /** The last sentence wasn't finished: what comes next goes on with it. */
    var halfway = false
        private set

    /** Nothing is due for what was just said. If it wasn't for Meru, the screen is as if it had never been said. */
    fun hushed(unfinished: Boolean) {
        halfway = unfinished
        if (!unfinished) before?.let { b ->
            turns.clear(); turns.addAll(b.turns)
            caption = b.caption
            question = b.question
            logQuestion = b.logQuestion
            reminderChoice = b.reminderChoice
            receiptVisible = b.receipt
            doneLine = b.done
            card = b.card
            error = b.error
        }
        before = null
        phase = if (question) Phase.Asking else Phase.Listening
    }

    fun pause() { phase = Phase.Paused }

    fun speech(user: Boolean, words: String, fresh: Boolean) {
        if (user && (fresh || halfway)) before = Before(this)
        if (!user) before = null
        halfway = false
        if (fresh && user) {
            question = false
            logQuestion = null
            receiptVisible = false
            doneLine = null
            card = null
            error = null
        }
        val last = turns.lastOrNull()
        if (!fresh && user && last?.change == true) {
            // The rest of a sentence whose change is already saved: the receipt stays the last thing shown.
            val i = turns.indexOfLast { it.user }
            if (i >= 0) { turns[i] = turns[i].copy(text = turns[i].text + words); return }
        }
        if (!fresh && last != null && last.user == user && !last.change) {
            turns[turns.lastIndex] = last.copy(text = last.text + words)
        } else turns.add(Turn(user, words.trimStart()))
        caption = turns.last().text
        phase = if (user) Phase.Listening else Phase.Speaking
    }

    fun cut(heard: String) {
        val index = turns.indexOfLast { !it.user && !it.change }
        if (index >= 0) turns[index] = turns[index].copy(text = heard.trim() + " —")
        phase = Phase.Listening
        caption = ""
        question = false
    }

    fun result(name: String, result: JSONObject) {
        // What was done stays on the screen, whatever the words turn out to be.
        before = null
        val shown = EventCard.of(result)
        if (name == "add_events") reminderChoice = result.optBoolean("needs_answer") && shown == null
        val action = result.optString("resolved_as", name)
        if (shown != null) { card = shown; lastCard = shown }
        // "Leave it": the question is answered, and there's nothing to show for it. A newer answer replaces an older one.
        else if (name in EventActions.ALL && card?.kind.let { it == EventCard.Kind.ASK || it == EventCard.Kind.ANSWER } && result.optBoolean("ok")) { card = null; lastCard = null }
        if (action == "undo" && result.has("error") && shown != null) {
            doneLine = null
            if (!result.optBoolean("again")) {
                // Meru has let go of it: the next Undo would be for the change before.
                lastChange.let { if (it >= 0) turns[it] = turns[it].copy(kept = true) }
                receiptVisible = false
            }
        }
        if (action in setOf("log", "check_habit", "add_habit")) {
            logQuestion = result.optString("say").takeIf { result.optBoolean("needs_answer") && it.isNotBlank() }
            logQuestion?.let { caption = it }
        }
        if (Brain.alreadyDone(name, result)) {
            completed++
            caption = result.optString("say").trim()
            if (action == PlanActions.NAME) {
                doneLine = "Already set"
                card = EventCard(EventCard.Kind.DONE, "PLANNED", caption.trimEnd('.'))
            } else if (name in EventActions.ALL) {
                doneLine = "Already in your calendar"
                card = EventCard(EventCard.Kind.DONE, "DONE", caption.trimEnd('.'))
            } else {
                doneLine = brief(caption)
                card = shown
            }
            lastCard = card
            lastDone = doneLine
            return
        }
        if (!Brain.changed(name, result)) return
        completed++
        val text = result.optString("say").trim()
        doneLine = if (action == "undo") "Undone" else shown?.notice ?: if (name in EventActions.ALL && shown != null && shown.subs.none { it.task }) "Saved" else brief(text)
        lastDone = doneLine
        card = shown
        lastCard = shown
        if (action == "undo") {
            // Part of it is still there, and Undo can be tried again for that.
            if (!result.optBoolean("again")) {
                val i = lastChange
                if (i >= 0) turns[i] = turns[i].copy(undone = true)
                receiptVisible = false
            }
            caption = text
            return
        }
        if (text.isEmpty()) return
        val problems = result.optJSONArray("problems")
        // What the sentence already says isn't said twice.
        val more = (0 until (problems?.length() ?: 0)).map { problems!!.optString(it) }.filter { it !in text }
        val detail = (listOf(text) + more).joinToString("\n")
        turns.add(Turn(false, detail, change = true))
        receiptVisible = true
    }

    /** The calendar on the card was hidden, and Meru shows it now. */
    fun shownNow() {
        card = card?.let { c -> c.copy(subs = c.subs.take(1).map { it.copy(text = "Meru shows it now.") }, buttons = emptyList()) }
    }

    /** What was typed holds a calendar link: it isn't sent, or kept here. True when that was so. */
    fun keepsBack(text: String): Boolean {
        if (!FeedLink.mentioned(text)) return false
        error = null
        doneLine = null
        receiptVisible = false
        card = VoiceFollow.keptBack(text)
        lastCard = null
        return true
    }

    /** "Okay, thanks", or the same thing again, asks for nothing new: what was done is still what there is to show. */
    fun stands(still: Boolean) {
        doneLine = if (still) lastDone else null
        card = if (still) lastCard else null
    }

    fun finishReply(reply: String) {
        question = logQuestion != null || reminderChoice || card?.kind == EventCard.Kind.ASK || reply.trimEnd().endsWith('?') || reply.trimEnd().endsWith('？')
        caption = logQuestion ?: reply.ifBlank { caption }
        phase = if (question) Phase.Asking else Phase.Listening
    }

    fun end() {
        phase = Phase.Done
        if (doneLine == null && saved.isNotEmpty()) {
            doneLine = lastDone
            if (lastCard?.kind == EventCard.Kind.DONE) card = lastCard
        }
        question = false
        reminderChoice = false
        logQuestion = null
        caption = ""
    }
}

/** Why a session stopped, as something you can act on. Null: it simply ended. */
internal fun whyEnded(reason: String): String? = when {
    "(1000)" in reason -> null
    "API key" in reason -> "Google didn’t accept this key. Check it in Settings."
    "quota" in reason -> "Your Google key has reached its limit. Try again later."
    "model" in reason -> "Google doesn’t offer this model. Change it in Settings."
    else -> "Connection lost. Check your network and try again."
}

/** What was saved, without the parts everyone knows ("and saved in Day log", "Added 1 event."). */
internal fun brief(say: String): String = say.trim()
    .replace(Regex("""^Added \d+ events?\. (?=\S)"""), "")
    .replace(Regex("""\s*Saved in (Meru as|the phone calendar).*$"""), "")
    .replace(" and saved in Day log", "")
    .trim().trimEnd('.')

/**
 * Times as Meru shows them on this phone: "1 pm" or "13:00", whichever way they were written.
 * Meru's own 24-hour times have two digits; a bare "5:30" is part of a name you gave.
 */
internal fun clock(line: String, is24: Boolean): String =
    Regex("""\b(\d{1,2}):(\d{2})\b(?:\s*([AaPp])[Mm]\b)?""").replace(line) { m ->
        val (h, minutes, half) = m.destructured
        if (half.isEmpty() && (is24 || h.length < 2)) return@replace m.value
        val hour = h.toInt()
        val pm = if (half.isEmpty()) hour in 12..23 else half.lowercase() == "p"
        if (is24) "${(hour % 12 + if (pm) 12 else 0).toString().padStart(2, '0')}:$minutes"
        else "${(hour + 11) % 12 + 1}${if (minutes == "00") "" else ":$minutes"} ${if (pm) "pm" else "am"}"
    }

/**
 * When a call pauses by itself: nothing was meant for Meru for ten minutes, or its microphone has
 * been off for a while. What is only heard doesn't count, or a television would keep it open.
 */
internal class QuietTimer(start: Long, pauseMs: Int = 1_200) {
    private var last = start
    /** From your last sound to your words arriving, at the longest. */
    private val words = pauseMs + 2_500L

    /** A request, an answer, a tap or typing. */
    fun forMeru(now: Long) { last = maxOf(last, now) }

    /** [micOffSince]: nothing you say has been sent since then. Null: the microphone is on. */
    fun expired(now: Long, lastVoice: Long, busy: Boolean, micOffSince: Long? = null): Boolean {
        if (busy) { forMeru(now); return false }
        if (micOffSince != null && now - maxOf(last, micOffSince) >= MIC_OFF) return true
        val over = now - last - QUIET
        // Somebody talking just then may be talking to Meru: that sentence is waited for.
        return over >= GRACE || over >= 0 && now - lastVoice >= words
    }

    private companion object {
        const val QUIET = 600_000L
        const val GRACE = 30_000L
        /** Google closes a silent connection after two minutes. */
        const val MIC_OFF = 90_000L
    }
}
