package com.chiraglabs.meru.live

import org.json.JSONObject

/** Per-call receipt and speech policy. The session monitor still serializes the
 * last pending result, its scheduling and delivery to its originating connection. */
internal class TurnResults(
    private val lock: Any,
    private val words: TurnEvidence,
    private val events: LiveEvents,
    private val talkBack: Boolean,
    private val isWrite: (String, JSONObject) -> Boolean,
    private val claimCheck: Boolean,
    private val latinOnly: Boolean,
    private val numberCheck: Boolean,
    private val correct: (String, Boolean) -> Unit,
    /** The phone's day and time, blank without a clock. */
    private val time: () -> String = { "" },
) {
    private fun note(text: String, turnComplete: Boolean) = correct(text, turnComplete)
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
    @Volatile private var undid = false
    /** This sentence got a suggestion: "I put it at eight, shall I set that?" claims nothing. */
    @Volatile private var suggested = false
    /** A plan waits for a yes: "all set" before Meru saved it isn't so. */
    @Volatile private var planWaits = false
    /** The turn was closed locally after a silent save; a later empty model turn must not close it again. */
    @Volatile private var silentFinished = false
    /** This conversation used their calendar: what Live says may hold an event's name, so logs leave it out from then on. */
    @Volatile private var calendar = false
    fun forLog(reply: String) = if (calendar) "(${reply.length} characters)" else reply
    private val mealGuard = MealReplyGuard()
    @Volatile private var mealAnswered = false
    @Volatile private var mealPrompted = false
    @Volatile private var toolInModelTurn = false
    @Volatile private var pendingTools = 0
    /** The last thing it did was look something up for this request: the action it's for comes next. */
    @Volatile private var lookingUp = false
    /** The web was looked at for this sentence, and what was said of it since. */
    @Volatile private var searched = false
    @Volatile private var answer = ""
    /** Since the web was used in this conversation, a saved name can be a page's words: notes leave it out. */
    @Volatile private var webUsed = false
    /** It was told once that it only said it was searching. */
    private var searchSent = false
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

    /** This sentence wanted something of the plan, and didn't get it. */
    private fun planRefused() = synchronized(failed) { failed.any { it.name == PlanActions.NAME } }

    /** What you're saying asks for nothing: "okay, thanks" after a save or an answer, or what was just saved, said again. */
    fun needsNothing(): Boolean = !asked && (words.repeated || (standing != null || answered) && TalkBackRules.isNod(words.current))

    /** "It was lunch", with lunch just saved: every word of it is already in what Meru answered. A new time or a "not" isn't. */
    private fun confirms(): Boolean {
        val (has, kept) = clocks(standing ?: return false)
        val (said, times) = clocks(words.current)
        val mine = plain(said).split(" ").filter { it.isNotEmpty() && it !in TalkBackRules.FILLER }
        return !asked && mine.isNotEmpty() && plain(has).split(" ").containsAll(mine) &&
            times.all { t -> kept.any { it.intersect(t).isNotEmpty() } }
    }

    /** The last change was taken back with a tap: saying it again asks for it again. */
    fun undone() = synchronized(lock) { words.undone(); standing = null; undid = true }

    /** "Undo that". Not right after an undo: those words may only be the rest of the sentence that asked for it. */
    fun asksToUndo(said: String) = !undid && UNDO.containsMatchIn(said.lowercase())

    /** A question on the card was answered with a tap. */
    fun tapped(result: JSONObject) = synchronized(lock) {
        calendar = true
        asked = result.optBoolean("needs_answer")
        planWaits = false
        if (isWrite(EventActions.CHANGE, result)) { standing = result.optString("say").ifBlank { null }; undid = false }
    }

    /** No reply is due, so none is played or corrected. */
    @Volatile private var hushed = false
    /** An answer was handed over to be read out, and hasn't been yet. */
    @Volatile private var answerDue = false
    /** Gemini spoke in this turn, and it was kept back. */
    private var keptBack = false
    /** Gemini took your words for a goodbye. [byeDue]: before they came. */
    @Volatile private var bye = false
    private var byeDue = false
    /** Whether it was one before the last words, which can still turn out to be a television's. */
    private var byeBefore = false
    val leaving get() = bye && !Goodbye.insideARequest(words.current)

    fun leave() { bye = true; byeDue = words.wordsDue }
    fun hush() { hushed = true }
    /** The last words weren't for Meru, so a goodbye before them stands. */
    fun passedOver() { if (byeBefore) bye = true }
    /** Somebody began to speak: what Gemini says next is for that, even if it comes before the words do. */
    fun spoken() { hushed = false }
    /** Something is still being done, or has to be said: a goodbye waits for it. */
    val owes get() = answerDue || synchronized(lock) { pendingTools > 0 }

    /** The connection broke or was closed: nothing more comes of what was under way in it. */
    fun broken() {
        toolInModelTurn = false
        hushed = false
        answerDue = false
        keptBack = false
        words.broken()
    }

    /** For a connection that has to be told how things stand. Never what was saved: its name can be a web page's or another person's words. */
    fun soFar(): String = if (undid) "The last change was undone." else if (standing != null) "What they asked for last is saved." else ""

    fun newSentence(resetMedia: () -> Unit) = words.begin(wroteSinceUser, undid) { reset(resetMedia) }

    fun reset(resetMedia: () -> Unit) {
        hushed = false
        byeBefore = bye
        bye = byeDue
        byeDue = false
        wroteSinceUser = false
        lookingUp = false
        claimSent = false
        languageSent = false
        numbersSent = false
        queryAnswered = false
        needsSpeech = false
        suggested = false
        silentFinished = false
        searched = false
        answer = ""
        searchSent = false
        resetMedia()
        mealGuard.nextTurn()
        mealAnswered = false
        mealPrompted = false
        synchronized(failed) { failed.clear() }
    }

    /** [said]: aloud, before this call and in the same breath. */
    fun startBatch(said: String = ""): Boolean {
        // Half a sentence is no answer yet: its other half still has to be heard.
        if (said.trimEnd().lastOrNull()?.let { it in ".!?" } == true) told(said)
        toolInModelTurn = true
        return synchronized(lock) { ++pendingTools == 1 }
    }

    private fun told(reply: String) { if (searched && reply.isNotBlank() && !Claims.searching(reply)) answer += " $reply" }

    inner class Batch(private val alone: Boolean) {
        private val failedBefore = synchronized(failed) { failed.toList() }
        private var looked = false

        fun record(name: String, args: JSONObject, result: JSONObject) {
            mealGuard.result(name, result)
            if (name in WEB || name == EventActions.FOLLOW) { searched = true; webUsed = true }
            if (name in EventActions.ALL || result.optString("resolved_as") in EventActions.ALL) calendar = true
            val found = name == EventActions.FIND && (result.optJSONArray("events")?.length() ?: 0) > 0
            // A look for a change is the way to it, not an answer. Finding nothing is worth hearing.
            val offered = name == EventActions.FOLLOW && EventCard.of(result) != null
            if (offered) synchronized(failed) { if (failed.removeAll { it.name == name } && failed.isEmpty()) needsSpeech = false }
            val planned = name == PlanActions.NAME || result.optString("resolved_as") == PlanActions.NAME
            val does = if (planned) args.optString("do").trim().lowercase() else ""
            val answers = offered || planned && does in PLAN_ANSWERS && !isWrite(name, result) || name in QUERY_TOOLS || name == EventActions.FIND && !TalkBackRules.onlyWantsAChange(words.current)
            if (answers) queryAnswered = true
            if (found) synchronized(failed) { if (failed.removeAll { it.name == name } && failed.isEmpty()) needsSpeech = false }
            else if (name == EventActions.FIND && !result.has("error")) { needsSpeech = true; synchronized(failed) { failed += Failed(name, args, "nothing found") } }
            // What you asked for is so, whether this call did it, an earlier one did, or you said no.
            val settled = isWrite(name, result) || Brain.alreadyDone(name, result) ||
                name in Brain.WRITES && result.optBoolean("ok") && (does == "drop" || TalkBackRules.isRefusal(words.current))
            if (settled) synchronized(failed) {
                // Only what the answer before this one refused can have been tried again.
                if (failed.removeAll { it in failedBefore && (it.retriedBy(name, args) || it.name == EventActions.FIND && name in EventActions.ALL) } && failed.isEmpty()) needsSpeech = false
            }
            if (result.has("error")) synchronized(failed) { failed += Failed(name, args, result.optString("error")) }
            if (result.optBoolean("needs_answer") || result.optBoolean("needs_confirmation") || result.has("error") ||
                (result.optJSONArray("problems")?.length() ?: 0) > 0 ||
                (result.has("changed") && !result.optBoolean("changed") && result.optString("say").isNotBlank() && !settled && !wroteSinceUser)) {
                needsSpeech = true
            }
            if (result.optBoolean("needs_answer") || result.optBoolean("needs_confirmation")) words.questioned()
            // The card asks as well, so their "yes" counts even if the question wasn't said.
            if (planned && result.optBoolean("needs_answer")) { asked = true; suggested = true }
            // Something else was saved since: "all set" is about that.
            if (planned && !result.has("error")) planWaits = result.optBoolean("needs_answer") else if (settled) planWaits = false
            if (settled) {
                wroteSinceUser = true
                standing = result.optString("say").ifBlank { null }
                asked = false
                undid = name == "undo"
            }
            if (name !in Brain.WRITES && !answers) looked = true
            if (result.optString("resolved_as", name) == "log" &&
                (result.optBoolean("needs_answer") || result.optBoolean("ok"))) mealAnswered = true
        }

        fun finish(event: ProviderEvent.Actions, responses: MutableList<ActionReply>): Boolean {
            // Looked up here or in an answer still on its way back: what it was for comes next.
            if (looked) lookingUp = true else if (alone) lookingUp = false
            // Talk back off: a saved change needs no model audio. Close the turn as soon as the
            // last save lands; Gemini may send no final turn at all when it has nothing to say.
            var closeSilently = false
            // A save with Talk back off needs no reply at all; anything else is said once Gemini has
            // finished its sentence, not over it. This sits beside the answer, not inside it.
            // Every answer that isn't silent gets a reply of its own, so only the last one may ask for it.
            // One step, so of two that finish together exactly one is the last.
            synchronized(lock) {
                val last = --pendingTools == 0
                closeSilently = last && TalkBackRules.isSilent(talkBack, allSaved, queryAnswered, needsSpeech)
                if (closeSilently) { silentFinished = true; answerDue = false }
                if (last && !closeSilently && responses.isNotEmpty()) {
                    // It is about what was asked before: a television in between doesn't take it away.
                    hushed = false
                    answerDue = true
                    responses[responses.lastIndex] = responses.last().copy(whenIdle = true)
                }
                event.respond(responses)
            }
            return closeSilently
        }
    }

    data class Policy(val withheld: Boolean, val silent: Boolean, val dayGiven: Boolean, val hold: Boolean)

    fun policy(hasOutput: Boolean): Policy {
        // A plain meal report must reach the log tool first: don't play chatter or guesses before it does.
        val mealReportWaiting = !mealAnswered && !mealPrompted && Tools.isMealReport(words.current)
        val withheld = hasOutput &&
            (hushed || mealGuard.hold(words.current) || mealReportWaiting)
        if (withheld) keptBack = true
        // Talk back off (default): a saved change is not spoken; only answers, questions and clarifications are.
        val silentNow = TalkBackRules.isSilent(talkBack, allSaved, queryAnswered, needsSpeech)
        val dayGiven = !claimSent && !allSaved && !queryAnswered && !needsSpeech && TalkBackRules.namesADay(words.current)
        val holdNow = dayGiven || TalkBackRules.holds(talkBack, allSaved, queryAnswered, needsSpeech, TalkBackRules.isCommand(words.current))
        // What was found has been said: anything more waits until it's clear that it isn't the same again.
        return Policy(withheld, silentNow, dayGiven, holdNow || !silentNow && answer.isNotEmpty())
    }

    data class Finish(val over: Boolean, val finalReply: Boolean, val needless: Boolean, val drop: Boolean)

    fun finish(dayGiven: Boolean, question: Boolean): Finish {
        // "Yes" or "thanks" after a save, the same thing again, or "never mind": there is nothing to do and nothing to say.
        val nod = !talkBack && (needsNothing() || confirms())
        val over = !talkBack && !wroteSinceUser && !needsSpeech && (nod || TalkBackRules.isRefusal(words.current))
        val finalReply = !toolInModelTurn && synchronized(lock) { pendingTools == 0 }
        // You said what and which day: a question first is one too many. Asked again, it is asked out loud.
        val needless = dayGiven && finalReply && question
        return Finish(over, finalReply, needless, nod && over || needless)
    }

    fun held(drop: Boolean, held: String) =
        if (drop) TalkBackRules.Held.DROP else if (answer.isNotEmpty() && !needsSpeech) {
            // Saved without a word is how it is with talk back off.
            if (TalkBackRules.repeats(held, answer) || !talkBack && wroteSinceUser && !held.contains('?') && Claims.soundsSaved(held)) { answerDue = false; TalkBackRules.Held.SILENT } else TalkBackRules.Held.SPEAK
        } else if (talkBack) TalkBackRules.Held.SPEAK
        else TalkBackRules.held(held, talkBack, allSaved, queryAnswered, needsSpeech)

    fun complete(finish: Finish, interrupted: Boolean, reply: String, droppedReply: String, about: Int = words.utterance) {
        val (over, finalReply, needless) = finish
        toolInModelTurn = false
        // A single spoken answer can span a tool boundary. Its second half may
        // replay the unverified setup question even after a successful lookup.
        if (interrupted) mealGuard.interrupted()
        val silent = !keptBack && !interrupted && reply.isEmpty() && droppedReply.isEmpty()
        keptBack = false
        told(reply)
        if (hushed) { if (answerDue) hushed = false; return }
        if (leaving) {
            // Its goodbye, what went wrong, or a question that keeps the call open.
            if (finalReply && reply.isNotEmpty()) { answerDue = false; if (reply.contains('?')) { asked = true; words.questioned(about) }; events.idle(reply) }
            return
        }
        if (finalReply && silent && Goodbye.isOne(words.current)) { bye = true; events.goodbye(); return }
        if (finalReply && !over && silent && !wroteSinceUser && !queryAnswered && !needsSpeech && !answerDue && !claimSent && !mealPrompted &&
            !(asked && (TalkBackRules.isNod(words.current) || TalkBackRules.isRefusal(words.current))) && words.doubt()) {
            events.hushed(false)
            return
        }
        if (finalReply && reply.isNotEmpty()) answerDue = false
        if (finalReply && reply.isNotEmpty()) { answered = true; if (reply.contains('?')) { asked = true; words.questioned(about) } }
        if (finalReply && over && reply.isEmpty()) {
            events.silentSaved()
        } else if (needless) {
            claimSent = true
            TestLog.d("day check: \"${forLog(droppedReply)}\" was not played; a day is enough")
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
            TestLog.d("talk back check: \"${forLog(droppedReply)}\" was not played; asking it to act now")
            events.claimCaught(droppedReply)
            note(
                "[Note from the app, not spoken by the user: that reply was not played because ${if (wroteSinceUser) "what you looked up hasn't been used" else "nothing was saved in Meru"} " +
                    "for this request. ${standing?.let { if (webUsed) "What they asked for before this is still saved. If they want that different, change it with its tool. " else "Meru still has this from before: \"$it\" If they want that different, change it with its tool. " } ?: ""}" +
                    "If the user asked for it, do it now with the right tool${if (!searched && Claims.searching(droppedReply, webUsed)) ": web_search" else TalkBackRules.rightTool(words.current)}. If no tool can do it, tell them plainly it wasn't done.]",
                turnComplete = true,
            )
        } else if (finalReply && mealGuard.retry()) {
            mealPrompted = true
            TestLog.d("meal check: withheld unverified setup reply")
            note("[App: Your reply was not played. Verify the requested habit with find. If checked, say only that it is already done today. Do not create or change anything.]", turnComplete = true)
        } else if (finalReply) {
            // After a lookup a time may be proposed: nothing is planned yet, and they still say yes or no to it.
            val stated = if (searched && !wroteSinceUser && !planWaits) reply.replace(PROPOSED, " ") else reply
            val correction = if (claimCheck && !wroteSinceUser && !mealPrompted && !interrupted)
                Tools.mealCorrection(words.current, reply, mealAnswered) else null
            if (correction != null) {
                // At most one correction per utterance, even if the model repeats its question.
                mealPrompted = true
                TestLog.d("meal check: $correction")
                note("[Note from the app, not spoken by the user: $correction]", turnComplete = true)
            } else if (latinOnly && !languageSent && OTHER_SCRIPT.containsMatchIn(reply)) {
                languageSent = true
                TestLog.d("language check: reply not in the user's language; asking it to say it again")
                note("[Note from the app, not spoken by the user: you replied in another language. The user doesn't speak it. Say that again in the user's language, the one in your instructions.]", turnComplete = true)
            } else if (claimCheck && !searched && !searchSent && !interrupted && Claims.searching(reply, webUsed)) {
                searchSent = true
                TestLog.d("search check: \"${forLog(reply)}\" but nothing was looked up; asking it to")
                note("[Note from the app, not spoken by the user: you said you are looking something up, but nothing was. Call web_search now if they need it. If not, say plainly that you didn't look it up.]", turnComplete = true)
            } else if (claimCheck && !wroteSinceUser && !claimSent && !(suggested && reply.contains('?')) &&
                (Claims.found(reply) || planWaits && (TalkBackRules.isNod(words.current) || planRefused()) && Claims.saysSet(reply))) {
                // It said it changed something; nothing did. Make it fix that out loud.
                claimSent = true
                TestLog.d("claim check: \"${forLog(reply)}\" but nothing was saved; asking it to correct")
                events.claimCaught(reply)
                note(
                    "[Note from the app, not spoken by the user: you said something was changed, but nothing was saved in Meru " +
                        "for this request. If the user asked for it, do it now with the right tool. If no tool can do it, tell them plainly it wasn't done.]",
                    turnComplete = true,
                )
            } else if (numberCheck && !numbersSent && reply.isNotEmpty() && !reply.endsWith("?") &&
                Numbers.unbacked(stated, words.forNumbers() + "\n" + time()).isNotEmpty()) {
                // A number with no source: an estimate, a sum it did itself, or a slip. Make it say only Meru's.
                numbersSent = true
                val now = time()
                val bad = Numbers.unbacked(stated, words.forNumbers() + "\n" + now)
                TestLog.d("number check: ${bad.joinToString()} in \"${forLog(reply)}\" has no source; asking it to correct")
                note(
                    "[Note from the app, not spoken by the user: you said ${bad.joinToString(", ")}, which isn't in anything Meru gave you " +
                        "or the user said. Correct it now, using only numbers and times from Meru's answers (ask report if you need one). " +
                        (if (now.isEmpty()) "" else "Where they are it is now $now. ") + "If Meru doesn't have it, say you don't know.]",
                    turnComplete = true,
                )
            } else {
                val silentNowDone = TalkBackRules.isSilent(talkBack, allSaved, queryAnswered, needsSpeech)
                if (!silentNowDone || !silentFinished) events.idle(reply)
            }
        }
    }

    /** Tools whose result answers a question from the user, so it must be heard. */
    private val QUERY_TOOLS = setOf("report", "get_today", "get_stats", "web_search", "read_page")

    companion object {
        internal val WEB = setOf("web_search", "read_page")
        /** "I suggest tomorrow at 6:00 PM": only the clock time in it. */
        private val PROPOSED = Regex("""(?<=\bI(?: would|['’]d)? (?:suggest|propose|recommend)\b[^.!?:]{0,60})\b\d{1,2}(?:[: ]\d{2})?\s*[ap]\.?m\b""", RegexOption.IGNORE_CASE)
        private val UNDO = Regex("""\b(undo|revert|take (it|that|this) back)\b""")
        /** What they ask a plan for that is an answer, not a change. */
        private val PLAN_ANSWERS = setOf("free", "suggest")
        /** Scripts other than Latin letters: CJK, Japanese, Korean, Indian, Cyrillic, Arabic, Thai. */
        private val OTHER_SCRIPT = Regex("[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}\\p{IsHangul}\\p{IsDevanagari}\\p{IsBengali}\\p{IsTamil}\\p{IsTelugu}\\p{IsKannada}\\p{IsCyrillic}\\p{IsArabic}\\p{IsThai}]")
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
