package com.chiraglabs.meru.voice

import com.chiraglabs.meru.data.CompletionEntity
import com.chiraglabs.meru.data.CountEventEntity
import com.chiraglabs.meru.data.DayLogEntity
import com.chiraglabs.meru.data.DayLogKind
import com.chiraglabs.meru.data.DayState
import com.chiraglabs.meru.data.EffortSessionEntity
import com.chiraglabs.meru.data.EffortSource
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.HabitScore
import com.chiraglabs.meru.data.MomentEntity
import com.chiraglabs.meru.data.NoteEntity
import com.chiraglabs.meru.data.PlanBook
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.PlanScore
import com.chiraglabs.meru.data.TagEntity
import com.chiraglabs.meru.data.TaskCompletionEntity
import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.TaskTagCrossRef
import com.chiraglabs.meru.data.TrackingMode
import com.chiraglabs.meru.data.decodeChecklist
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Everything a report may read, gathered once per question. Nothing here leaves Meru as rows. */
internal class ReportData(
    /** Including deleted ones: their history is still the user's. */
    val habits: List<HabitEntity>,
    val completions: List<CompletionEntity>,
    val sessions: List<EffortSessionEntity>,
    val counts: List<CountEventEntity>,
    val tasks: List<TaskEntity>,
    val taskDone: List<TaskCompletionEntity>,
    val tags: List<TagEntity>,
    val taskTags: List<TaskTagCrossRef>,
    val moments: List<MomentEntity>,
    val book: PlanBook,
    /** Sleep, waking and meals (Room v25). */
    val dayLog: List<DayLogEntity> = emptyList(),
    /** Read only for measure notes, or log with notes: the most personal thing Meru keeps. */
    val notes: List<NoteEntity> = emptyList(),
)

/**
 * The only way Meru Live reads history (layer 3 of the PRD's access layers). Meru Live asks for
 * one measure over one range; Meru works it out with its own code (PlanScore for kept, missed
 * and streaks, so a spoken answer and the screens agree) and answers in a few short lines.
 *
 * Every answer says the dates it covers, what it rests on, and what a time means. It never
 * guesses: no data is said plainly, and fewer than three points are listed, not summarised.
 * Entries typed in later for a past day count in totals but never in "when": their time is
 * when they were typed. Meru Live checks the numbers it speaks against these lines, so every
 * number here must be right as written.
 */
internal class Reports(private val d: ReportData, private val now: Long, private val zone: ZoneId) {
    private val events by lazy { com.chiraglabs.meru.data.reportEvents(d.dayLog, d.habits, d.sessions).sortedBy { it.at } }
    private val today: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    private val day = d.book.millis(today)

    fun run(a: JSONObject): JSONObject {
        val measure = a.optString("measure").lowercase().trim()
        if (measure !in MEASURES) return err("measure must be one of ${MEASURES.joinToString(", ")}")
        val span = span(a.optString("range"), a.optString("from"), a.optString("to")) ?: return err(
            "range must be today, yesterday, this_week, last_week, last_7_days, this_month, last_month, last_30_days, this_year or all_time, or from and to as YYYY-MM-DD, not after today")
        // Notes, sleep and a day's log are about everything; the name, if any, is a search word for notes.
        val topic = a.optString("about").trim().lowercase()
        val event = if (measure == "meals" && topic in MEAL_LABELS) topic
            else if (measure == "times" && topic in MEAL_LABELS) loggedSubject(topic) else null
        val about = if (event != null) About(emptyList(), false, null, null, event, logged = event)
            else if (measure in WHOLE) About(d.habits.filter { !it.deleted }, true, null, null, "everything") else subjects(a.optString("about")) ?: return lastMiss!!
        val by = a.optString("by").lowercase().trim()
        val notes = a.optBoolean("notes")
        val out = Answer(span)
        when (measure) {
            "times" -> times(about, span, by, out)
            "amount" -> amount(about, span, out)
            "consistency" -> consistency(about, span, by, out)
            "streak" -> streak(about, out)
            "days" -> days(about, span, out)
            "log" -> log(span, notes, out) ?: return lastMiss!!
            "tasks_done" -> tasksDone(about, span, by, out)
            "sessions" -> sessions(about, span, notes, out)
            "plan" -> plan(about, out)
            "sleep" -> sleep(span, out)
            "meals" -> meals(about, span, out)
            "notes" -> notes(a.optString("about"), span, out)
        }
        if (a.optBoolean("compare") && measure in COMPARABLE) {
            val before = previous(span, a.optString("range"))
            val prior = Answer(before)
            when (measure) {
                "times" -> times(about, before, "", prior)
                "amount" -> amount(about, before, prior)
                "consistency" -> consistency(about, before, "", prior)
                "tasks_done" -> tasksDone(about, before, "", prior)
                "sessions" -> sessions(about, before, false, prior)
            }
            out.line("Before, ${before.label}:")
            prior.lines.forEach { out.line("  $it") }
        }
        return out.json()
    }

    // ---------------------------------------------------------------- what it's about

    private class About(val habits: List<HabitEntity>, val tasks: Boolean, val taskFilter: ((TaskCompletionEntity) -> Boolean)?, val moment: MomentEntity?, val title: String,
        /** From the day log: a meal label (breakfast, lunch, dinner), or "sleep" / "wake". */
        val logged: String? = null)

    private var lastMiss: JSONObject? = null

