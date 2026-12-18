package com.chiraglabs.meru.live

import androidx.compose.runtime.*
import org.json.JSONObject

internal enum class Phase(val label: String) {
    Ready("Meru Live"), Connecting("Connecting…"), Listening("Listening"), Working("Working"),
    Speaking("Speaking"), Asking("Your turn"), Muted("Mic muted"), Done("Session ended")
}

internal data class Turn(val user: Boolean, val text: String, val change: Boolean = false, val undone: Boolean = false)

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
    val lastChange get() = turns.indexOfLast { it.change && !it.undone }
    /** Bumped by every real save or undo, so the widget can show Done briefly. */
    var completed by mutableIntStateOf(0)
        private set
    var receiptVisible by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    fun speech(user: Boolean, words: String, fresh: Boolean) {
        if (fresh && user) {
            question = false
            logQuestion = null
            receiptVisible = false
            error = null
        }
        val last = turns.lastOrNull()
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
        // "Where do events go?" is answered by voice or typing, not with the reminder-time buttons.
        if (name == "add_events") reminderChoice = result.optBoolean("needs_answer") && result.optString("ask") != "where"
        val action = result.optString("resolved_as", name)
        if (action in setOf("log", "check_habit", "add_habit")) {
            logQuestion = result.optString("say").takeIf { result.optBoolean("needs_answer") && it.isNotBlank() }
            logQuestion?.let { caption = it }
        }
        if (!Brain.changed(name, result)) return
        completed++
        val text = result.optString("say").trim()
        if (action == "undo") {
            val i = lastChange
            if (i >= 0) turns[i] = turns[i].copy(undone = true)
            receiptVisible = false
            caption = text
            return
        }
        if (text.isEmpty()) return
        val problems = result.optJSONArray("problems")
        val detail = if (problems == null || problems.length() == 0) text else
            text + "\n" + (0 until problems.length()).joinToString("\n") { problems.optString(it) }
        turns.add(Turn(false, detail, change = true))
        receiptVisible = true
    }

    fun finishReply(reply: String) {
        question = logQuestion != null || reminderChoice || reply.trimEnd().endsWith('?') || reply.trimEnd().endsWith('？')
        caption = logQuestion ?: reply.ifBlank { caption }
        phase = if (question) Phase.Asking else Phase.Listening
    }

    fun end() {
        phase = Phase.Done
        question = false
        reminderChoice = false
        logQuestion = null
        caption = ""
    }
}

internal class QuietTimer(start: Long) {
    private var last = start
    fun touch(now: Long) { last = maxOf(last, now) }
    fun expired(now: Long, lastVoice: Long, busy: Boolean): Boolean {
        touch(lastVoice)
        if (busy) touch(now)
        return now - last >= 30_000
    }
}
