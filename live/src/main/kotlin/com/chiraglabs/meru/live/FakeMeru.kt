package com.chiraglabs.meru.live

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject

/*
 * A pretend Meru shaped like the real one: habits that are a check, a count or minutes
 * (some with steps), one focus timer, tasks with priority, stage and checklist, and calendar
 * events. Plain Kotlin, no Android, so the voice tests can run it on a laptop too.
 *
 * The rules that came out of the phone tests (15 Dec 2026):
 * - The voice never retypes data. Everything has a short id ("h2", "t4", "L1"); search results
 *   stay here as a list and are added by reference, so 24 races can't become 30.
 * - One action per thing Meru tracks (check, count, minutes, step, timer, checklist), so
 *   "I'm starting to meditate" has somewhere to go other than "tick".
 * - The app checks before it saves: past dates, duplicates, ambiguous names. Big batches
 *   return a preview first and need confirmed=true.
 * - Every change answers with `say`: what the app actually saved, for the voice to read back.
 *   Every change can be undone.
 */

class FakeMeru(
    now: () -> LocalDateTime = { LocalDateTime.now() },
    zone: ZoneId = ZoneId.systemDefault(),
    existingLunch: Boolean = false,
    onChange: () -> Unit = {},
) : MeruPort {
    override val label = "pretend Meru"
    override val actions = setOf("report", "get_today", "find", "check_habit", "add_count", "log_minutes", "tick_step",
        "add_habit", "update_habit", "start_timer", "stop_timer", "pause_timer", "resume_timer",
        "pause_habit", "resume_habit", "delete_habit", "add_task", "update_task", "complete_task",
        "tick_checklist_item", "delete_task", "undo", "log_day", "add_note", "get_stats",
        "find_events", "add_events", "update_event", "answer_event", "follow_calendar")

    override fun call(name: String, args: JSONObject, heard: List<String>): JSONObject = store.call(name, args, heard)

    private val store = FakeState(now, zone, existingLunch, onChange)
    /** The pretend calendar. The rules over it are the real ones ([VoiceEvents]). */
    val book: PretendEventBook get() = store.book
    /** Dates waiting to be looked at. */
    val desks: DatesDesk get() = store.dates
    /** Looked-up lists, for a conversation with this Meru. */
    internal val desk = EventPreparation(now, zone)
    fun snapshot(): MeruState = store.snapshot()
    override fun brief(): String = store.brief()
    override fun title(id: String): String? = snapshot().let { s -> s.tasks.firstOrNull { it.id == id }?.title ?: s.habits.firstOrNull { it.id == id }?.title }
    fun call(name: String, a: JSONObject): JSONObject = store.call(name, a, emptyList())
    val dayLog get() = store.state.dayLog
    val notes get() = store.state.notes
    fun currentDate(): LocalDate = store.now().toLocalDate()
    fun keepList(what: String, answer: String, fromPage: Boolean = false) =
        desk.found.keepList(what, answer, fromPage)
    fun pageRead() = desk.found.pageRead()

    fun whenOf(e: Event): String = desk.whenOf(e)
    fun human(d: LocalDate?, t: LocalTime?): String = desk.human(d, t)

    companion object {
        /** Minutes before a timed task or event that Meru reminds, as Meru does (VoiceActions.DEFAULT_BEFORE). */
        const val DEFAULT_BEFORE = 10
        /** The moments every Meru starts with, for planning habits after/before one. */
        val MOMENTS = listOf("Waking up", "Coffee", "Shower", "Lunch", "Work ends", "Dinner", "Bedtime")
        fun norm(s: String) = VoiceNames.norm(s)
        fun num(d: Double) = VoiceNames.num(d)
        fun clock(s: String): LocalTime? = VoiceNames.clock(s)
        fun strings(a: JSONArray?): List<String> = (0 until (a?.length() ?: 0)).mapNotNull { a?.optString(it)?.trim()?.takeIf { s -> s.isNotEmpty() } }
        fun priority(s: String, fallback: Int) = when (s.trim().lowercase()) { "high" -> 2; "medium" -> 1; "low" -> 0; else -> fallback }
        fun priorityName(p: Int) = when (p) { 2 -> "high"; 0 -> "low"; else -> "medium" }
    }
}