    private fun subjects(raw: String): About? {
        val s = raw.trim()
        val live = d.habits.filter { !it.deleted }
        when (s.lowercase()) {
            "", "habits", "all habits" -> return About(live, false, null, null, "all habits")
            "tasks", "all tasks" -> return About(emptyList(), true, null, null, "all tasks")
            "everything", "all" -> return About(live, true, null, null, "everything")
        }
        val parts = s.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.all { ID.matches(it) }) {
            val hs = parts.filter { it.startsWith("h") }.mapNotNull { id -> d.habits.firstOrNull { "h${it.id}" == id } }
            val ts = parts.filter { it.startsWith("t") }.mapNotNull { it.drop(1).toLongOrNull() }.toSet()
            if (hs.size + ts.size < parts.size) { lastMiss = err("No ${parts.joinToString(", ")} in Meru. Use find."); return null }
            return About(hs, ts.isNotEmpty(), if (ts.isNotEmpty()) { c -> c.taskId in ts } else null, null, (hs.map { it.title } + ts.map { "t$it" }).joinToString(", "))
        }
        val words = s.lowercase().removePrefix("#").removePrefix("tag:").trim()
        d.tags.firstOrNull { it.normalizedName == words || it.name.equals(words, true) }?.let { tag ->
            val taskIds = d.taskTags.filter { it.tagId == tag.id }.map { it.taskId }.toSet()
            return About(emptyList(), true, { c -> c.taskId in taskIds }, null, "tag ${tag.name}")
        }
        val exact = d.habits.filter { it.title.equals(s, true) }.sortedBy { it.deleted }
        val habits = exact.ifEmpty { live.filter { matches(words, it.title) } }
        if (habits.size == 1 || exact.isNotEmpty()) return About(habits.take(1), false, null, null, habits.first().title)
        if (habits.size > 1) { lastMiss = err("\"$s\" fits ${habits.take(3).joinToString(", ") { "${it.title} (h${it.id})" }}. Ask which one."); return null }
        // The day log answers before a planned moment does: what happened beats what was planned.
        loggedSubject(words)?.let { return About(emptyList(), false, null, null, it, logged = it) }
        d.moments.firstOrNull { it.name.equals(s, true) || matches(words, it.name) }?.let { return About(emptyList(), false, null, it, it.name) }
        val doneTitles = d.taskDone.filter { matches(words, it.titleSnapshot) }
        if (doneTitles.isNotEmpty()) return About(emptyList(), true, { c -> matches(words, c.titleSnapshot) }, null, "tasks like \"$s\"")
        lastMiss = JSONObject().put("ok", true).put("answer", JSONArray(listOf(
            "Nothing in Meru is called \"$s\": no habit, tag, moment or finished task. Meru has no record of it."))).put("basis", "no match")
        return null
    }

    private fun matches(q: String, title: String): Boolean {
        val qw = q.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 && it !in STOP }
        if (qw.isEmpty()) return false
        val tw = title.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
        return qw.all { w -> tw.any { it == w || (w.length >= 4 && (it.startsWith(w) || w.startsWith(it) && it.length >= 4)) } }
    }

    // ---------------------------------------------------------------- ranges

    internal data class Span(val from: LocalDate, val to: LocalDate, val label: String) {
        val length: Long get() = ChronoUnit.DAYS.between(from, to) + 1
        fun has(date: LocalDate) = !date.isBefore(from) && !date.isAfter(to)
    }

    private fun days(from: LocalDate, to: LocalDate) = if (from == to) from.format(DAY) else
        from.format(if (from.year == to.year) DAY else DAY_YEAR) + " – " + to.format(if (to.year == today.year) DAY else DAY_YEAR)

    private fun named(name: String, from: LocalDate, to: LocalDate) = Span(from, to, "$name (${days(from, to)})")

    private fun span(range: String, from: String, to: String): Span? {
        if (from.isNotBlank() || to.isNotBlank()) {
            val f = runCatching { LocalDate.parse(from.ifBlank { to }) }.getOrNull() ?: return null
            val t = runCatching { LocalDate.parse(to.ifBlank { from }) }.getOrNull() ?: return null
            if (t.isBefore(f) || f.isAfter(today)) return null
            val end = minOf(t, today)
            return Span(f, end, days(f, end))
        }
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return when (range.lowercase().trim().replace(' ', '_')) {
            "today" -> named("Today", today, today)
            "yesterday" -> today.minusDays(1).let { named("Yesterday", it, it) }
            "this_week", "" -> named("This week", monday, today)
            "last_week" -> named("Last week", monday.minusWeeks(1), monday.minusDays(1))
            "last_7_days" -> named("Last 7 days", today.minusDays(6), today)
            "this_month" -> named("This month", today.withDayOfMonth(1), today)
            "last_month" -> today.withDayOfMonth(1).minusMonths(1).let { named("Last month", it, it.plusMonths(1).minusDays(1)) }
            "last_30_days" -> named("Last 30 days", today.minusDays(29), today)
            "this_year" -> named("This year", today.withDayOfYear(1), today)
            "all_time" -> named("All time", firstRecord(), today)
            else -> null
        }
    }

    /** The range a comparison looks at: last week up to the same weekday, last month up to the same date, or the same length before. */
    private fun previous(s: Span, range: String): Span = when (range.lowercase().trim().replace(' ', '_')) {
        "this_week", "" -> named("last week to the same day", s.from.minusWeeks(1), s.to.minusWeeks(1))
        "last_week" -> named("the week before", s.from.minusWeeks(1), s.to.minusWeeks(1))
        "this_month" -> s.from.minusMonths(1).let { f -> named("last month to the same date", f, minOf(f.plusDays(s.length - 1), f.plusMonths(1).minusDays(1))) }
        "last_month" -> s.from.minusMonths(1).let { named("the month before", it, it.plusMonths(1).minusDays(1)) }
        "this_year" -> named("last year to the same date", s.from.minusYears(1), s.to.minusYears(1))
        else -> named("the ${s.length} days before", s.from.minusDays(s.length), s.from.minusDays(1))
    }

    private fun firstRecord(): LocalDate = listOfNotNull(
        d.sessions.minOfOrNull { it.day }, d.completions.minOfOrNull { it.day }, d.counts.minOfOrNull { it.day },
        d.taskDone.minOfOrNull { it.completedAt }?.let { d.book.millis(date(it)) },
    ).minOrNull()?.let { date(it) } ?: today

    // ---------------------------------------------------------------- times

    private data class Moment(val date: LocalDate, val minute: Int, val source: String)

    /** The first trusted time per day: checked off, started, or logged, on the day itself. */
    private fun firstTimes(h: HabitEntity, s: Span): Pair<List<Moment>, Int> {
        val best = HashMap<LocalDate, Moment>()
        var later = 0
        fun offer(dateOfDay: LocalDate, at: Long, source: String, typedLater: Boolean) {
            if (!s.has(dateOfDay)) return
            if (typedLater || date(at) != dateOfDay) { later++; return }
            val m = Moment(dateOfDay, minuteOf(at), source)
            val prev = best[dateOfDay]
            if (prev == null || m.minute < prev.minute) best[dateOfDay] = m
        }
        d.sessions.filter { it.habitId == h.id }.forEach {
            // Count logs already come from their count event; their zero-minute marker isn't a start.
            if (it.source == EffortSource.MANUAL.ordinal && it.note.startsWith("Count:")) return@forEach
            offer(date(it.day), it.startedAt, if (it.source == EffortSource.CHECKIN.ordinal) "checked off" else "started", it.loggedLater)
        }
        d.counts.filter { it.habitId == h.id && it.amount > 0 }.forEach { offer(date(it.day), it.createdAt, "logged", false) }
        return best.values.sortedBy { it.date } to later
    }

    private fun times(about: About, s: Span, by: String, out: Answer) {
        val category = about.habits.singleOrNull()?.logActivity?.takeIf { it in MEAL_LABELS }
        (about.logged ?: category)?.let { what -> loggedTimes(what, s, by, out); return }
        val sources = mutableSetOf<String>()
        about.moment?.let { m -> momentLine(m, out); return }
        for (h in about.habits) {
            val (moments, later) = firstTimes(h, s)
            moments.forEach { sources += it.source }
            val windows = scores(h).days.associate { date(it.day) to it.window }
            out.line(timeLine(name(h), moments, s, later, by, page = pageWords(moments, windows)))
            out.count(moments.size)
        }
        if (about.tasks) {
            val done = d.taskDone.filter { s.has(date(it.completedAt)) && (about.taskFilter?.invoke(it) ?: true) }
            val ms = done.map { Moment(date(it.completedAt), minuteOf(it.completedAt), "finished") }
            if (ms.isNotEmpty()) sources += "finished"
            out.line(timeLine("Tasks finished", ms, s, 0, by, perDay = false))
            out.count(ms.size)
        }
        out.means = sources.joinToString(" or ") { when (it) { "checked off" -> "when it was checked off"; "started" -> "when it was started"; "logged" -> "when it was logged"; else -> "when it was finished" } }
        if (about.habits.isEmpty() && !about.tasks) out.line("Nothing to look at.")
    }

    /**
     * The habit page's own words for the same days (HabitPageText): check-offs are "usually done
     * by" the time 3 in 4 days were done by; starts are "usually" the middle half. Days outside a
     * planned window are counted apart, as the page does. So the voice and the page agree.
     */
    private fun pageWords(ms: List<Moment>, windows: Map<LocalDate, com.chiraglabs.meru.data.PlanWindow?>): String? {
        if (ms.size < 3) return null
        val inside = ms.filter { m -> windows[m.date]?.let { w -> m.minute in w.startMinute..w.endMinute } ?: true }
        val outside = ms.size - inside.size
        if (inside.isEmpty()) return "all $outside outside the planned time"
        val rotate = typicalOf(inside.map { it.minute }).let { t -> t.lo > t.hi }
        val xs = inside.map { if (rotate) (it.minute + 720) % 1440 else it.minute }.sorted()
        val back = { m: Int -> if (rotate) (m + 720) % 1440 else m }
        val checked = inside.count { it.source == "checked off" } * 2 >= inside.size
        val words = if (checked) "usually done by ${hm(back(xs[(xs.size * 3 / 4).coerceAtMost(xs.size - 1)]))}" else {
            val lo = back(xs[xs.size / 4]); val hi = back(xs[(xs.size * 3 / 4).coerceAtMost(xs.size - 1)])
            if (lo == hi) "usually at ${hm(lo)}" else "usually ${hm(lo)}–${hm(hi)}"
        }
        return words + if (outside > 0) " ($outside outside the planned time)" else ""
    }

    private fun timeLine(title: String, ms: List<Moment>, s: Span, later: Int, by: String, perDay: Boolean = true, page: String? = null): String {
        val tail = if (later > 0) " ($later logged later, times not known)" else ""
        val unit = if (perDay) "days" else "times"
        return when {
            ms.isEmpty() -> "$title: no times recorded$tail"
            s.length == 1L -> "$title: ${ms.joinToString(", ") { hm(it.minute) }} on ${s.from.format(DAY)}$tail"
            ms.size < 3 -> "$title: only ${ms.size} ${if (ms.size == 1) "time" else "times"}: ${ms.joinToString(", ") { "${it.date.format(SHORT)} ${hm(it.minute)}" }}$tail"
            else -> {
                val t = typical(ms.map { it.minute })
                val base = if (page != null) "$title: $page; middle ${hm(t.median)} over ${ms.size} $unit, earliest ${hm(t.lo)}, latest ${hm(t.hi)}$tail"
                    else "$title: usually ${hm(t.median)} (middle of ${ms.size} $unit), earliest ${hm(t.lo)}, latest ${hm(t.hi)}$tail"
                if (by == "weekday") base + "; " + byWeekday(ms) else base
            }
        }
    }

    private fun byWeekday(ms: List<Moment>): String {
        val wk = ms.filter { it.date.dayOfWeek.value <= 5 }
        val we = ms.filter { it.date.dayOfWeek.value > 5 }
        val parts = mutableListOf<String>()
        if (wk.size >= 2) parts += "weekdays ${hm(typical(wk.map { it.minute }).median)} (${wk.size})"
        if (we.size >= 2) parts += "weekends ${hm(typical(we.map { it.minute }).median)} (${we.size})"
        return parts.joinToString(", ").ifEmpty { "too few to split by weekday" }
    }

    internal data class Typical(val median: Int, val lo: Int, val hi: Int)

    /** Median, earliest and latest; times that straddle midnight (a bedtime at 23:40 and 00:20) are kept together. */
    internal fun typical(minutes: List<Int>): Typical = typicalOf(minutes)

    private fun momentLine(m: MomentEntity, out: Answer) {
        out.line("${m.name} is a moment in Your day, planned for ${hm(m.minuteOfDay)}. Meru keeps no record of when it actually happens.")
        out.basis = "the plan"
    }

    // ---------------------------------------------------------------- the day log

    private val sleepWords = setOf("sleep", "slept", "bed", "bedtime", "night")
    private val wakeWords = setOf("wake", "woke", "waking", "morning", "up")

    /** "lunch", "sleep" or "wake" when the day log has such entries and the words ask for one. */
    private fun loggedSubject(words: String): String? {
        val ws = words.split(Regex("[^\\p{L}]+")).toSet()
        val meal = MEAL_LABELS.firstOrNull { it in ws }
        if (meal != null && events.any { it.kind == DayLogKind.MEAL.ordinal && it.label == meal }) return meal
        if (ws.any { it in wakeWords } && events.any { it.kind == DayLogKind.WAKE.ordinal }) return "wake"
        if (ws.any { it in sleepWords } && events.any { it.kind == DayLogKind.SLEEP.ordinal }) return "sleep"
        return null
    }

    /** The night a bedtime belongs to: 00:20 on the 14th is the night of the 13th. */
    private fun nightOf(at: Long): LocalDate = date(at - 12 * 3_600_000L)

    private fun isNap(e: DayLogEntity) = minuteOf(e.at) in (10 * 60) until (18 * 60)

    private fun loggedTimes(what: String, s: Span, by: String, out: Answer) {
        val ms = when (what) {
            "sleep" -> events.filter { it.kind == DayLogKind.SLEEP.ordinal && !isNap(it) && s.has(nightOf(it.at)) }.map { Moment(nightOf(it.at), minuteOf(it.at), "said") }
            "wake" -> events.filter { it.kind == DayLogKind.WAKE.ordinal && s.has(date(it.at)) }.map { Moment(date(it.at), minuteOf(it.at), "said") }
            else -> events.filter { it.kind == DayLogKind.MEAL.ordinal && it.label == what && s.has(date(it.at)) }.map { Moment(date(it.at), minuteOf(it.at), "said") }
        }
        val title = when (what) { "sleep" -> "Bedtime"; "wake" -> "Waking"; else -> what.replaceFirstChar { it.uppercase() } }
        out.line(timeLine(title, ms, s, 0, by, perDay = false)
            .replace(" times", when (what) { "sleep" -> " nights"; "wake" -> " mornings"; else -> " times" }))
        out.count(ms.size)
        out.means = "when you said it, or the time you gave"
    }

    private fun sleep(s: Span, out: Answer) {
        val beds = events.filter { it.kind == DayLogKind.SLEEP.ordinal && !isNap(it) && s.has(nightOf(it.at)) }
        val wakes = events.filter { it.kind == DayLogKind.WAKE.ordinal }
        // A night: the last bedtime before a waking within 16 hours.
        val nights = beds.groupBy { nightOf(it.at) }.mapNotNull { (night, bs) ->
            val bed = bs.maxBy { it.at }
            val wake = wakes.firstOrNull { it.at > bed.at && it.at - bed.at < 16 * 3_600_000L }
            Triple(night, bed, wake)
        }.sortedBy { it.first }
        out.count(nights.size)
        out.means = "bedtime is when you said good night (or the time you gave); sleep runs to when you said you woke"
        if (nights.isEmpty()) { out.line("No bedtimes logged."); return }
        val slept = nights.mapNotNull { (_, b, w) -> w?.let { (it.at - b.at) / 60_000.0 } }
        if (nights.size == 1) {
            val (n, b, w) = nights.single()
            out.line("Night of ${n.format(DAY)}: asleep ${hm(minuteOf(b.at))}" + (w?.let { ", woke ${hm(minuteOf(it.at))}, ${duration((it.at - b.at) / 60_000.0)} of sleep" } ?: ", no waking logged"))
            return
        }
        out.line(timeLine("Bedtime", nights.map { Moment(it.first, minuteOf(it.second.at), "said") }, s, 0, "", perDay = false).replace(" times", " nights"))
        val wm = nights.mapNotNull { (n, _, w) -> w?.let { Moment(n, minuteOf(it.at), "said") } }
        if (wm.isNotEmpty()) out.line(timeLine("Waking", wm, s, 0, "", perDay = false).replace(" times", " mornings"))
        if (slept.size >= 2) out.line("Slept ${duration(slept.average())} a night on average (${slept.size} nights), shortest ${duration(slept.min())}, longest ${duration(slept.max())}")
        else if (slept.size == 1) out.line("Only 1 night with both times: ${duration(slept.single())} of sleep")
        val missing = nights.count { it.third == null }
        if (missing > 0) out.line("$missing ${plural(missing, "night")} without a waking time")
        val naps = events.count { it.kind == DayLogKind.SLEEP.ordinal && isNap(it) && s.has(date(it.at)) }
        if (naps > 0) out.line("Naps: $naps")
    }

    private fun meals(about: About, s: Span, out: Answer) {
        val only = (about.logged ?: about.habits.singleOrNull()?.logActivity ?: about.title.lowercase().removePrefix("have ").removePrefix("eat ")).takeIf { it in MEAL_LABELS }
        val es = events.filter { (only == null || it.label == only) && (it.kind == DayLogKind.MEAL.ordinal || it.kind == DayLogKind.SNACK.ordinal || it.kind == DayLogKind.DRINK.ordinal) && s.has(date(it.at)) }
        out.count(es.size)
        out.means = "when you said it, or the time you gave"
        if (es.isEmpty()) { out.line("No meals logged."); return }
        val groups = es.groupBy { e -> when (e.kind) { DayLogKind.SNACK.ordinal -> "snacks"; DayLogKind.DRINK.ordinal -> "drinks"; else -> e.label.ifEmpty { "meals" } } }
        for (name in listOf("breakfast", "lunch", "dinner", "meals", "snacks", "drinks")) {
            if (only != null && name != only) continue
            val g = groups[name] ?: continue
            val ms = g.map { Moment(date(it.at), minuteOf(it.at), "said") }
            val time = if (name in MEAL_LABELS) timeLine(name.replaceFirstChar { it.uppercase() }, ms, s, 0, "", perDay = false) else
                "${name.replaceFirstChar { it.uppercase() }}: ${g.size}"
            val top = com.chiraglabs.meru.data.logFoods(g).take(3)
            out.line(time + if (top.isNotEmpty()) "; most often " + top.joinToString(", ") { "${it.first} (${it.second})" } else "")
        }
    }



    private fun notes(about: String, s: Span, out: Answer) {
        val words = about.lowercase().trim()
        val ns = d.notes.filter { s.has(date(it.createdAt)) && (words.isEmpty() || words == "notes" || matches(words, it.text)) }
        out.count(ns.size)
        if (ns.isEmpty()) { out.line(if (words.isEmpty() || words == "notes") "No notes." else "No notes about \"$about\"."); return }
        ns.asReversed().forEach { n -> out.line("${date(n.createdAt).format(SHORT)} ${hm(minuteOf(n.createdAt))}: ${n.text.take(160)}") }
    }

    // ---------------------------------------------------------------- amount, consistency, streak, days

    private fun scores(h: HabitEntity): HabitScore = PlanScore.score(h, d.book, d.completions, d.sessions, day)

    private fun amount(about: About, s: Span, out: Answer) {
        about.moment?.let { momentLine(it, out); return }
        for (h in about.habits) {
            val unit = unitOf(h)
            val perDay = HashMap<LocalDate, Double>()
            if (h.isAccumulating) d.counts.filter { it.habitId == h.id && s.has(date(it.day)) }.forEach { perDay.merge(date(it.day), it.amount, Double::plus) }
            else d.completions.filter { it.habitId == h.id && s.has(date(it.day)) }.forEach { perDay.merge(date(it.day), it.value, Double::plus) }
            val active = perDay.filterValues { it > 0 }
            val total = active.values.sum()
            out.count(active.size)
            if (active.isEmpty()) { out.line("${name(h)}: nothing logged"); continue }
            out.line(when (h.trackingMode) {
                TrackingMode.DONE.ordinal -> "${name(h)}: done on ${active.size} ${plural(active.size, "day")}"
                TrackingMode.MINUTES.ordinal -> "${name(h)}: ${duration(total)} on ${active.size} ${plural(active.size, "day")}" + goal(h, s)
                else -> "${name(h)}: ${num(total)} $unit on ${active.size} ${plural(active.size, "day")}, ${num(Math.round(total / active.size * 10) / 10.0)} a day" + goal(h, s) + mostly(h, s)
            })
        }
        if (about.tasks) out.line("For tasks, ask with measure tasks_done.")
    }

    /**
     * The habit page's count line (HabitPageText.logSentence): the tightest stretch of the day
     * holding 60% of the entries, in whole hours. Counts logged later don't count: their time isn't known.
     */
    private fun mostly(h: HabitEntity, s: Span): String {
        val minutes = d.counts.filter { it.habitId == h.id && it.amount > 0 && s.has(date(it.day)) && date(it.createdAt) == date(it.day) }
            .flatMap { c -> List(c.amount.toInt().coerceIn(1, 50)) { minuteOf(c.createdAt) } }.sorted()
        if (minutes.size < 3) return ""
        val need = Math.ceil(minutes.size * 0.6).toInt().coerceAtLeast(1)
        val start = (0..minutes.size - need).minByOrNull { minutes[it + need - 1] - minutes[it] } ?: 0
        val loH = minutes[start] / 60
        val hiH = (minutes[start + need - 1] + 59) / 60
        return "; mostly " + if (hiH <= loH) hm(loH * 60) else "${hm(loH * 60)}–${hm(hiH * 60)}"
    }

    private fun goal(h: HabitEntity, s: Span): String {
        if (h.isAccumulating) return ""
        val kept = scores(h).days.count { s.has(date(it.day)) && it.state == DayState.KEPT }
        val target = if (h.trackingMode == TrackingMode.MINUTES.ordinal) duration(h.target) else "${num(h.target)} ${unitOf(h)}"
        return "; daily goal of $target met on $kept ${plural(kept, "day")}"
    }

    private fun consistency(about: About, s: Span, by: String, out: Answer) {
        about.moment?.let { momentLine(it, out); return }
        for (h in about.habits.filter { !it.isAccumulating }) {
            val ds = scores(h).days.filter { s.has(date(it.day)) }
            val kept = ds.count { it.state == DayState.KEPT }
            val part = ds.count { it.state == DayState.PART }
            val missed = ds.filter { it.state == DayState.MISSED }
            val rest = ds.count { it.state == DayState.SKIPPED }
            val planned = kept + part + missed.size
            out.count(planned)
            if (planned == 0) { out.line("${name(h)}: no planned days decided yet${if (ds.any { it.state == DayState.OPEN }) " (today is still open)" else ""}"); continue }
            val onPlan = ds.count { it.onPlan }
            var line = "${name(h)}: kept $kept of $planned planned ${plural(planned, "day")}" +
                (if (part > 0) ", part done $part" else "") + ", missed ${missed.size}" +
                (if (rest > 0) "; rest or paused $rest" else "") +
                (if (ds.any { it.window != null }) "; started on plan $onPlan" else "")
            if (by == "weekday" && missed.size >= 2) {
                val worst = missed.groupingBy { date(it.day).dayOfWeek }.eachCount().maxByOrNull { it.value }!!
                line += "; missed most on ${worst.key.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)} (${worst.value})"
            }
            out.line(line)
        }
        for (h in about.habits.filter { it.isAccumulating }) out.line("${name(h)} is a running total with no daily goal; ask for amount.")
    }

    private fun streak(about: About, out: Answer) {
        for (h in about.habits.filter { !it.isAccumulating }) {
            val sc = scores(h)
            val now = pct(sc.strength)
            val change = now - pct(sc.strengthWeekAgo)
            out.line("${name(h)}: streak ${sc.streak} ${plural(sc.streak, "day")}, best ${sc.best}; strength $now%" +
                when { change > 0 -> ", up $change this week"; change < 0 -> ", down ${-change} this week"; else -> ", same as a week ago" })
            out.count(1)
        }
        for (h in about.habits.filter { it.isAccumulating }) out.line("${name(h)} is a running total with no daily goal; ask for amount.")
        out.basis = "every day since each habit began"
    }

    private fun days(about: About, s: Span, out: Answer) {
        if (s.length > 14) { out.line("Pick at most 14 days for a day-by-day answer."); return }
        val scored = about.habits.filter { !it.isAccumulating }
        for (h in scored.take(4)) {
            val times = firstTimes(h, s).first.associateBy { it.date }
            val ds = scores(h).days.filter { s.has(date(it.day)) }.associateBy { date(it.day) }
            val parts = generateSequence(s.from) { it.plusDays(1) }.takeWhile { !it.isAfter(s.to) }.map { dt ->
                val st = ds[dt]?.state
                val word = when (st) { DayState.KEPT -> "kept"; DayState.PART -> "part done"; DayState.MISSED -> "missed"; DayState.SKIPPED -> "rest"; DayState.OPEN -> "still open"; else -> "not planned" }
                "${dt.format(SHORT)} $word" + (times[dt]?.let { " ${hm(it.minute)}" } ?: "")
            }
            out.line("${name(h)}: ${parts.joinToString(" · ")}")
            out.count(ds.size)
        }
        if (scored.size > 4) out.more(scored.size - 4)
        for (h in about.habits.filter { it.isAccumulating }) out.line("${name(h)} is a running total with no daily goal; ask for amount.")
    }

    // ---------------------------------------------------------------- a whole day

    private fun log(s: Span, notes: Boolean, out: Answer): Unit? {
        if (s.length > 3) { lastMiss = err("log covers at most 3 days; use a shorter range"); return null }
        data class E(val at: Long?, val text: String)
        val es = mutableListOf<E>()
        val titles = d.habits.associate { it.id to it.title }
        val linked = d.dayLog.mapNotNull { it.sessionId }.toSet()
        val checks = d.sessions.filter { it.id in linked }.associateBy { it.id }
        d.sessions.filter { it.id !in linked && s.has(date(it.day)) }.forEach { e ->
            // A count log's zero-minute marker is not a session; its count event below is the record.
            if (e.source != EffortSource.CHECKIN.ordinal && e.minutes == 0.0) return@forEach
            val trusted = !e.loggedLater && date(e.startedAt) == date(e.day)
            val what = when (e.source) {
                EffortSource.CHECKIN.ordinal -> "${e.habitTitle} checked off"
                else -> "${e.habitTitle} ${duration(e.minutes)}" + if (e.source == EffortSource.TIMER.ordinal) " (timer)" else ""
            } + if (notes && e.note.isNotBlank()) ", note: \"${e.note.take(80)}\"" else ""
            es += E(if (trusted) e.startedAt else null, what)
        }
        d.counts.filter { s.has(date(it.day)) && it.amount != 0.0 }.forEach { c ->
            val h = d.habits.firstOrNull { it.id == c.habitId }
            val trusted = date(c.createdAt) == date(c.day)
            es += E(if (trusted) c.createdAt else null, "${titles[c.habitId] ?: "A habit"} ${if (c.amount > 0) "+" else ""}${num(c.amount)} ${h?.let { unitOf(it) } ?: ""}".trim())
        }
        d.taskDone.filter { s.has(date(it.completedAt)) }.forEach { es += E(it.completedAt, "Done: ${it.titleSnapshot}") }
        d.tasks.forEach { t -> decodeChecklist(t.checklistJson).forEach { c -> c.completedAt?.takeIf { s.has(date(it)) }?.let { es += E(it, "Ticked ${c.title} (${t.title})") } } }
        d.dayLog.filter { s.has(date(it.at)) }.forEach { e ->
            es += E(e.at, when (e.kind) {
                DayLogKind.SLEEP.ordinal -> "Went to sleep"; DayLogKind.WAKE.ordinal -> "Woke up"
                DayLogKind.SNACK.ordinal -> "Snack"; DayLogKind.DRINK.ordinal -> "Drink"; else -> e.label.replaceFirstChar { it.uppercase() }.ifEmpty { "Meal" }
            } + (if (e.what.isNotBlank()) ": ${e.what}" else "") +
                (checks[e.sessionId]?.let { " (${it.habitTitle} checked off)" } ?: ""))
        }
        if (notes) d.notes.filter { s.has(date(it.createdAt)) }.forEach { es += E(it.createdAt, "Note: ${it.text.take(120)}") }
        val timed = es.filter { it.at != null }.sortedBy { it.at }
        val untimed = es.filter { it.at == null }
        timed.forEach { e -> out.line((if (s.length > 1) date(e.at!!).format(SHORT) + " " else "") + hm(minuteOf(e.at!!)) + " " + e.text) }
        if (untimed.isNotEmpty()) out.line("Logged later, time not known: " + untimed.joinToString(", ") { it.text })
        if (es.isEmpty()) out.line("Nothing recorded.")
        out.count(es.size)
        out.means = "the time each was done, started, checked off or logged"
        return Unit
    }

    // ---------------------------------------------------------------- tasks

    private fun tasksDone(about: About, s: Span, by: String, out: Answer) {
        val done = d.taskDone.filter { s.has(date(it.completedAt)) && (about.taskFilter?.invoke(it) ?: true) }.sortedBy { it.completedAt }
        out.count(done.size)
        if (done.isEmpty()) { out.line("No tasks finished."); openLine(out); return }
        val byId = d.tasks.associateBy { it.id }
        var onTime = 0; var unknown = 0; var noDue = 0
        val late = mutableListOf<String>()
        val took = mutableListOf<Long>()
        done.forEach { c ->
            val t = c.taskId?.let { byId[it] }
            when {
                t == null || t.recurrence != null || t.recurAfterDays != null -> unknown++
                t.dueAt == null -> noDue++
                else -> {
                    val lateBy = if (t.allDay) ChronoUnit.DAYS.between(date(t.dueAt), date(c.completedAt)).let { if (it > 0) "${it} ${plural(it.toInt(), "day")} late" else null }
                        else (c.completedAt - t.dueAt).takeIf { it > 60_000 }?.let { ms -> lateWords(ms) }
                    if (lateBy == null) onTime++ else late += "${c.titleSnapshot.take(80)} ($lateBy)"
                }
            }
            if (t != null && t.recurrence == null && t.recurAfterDays == null) took += c.completedAt - t.createdAt
        }
        out.line("${done.size} ${plural(done.size, "task")} finished: " + listOfNotNull(
            "$onTime on time".takeIf { onTime > 0 }, "${late.size} late".takeIf { late.isNotEmpty() },
            "$noDue without a due date".takeIf { noDue > 0 }, "$unknown repeating or deleted, so on time isn't known".takeIf { unknown > 0 },
        ).joinToString(", "))
        if (late.isNotEmpty()) out.line("Late: " + late.take(3).joinToString(", ") + if (late.size > 3) " and ${late.size - 3} more" else "")
        out.line("Finished: " + done.take(5).joinToString(", ") { it.titleSnapshot.take(80) } + if (done.size > 5) " and ${done.size - 5} more" else "")
        if (took.size >= 3) out.line("From added to done, usually ${lateWords(took.sorted()[took.size / 2])} (middle of ${took.size})")
        if (by == "weekday" && done.size >= 3) {
            val top = done.groupingBy { date(it.completedAt).dayOfWeek }.eachCount().maxByOrNull { it.value }!!
            out.line("Most on ${top.key.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)}s (${top.value})")
        }
        openLine(out)
        out.means = "on time means done by the due time (or the due day, for all-day tasks)"
    }

    private fun openLine(out: Answer) {
        val open = d.tasks.filter { !it.done }
        val overdue = open.count { t -> val due = t.dueAt; due != null && (if (t.allDay) date(due).isBefore(today) else due < now) }
        out.line("Open now: ${open.size}" + if (overdue > 0) ", $overdue overdue" else "")
    }

    private fun sessions(about: About, s: Span, notes: Boolean, out: Answer) {
        for (h in about.habits) {
            if (h.isAccumulating) {
                out.line("${name(h)} is a running total with no daily goal; ask for amount.")
                continue
            }
            val ss = d.sessions.filter { it.habitId == h.id && s.has(date(it.day)) && it.minutes > 0 && it.source != EffortSource.CHECKIN.ordinal }
            out.count(ss.size)
            if (ss.isEmpty()) { if (about.habits.size == 1) out.line("${name(h)}: no timed or logged sessions"); continue }
            val longest = ss.maxBy { it.minutes }
            out.line("${name(h)}: ${ss.size} ${plural(ss.size, "session")}, ${duration(ss.sumOf { it.minutes })} in all, longest ${duration(longest.minutes)} (${date(longest.day).format(SHORT)}), " +
                "typical ${duration(ss.map { it.minutes }.sorted()[ss.size / 2])}")
            if (notes) ss.filter { it.note.isNotBlank() }.takeLast(3).forEach { out.line("  ${date(it.day).format(SHORT)}: \"${it.note.take(80)}\"") }
        }
        if (out.lines.isEmpty()) out.line("No timed or logged sessions.")
    }

    // ---------------------------------------------------------------- plan

    private fun plan(about: About, out: Answer) {
        about.moment?.let { momentLine(it, out); return }
        val momentNames = d.moments.associate { it.id to it.name }
        for (h in about.habits.take(8)) {
            val v = d.book.versionFor(h, day)
            val w = d.book.plannedWindowFor(h, day)
            val how = when (v.planKind) {
                PlanKind.MOMENT.ordinal -> "after ${v.momentId?.let { momentNames[it] } ?: "a moment"}"
                PlanKind.AFTER_HABIT.ordinal -> "after ${d.habits.firstOrNull { it.id == v.afterHabitId }?.title ?: "another habit"}"
                PlanKind.CLOCK.ordinal -> "at a set time"
                else -> "any time"
            }
            out.line("${name(h)}: " + (w?.let { "planned ${hm(it.startMinute)}–${hm(it.endMinute.coerceAtMost(24 * 60 - 1))}, $how" } ?: "planned $how, no set time"))
            out.count(1)
        }
        if (about.habits.size > 8) out.more(about.habits.size - 8)
        out.basis = "the plan as it stands today"
    }

    // ---------------------------------------------------------------- words

    private inner class Answer(val span: Span) {
        val lines = mutableListOf<String>()
        private var points = 0
        private var hidden = 0
        var means: String? = null
        var basis: String? = null
        fun line(s: String) { if (lines.size < MAX_LINES) lines += s else hidden++ }
        fun count(n: Int) { points += n }
        fun more(n: Int) { hidden += n }
        fun json(): JSONObject = JSONObject().put("ok", true).put("range", span.label)
            .put("basis", basis ?: "$points ${plural(points, "record")} in this range")
            .apply { means?.takeIf { it.isNotBlank() }?.let { put("means", it) } }
            .put("answer", JSONArray(lines + (if (hidden > 0) listOf("and $hidden more not shown") else emptyList())))
    }

    /** A name as said back: long ones cut, so a 1,000-letter title can't fill an answer. */
    private fun name(h: HabitEntity) = if (h.title.length > 80) h.title.take(79) + "…" else h.title

    private fun unitOf(h: HabitEntity) = h.unitLabel?.takeIf { it.isNotBlank() } ?: h.unit.ifBlank { if (h.trackingMode == TrackingMode.MINUTES.ordinal) "minutes" else "times" }
    private fun date(ms: Long): LocalDate = d.book.localDate(ms)
    private fun minuteOf(ms: Long): Int = Instant.ofEpochMilli(ms).atZone(zone).let { it.hour * 60 + it.minute }
    private fun err(msg: String) = JSONObject().put("error", msg)

    companion object {
        val MEASURES = listOf("times", "amount", "consistency", "streak", "days", "log", "tasks_done", "sessions", "plan", "sleep", "meals", "notes")
        private val MEAL_LABELS = listOf("breakfast", "lunch", "dinner")
        private val WHOLE = setOf("notes", "sleep", "log")
        private val COMPARABLE = setOf("times", "amount", "consistency", "tasks_done", "sessions")
        private const val MAX_LINES = 8
        private val ID = Regex("^[ht]\\d+$")
        private val STOP = setOf("the", "my", "a", "an", "of", "to", "do", "did", "i", "when", "usually", "have", "had", "time")
        private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
        private val DAY_YEAR = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)
        private val SHORT = DateTimeFormatter.ofPattern("EEE d", Locale.ENGLISH)

        fun hm(minute: Int): String { val m = ((minute % 1440) + 1440) % 1440; return String.format(Locale.ROOT, "%02d:%02d", m / 60, m % 60) }
        fun num(x: Double) = VoiceActions.num(x)
        fun pct(x: Double) = Math.round(x * 100).toInt()
        fun plural(n: Int, w: String) = if (n == 1) w else w + "s"

        fun duration(minutes: Double): String {
            val m = Math.round(minutes).toInt()
            return when { m < 60 -> "$m min"; m % 60 == 0 -> "${m / 60} h"; else -> "${m / 60} h ${m % 60} min" }
        }

        fun lateWords(ms: Long): String {
            val min = ms / 60_000
            return when { min < 60 -> "$min min"; min < 48 * 60 -> "${min / 60} h"; else -> "${min / (24 * 60)} days" }
        }

        /**
         * Median, earliest and latest of times of day. Times that straddle midnight are read
         * on a clock turned by 12 hours when that makes them closer together, so 23:40 and
         * 00:20 are 40 minutes apart, not 23 hours.
         */
        fun typicalOf(minutes: List<Int>): Typical = com.chiraglabs.meru.data.logTimes(minutes).let {
            Typical(it.median, it.lo, it.hi)
        }
    }
}
