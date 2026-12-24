package com.chiraglabs.meru.live

import com.chiraglabs.meru.live.EventCard.Act
import com.chiraglabs.meru.live.EventCard.Button
import com.chiraglabs.meru.live.EventCard.Choice
import com.chiraglabs.meru.live.EventCard.Kind
import com.chiraglabs.meru.live.EventCard.Line
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Every rule about events that are spoken. The model proposes; this holds the request against
 * what the person said and against the event as it is right now, asks one question when it
 * can't tell, and words what really happened. It runs on Meru's side, over whichever
 * [EventBook] it is given, so the pretend Meru and the real one can't drift apart.
 *
 * `heard` holds only the sentences that count for a request: the one just said, and the ones
 * before it that Live's own questions followed. Calls come one at a time.
 */
class VoiceEvents(
    private val book: EventBook,
    private val tasks: TaskBook,
    private val words: EventWording,
    private val now: () -> Long,
    private val zone: ZoneId,
    /** The reminder picked for new things; null when none was ever picked. */
    private val usual: suspend () -> Int?,
    /** The first reference's number. Meru starts somewhere else each time, so one from before a restart means nothing. */
    first: Int = 1,
    /** Dates to look at before they're added. Meru's sheet and voice share one. */
    val desk: DatesDesk = DatesDesk(),
) {
    private val today: LocalDate get() = Instant.ofEpochMilli(now()).atZone(zone).toLocalDate()

    // ---------------------------------------------------------------- references

    private var nextRef = first
    private val refs = LinkedHashMap<String, Thing>()
    private val refOf = HashMap<String, String>()
    /** The last one shown or saved, and the last list: what "it" and "the second one" mean. */
    private var focus: Thing? = null
    private var listed: List<Thing> = emptyList()
    /** The calendars that leave the last look in doubt, because they aren't syncing. */
    private var doubted: List<String> = emptyList()

    private fun ref(t: Thing): String {
        t.task?.let { return it.id }
        // Two days of a repeating event are two things to the model.
        val key = t.key + if (t.event?.repeats != null) ":${t.begin}" else ""
        return refOf.getOrPut(key) { "e${nextRef++}" }.also { refs[it] = t }
    }

    // ---------------------------------------------------------------- the open question

    private class Question(val at: Long, val asked: JSONObject, val lasts: Long, val answer: (SaidWords) -> (suspend () -> Outcome)?) { var misses = 0 }
    private var question: Question? = null
    /** What the last card's choices and buttons do. A new card replaces them. */
    private var taps: Map<String, suspend () -> Outcome> = emptyMap()
    private var nextTap = 1

    /** Something else was saved: the question isn't what they're talking about any more. */
    fun close() { question = null }

    private fun open(): Question? = question?.takeIf { now() - it.at < it.lasts }.also { if (it == null) question = null }

    /** A tap on the card. It is its own request, so the words said before it are never read for it. */
    suspend fun answer(a: JSONObject): Outcome {
        if (desk.now.value != null) when (a.optString("id")) { DatesDesk.ADD -> return addDates(); DatesDesk.SEE -> return notSeen(SaidWords("", today)) }
        val act = taps[a.optString("id")] ?: return Outcome(fail("that question is closed", card(Kind.FAIL, "NOT CHANGED", "That question has closed. Say it again")))
        question = null
        taps = emptyMap()
        return act()
    }

    private fun tap(act: suspend () -> Outcome): String = "q${nextTap++}".also { taps = taps + (it to act) }

    /** The answer to an open question, or null when the sentence isn't one. */
    private suspend fun answered(heard: List<String>): Outcome? {
        val q = open() ?: return null
        val said = SaidWords(heard.last(), today)
        if (said.blank) return null
        if (said.refuses) {
            question = null; taps = emptyMap(); desk.putAway()
            return Outcome(JSONObject().put("ok", true).put("changed", false).put("say", "Okay. Nothing changed."))
        }
        q.answer(said)?.let { act -> question = null; taps = emptyMap(); return act() }
        if (said.asksChange || ADDS.containsMatchIn(said.text.lowercase())) { question = null; return null }
        if (++q.misses < 2) return Outcome(q.asked)
        question = null
        return Outcome(fail("they didn't pick one, so nothing changed. Say so and stop."))
    }

    private fun ask(say: String, card: EventCard, lasts: Long = OPEN_MS, answer: (SaidWords) -> (suspend () -> Outcome)?): Outcome {
        val asked = JSONObject().put("needs_answer", true).put("say", say).put(EventCard.KEY, card.json())
        question = Question(now(), asked, lasts, answer)
        return Outcome(asked)
    }

    // ---------------------------------------------------------------- may voice look at all

    /** Why not, or null when it may. [held] is carried on with once they turn it on, or choose a calendar. */
    private fun shut(heard: List<String>, held: suspend () -> Outcome, toTasks: (suspend () -> Outcome)?, wanted: Boolean = false): Outcome? {
        val state = book.state()
        val google = wanted || GOOGLE.containsMatchIn(heard.joinToString(" ").lowercase())
        return when (state) {
            BookState.READY -> null
            BookState.OFF, BookState.ASK_AGAIN -> {
                if (state == BookState.OFF && !google) return Outcome(
                    if (toTasks != null) JSONObject().put("elsewhere", "tasks")
                    else JSONObject().put("error", "voice isn't allowed to see their Google Calendar. If they asked when they are free, use plan with do free. Otherwise answer from Meru's own tasks and habits. Only if they asked about their calendar, say it can be turned on in Settings."),
                )
                taps = emptyMap()
                val on = tap(held)
                val buttons = listOf(Button("Turn on", Act.TURN_ON, on, main = true)) +
                    if (toTasks != null) Button("Keep it in Meru", Act.ANSWER, tap(toTasks)) else Button("Not now", Act.ANSWER, tap { Outcome(JSONObject().put("ok", true).put("changed", false).put("say", "Okay.")) })
                val card = EventCard(Kind.ASK, "YOUR TURN", "Voice can’t use Google Calendar yet", if (toTasks != null) listOf(Line("Nothing is saved so far.")) else emptyList(), buttons = buttons)
                ask("Voice can't use Google Calendar yet. Ask them to tap Turn on" + (if (toTasks != null) ", or to keep it in Meru." else "."), card) { said ->
                    toTasks?.takeIf { KEEP.containsMatchIn(said.text.lowercase()) }
                }
            }
            BookState.NO_ACCESS -> Outcome(fail("Android has calendar access turned off for Meru, so nothing could be looked at", noAccess()))
            BookState.NO_CALENDARS -> {
                taps = emptyMap()
                Outcome(fail("no calendars are shown in Meru yet; they can choose them in Meru's Calendar",
                    EventCard(Kind.FAIL, "CAN’T LOOK", "No calendars are shown in Meru yet", buttons = listOf(Button("Choose calendars", Act.CHOOSE_CALENDARS, tap(held), main = true)))))
            }
        }
    }

    private fun noAccess() = EventCard(Kind.FAIL, "CAN’T LOOK", "Android has calendar access turned off for Meru", buttons = listOf(Button("Open Android settings", Act.ANDROID_SETTINGS, main = true)))

    // ---------------------------------------------------------------- finding

    /** Up to 12 events, by words or by days. The only way an event's text reaches the model. */
    suspend fun find(a: JSONObject, heard: List<String>): JSONObject {
        shut(heard, held = { found(a, heard) }, toTasks = null)?.let { return it.json }
        fun date(key: String) = SentDay.of(a.optString(key))
        // "Thursday morning" says when. With a day to look at, it isn't part of a name.
        val dated = a.optString("from").isNotBlank() || a.optString("to").isNotBlank()
        val words = a.optString("words").trim()
        val query = if (!dated) words else words.lowercase().split(NOT_A_WORD).filter { it.isNotEmpty() && it !in WHEN && it !in VoiceNames.STOP }.joinToString(" ")
        for (key in listOf("from", "to")) if (a.optString(key).isNotBlank() && date(key) == null) return JSONObject().put("error", "$key must be YYYY-MM-DD")
        val from = date("from") ?: today
        val last = (SentDay.last(a.optString("to"), from) ?: if (a.optString("from").isNotBlank()) from else today.plusDays(if (query.isEmpty()) 7 else FAR)).coerceIn(from, from.plusDays(366))
        val read = book.read(midnight(from), midnight(last.plusDays(1)))
        if (read.lost) return fail("calendar access is off, so nothing could be looked at", noAccess())
        fun named(q: String) = read.events.filter { e -> VoiceNames.matches(q, e.title) || !e.busyOnly && VoiceNames.matches(q, e.place) }
        // "Night shift" is a name: the whole of it is tried before the part that can't be a time.
        val hits = (if (query.isEmpty()) read.events else named(words).ifEmpty { named(query) })
            // A repeating event once, at its next time.
            .groupBy { it.calendar.key + it.id }.values.map { days -> days.firstOrNull { it.end > now() } ?: days.first() }
            .sortedWith(compareBy({ it.firstDay(zone) }, { !it.allDay }, { it.begin }))
        val shown = hits.take(MOST).map { Thing.of(it) }
        listed = shown
        focus = shown.singleOrNull()
        return JSONObject().put("ok", true)
            .put("events", JSONArray(shown.map { t ->
                val e = t.event!!
                JSONObject().put("event", ref(t)).put("title", e.title.take(120)).put("when", plainWhen(e)).put("calendar", modelName(e.calendar)).apply {
                    if (e.place.isNotBlank() && !e.busyOnly) put("place", e.place.take(120))
                    e.repeats?.let { put("repeats", it.lowercase()) }
                    if (e.free) put("takes_up_time", false)
                    val here = book.look(e)
                    if (e.repeats != null || e.busyOnly || here != null && here.hold != BookHold.NONE) put("can_change", false)
                    if (here != null && here.hold == BookHold.SEE_ONLY && here.lead < 0 && !here.allDay && here.begin > now()) put("can_remind", true)
                }
            }))
            .put("searched", "$from to $last").apply {
                if (hits.size > shown.size) put("more", hits.size - shown.size)
                val old = read.asleep + read.stale
                if (read.unread.isNotEmpty()) put("couldnt_read", JSONArray(read.unread))
                if (old.isNotEmpty()) put("not_syncing", JSONArray(old))
                val blind = read.unread.isNotEmpty() || read.asleep.isNotEmpty()
                if (blind || old.isNotEmpty()) put("careful", listOfNotNull(
                    "Say which calendar couldn't be read.".takeIf { read.unread.isNotEmpty() }, "Say which one isn't syncing on this phone, so it may be out of date.".takeIf { old.isNotEmpty() },
                    "Never say a time is empty.".takeIf { blind },
                ).joinToString(" "))
                // Asked about a day, one that leaves their time free changes nothing. Something not found may be in any of them.
                val doubt = if (query.isEmpty()) read.asleep else if (hits.isEmpty()) old else emptyList()
                doubted = doubt
                if (doubt.isNotEmpty()) put(EventCard.KEY, asleep(doubt).json())
            }
    }

    /** The same look after a tap. Gemini isn't waiting for it any more, so the answer is on the card, and only there. */
    private suspend fun found(a: JSONObject, heard: List<String>): Outcome {
        val r = find(a, heard).put("changed", false)
        // Nothing found, and one that isn't syncing: the card for that says it all.
        if (r.has("error") || r.has(EventCard.KEY) && listed.isEmpty()) return Outcome(r)
        val unread = r.optJSONArray("couldnt_read").let { l -> (0 until (l?.length() ?: 0)).map { l!!.getString(it) } }
        val events = listed.mapNotNull { it.event }
        val more = r.optInt("more")
        val single = events.singleOrNull()
        val head = when {
            single != null -> "${single.title}, ${line(single.begin, single.end, single.allDay)}"
            events.isNotEmpty() -> "${events.size + more} events"
            unread.isNotEmpty() -> "I can’t say for sure"
            a.optString("words").isBlank() -> "Nothing on your calendar then"
            else -> "Nothing found"
        }
        val rows = if (single != null) emptyList() else events.map { Line("${it.title} · ${line(it.begin, it.end, it.allDay)}", it.calendar.color) }
        val gaps = listOfNotNull(unread.takeIf { it.isNotEmpty() }?.let { "${names(it)} couldn’t be read." }, doubted.takeIf { it.isNotEmpty() }?.let(::unsynced))
        val card = EventCard(Kind.ANSWER, "YOUR CALENDAR", head, rows + listOfNotNull(Line("and $more more").takeIf { more > 0 }) + gaps.map { Line(it, strong = true) }, buttons = if (doubted.isEmpty()) emptyList() else listOf(CHOOSE))
        return Outcome(r.put("say", "It is on their screen.").put(EventCard.KEY, card.json()))
    }

    private fun unsynced(calendars: List<String>) = "${names(calendars)} ${if (calendars.size == 1) "isn’t" else "aren’t"} syncing on this phone."
    private fun asleep(calendars: List<String>) = EventCard(Kind.ANSWER, "MERU", "I can’t say for sure. ${unsynced(calendars)}", listOf(Line("Turn on sync in Calendars to show.")), buttons = listOf(CHOOSE))

    private fun plainWhen(e: BookEvent): String {
        val day = e.firstDay(zone).format(DateTimeFormatter.ofPattern("EEE yyyy-MM-dd", Locale.ENGLISH))
        if (e.allDay) return day + (Instant.ofEpochMilli(e.end - 1).atZone(ZoneOffset.UTC).toLocalDate().let { if (it > e.firstDay(zone)) " to $it" else "" }) + ", all day"
        val end = local(e.end)
        return "$day " + hhmm(e.begin) + "-" + hhmm(e.end) + if (end.toLocalDate() > e.firstDay(zone)) " (ends ${end.toLocalDate()})" else ""
    }

    /** Two calendars of one name get numbers, so the model can tell them apart without an address. */
    private fun modelName(p: BookPlace): String {
        val same = book.shown().filter { it.name == p.name }
        return if (same.size > 1) "${p.name} ${same.indexOfFirst { it.key == p.key } + 1}" else p.name
    }

    /** On the screen their accounts tell them apart. */
    private fun cardName(p: BookPlace) = if (book.shown().count { it.name == p.name } > 1) "${p.name} (${p.account})" else p.name

    // ---------------------------------------------------------------- adding

    private class Asked(val draft: BookDraft, val remindAt: LocalTime?)

    /** `events` with title, date, start_time, end_time or minutes, end_date, place, repeat; and the reminder. */
    suspend fun add(a: JSONObject, heard: List<String>): Outcome {
        answered(heard)?.let { return it }
        if (heard.lastOrNull().isNullOrBlank()) return Outcome(unheard())
        shut(heard, held = { add(a, heard) }, toTasks = { asTasks(a, heard) })?.let { return it }
        val said = heard.map { SaidWords(it, today) }
        val rows = a.optJSONArray("events") ?: JSONArray()
        val listed = a.optBoolean("listed")
        if (!listed && EVERY.containsMatchIn(heard.last().lowercase()) || (0 until rows.length()).any { rows.getJSONObject(it).optString("repeat").let { r -> r.isNotBlank() && r != "yearly" } })
            return Outcome(JSONObject().put("error", "voice can't add an event that repeats to Google Calendar. Say so, and offer a repeating task in Meru (add_task with repeat)."))
        if (rows.length() >= EventPreparation.REVIEW || a.optBoolean("review") && rows.length() > 0) return review(a, rows, heard, open = true)
        val asked = (0 until rows.length()).map { i -> draft(rows.getJSONObject(i), a, said, listed, rows.length() == 1) ?: return Outcome(problem!!) }
        if (asked.isEmpty()) return Outcome(JSONObject().put("error", "no events given"))
        val places = book.places()
        if (places.isEmpty()) return Outcome(nowhere())
        val another = said.any { it.another }
        // "In my family calendar" is for this one only; the usual one stays.
        val to = named(places, heard) ?: book.picked() ?: return whichCalendar(places) { write(asked, it, another) }
        return write(asked, to, another)
    }

    private fun named(places: List<BookPlace>, heard: List<String>) =
        places.filter { p -> heard.any { h -> Regex("""\b${Regex.escape(p.name.lowercase())} calendar\b""").containsMatchIn(h.lowercase()) } }.singleOrNull()

    private fun nowhere() = fail("none of the calendars shown in Meru can take events", EventCard(Kind.FAIL, "NOT CHANGED", "None of your shown calendars can be added to", buttons = listOf(Button("Choose calendars", Act.CHOOSE_CALENDARS, main = true))))

    /** "Keep it in Meru": the same things as tasks. */
    private suspend fun asTasks(a: JSONObject, heard: List<String>): Outcome {
        val rows = a.optJSONArray("events") ?: JSONArray()
        val done = (0 until rows.length()).map { i -> tasks.add(taskArgs(rows.getJSONObject(i), a), heard) }
        val undo = done.mapNotNull { it.undo }
        if (done.size == 1) return done.single()
        val saved = done.count { it.json.optBoolean("ok") }
        return Outcome(JSONObject().put("ok", saved > 0).put("say", "Saved $saved tasks in Meru.")) { undo.asReversed().forEach { it() }; JSONObject().put("ok", true).put("say", "Undone: the $saved tasks just added.") }
    }

    private var problem: JSONObject? = null

    private suspend fun draft(e: JSONObject, a: JSONObject, said: List<SaidWords>, listed: Boolean, single: Boolean): Asked? {
        fun no(why: String): Asked? { problem = JSONObject().put("error", why); return null }
        val title = e.optString("title").trim()
        val date = runCatching { LocalDate.parse(e.optString("date").trim()) }.getOrNull()
        if (title.isEmpty() || date == null) return no("an event needs a title and a date YYYY-MM-DD")
        val yearly = e.optString("repeat") == "yearly"
        if (date < today && !yearly) return no("$date has passed (today is $today). Check the date with them.")
        val start = e.optString("start_time").trim().ifEmpty { null }?.let { VoiceNames.clock(it) ?: return no("start_time must be HH:MM") }
        val remindAt = a.optString("remind_at").trim().ifEmpty { null }?.takeIf { it != "none" }?.let { VoiceNames.clock(it) ?: return no("remind_at must be HH:MM or none") }
        val place = e.optString("place").trim()
        val note = e.optString("note").split(", ").filter { it.isNotBlank() && it != "time TBC" }.joinToString("\n")
        if (start == null) {
            val last = runCatching { LocalDate.parse(e.optString("end_date").trim()) }.getOrNull()?.takeIf { it >= date } ?: date
            return Asked(BookDraft(title, utc(date), utc(last.plusDays(1)), true, place, yearly = yearly, note = note), remindAt)
        }
        if (single && !listed && !e.optBoolean("converted") && !allows(said, start)) return no("they didn't say $start. Use the time they said, or ask.")
        val begin = moment(date, start)
        val spokeLength = listed || said.any { it.whole.length }
        val end = e.optString("end_time").trim().ifEmpty { null }?.takeIf { spokeLength }?.let { VoiceNames.clock(it) }
        val minutes = e.optInt("minutes").takeIf { spokeLength && it in 1 until 24 * 60 }
        val until = when {
            // An end before the start is the next day's.
            end != null -> moment(if (end > start) date else date.plusDays(1), end)
            else -> begin + (minutes ?: LENGTH) * 60_000L
        }
        val lead = if (a.has("remind_before")) a.optInt("remind_before").coerceIn(NO_REMINDER, 28 * 24 * 60) else usual() ?: SUGGESTED
        return Asked(BookDraft(title, begin, until, false, place, ringable(lead, begin, now()), yearly, note), null)
    }

    /** Any time in the sentences that count. A sum ("in an hour") or no time at all isn't held against it. */
    private fun allows(said: List<SaidWords>, time: LocalTime): Boolean {
        val all = said.map { it.whole }
        val times = all.flatMap { it.old.times + it.new.times }
        return times.isEmpty() || all.any { it.relative } || times.any { it.fits(time) }
    }

    private fun whichCalendar(places: List<BookPlace>, then: suspend (BookPlace) -> Outcome): Outcome {
        taps = emptyMap()
        suspend fun into(p: BookPlace): Outcome { book.pick(p); return then(p) }
        val choices = places.map { p -> Choice(tap { into(p) }, p.name, p.account, p.color) }
        return ask("Which calendar should new events go to? " + places.joinToString(", ") { modelName(it) } + ".",
            EventCard(Kind.ASK, "YOUR TURN", "Which calendar should new events go to?", listOf(Line("Asked once. Change it in Settings.")), choices)) { said ->
            val words = VoiceNames.words(said.text)
            val p = said.whole.ordinal?.let { if (it < 0) places.last() else places.getOrNull(it) }
                ?: places.filter { modelName(it).lowercase() in said.text.lowercase() }.singleOrNull()
                ?: places.filter { p -> VoiceNames.words(p.name).any { it in words } }.singleOrNull()
            p?.let { { into(it) } }
        }
    }

    /** One that may or may not have been added. Asked for again, it's looked for first. */
    private var unsure: Pair<BookDraft, () -> Booked>? = null

    private class Added(val draft: BookDraft, val undo: () -> Back, val again: (() -> Boolean)?)

    private suspend fun write(asked: List<Asked>, to: BookPlace, another: Boolean): Outcome {
        taps = emptyMap()
        val added = mutableListOf<Added>()
        val problems = mutableListOf<String>()
        var already: BookEvent? = null
        for (x in asked) {
            val d = x.draft
            val before = unsure?.takeIf { it.first.title.equals(d.title, true) && it.first.begin == d.begin }?.second?.invoke()
            if (before == null || before is Booked.Refused) {
                if (!another) twin(d, to)?.let { already = it; problems += "${d.title} is already there"; continue }
            }
            unsure = null
            when (val r = if (before == null || before is Booked.Refused) book.add(to, d) else before) {
                is Booked.Done -> added += Added(d, r.undo, null)
                is Booked.NoReminder -> added += Added(d, r.undo, r.again)
                is Booked.Unsure -> { unsure = d to r.look; if (asked.size == 1) return notSure(d, to, r.look); problems += "${d.title}: can’t tell if it was added" }
                is Booked.Refused -> {
                    if (r.why == BookWhy.ACCESS) { if (added.isEmpty()) return Outcome(fail("Android has calendar access turned off for Meru, so nothing was added", noAccess())); problems += "${d.title} wasn’t added: calendar access is off" }
                    else problems += "${d.title} wasn’t added: your phone’s calendar didn’t take it"
                }
                else -> problems += "${d.title} wasn’t added"
            }
        }
        if (added.isEmpty()) {
            already?.let { e ->
                focus = Thing.of(e)
                return Outcome(JSONObject().put("ok", true).put("changed", false).put("say", "${e.title} is already in ${modelName(e.calendar)}, ${line(e.begin, e.end, e.allDay)}. Nothing added."))
            }
            return Outcome(fail("nothing was added: the phone's calendar didn't take it", card(Kind.FAIL, "NOT CHANGED", "Your phone’s calendar didn’t take ${if (asked.size == 1) asked.first().draft.title else "them"}, so nothing was added")).put("problems", JSONArray(problems)))
        }
        // A set time on an all-day event is Meru's to ring: Android can't keep it with the event.
        val reminders = asked.filter { x -> x.remindAt != null && added.any { it.draft === x.draft } }.associate { x ->
            x.draft to tasks.add(JSONObject().put("title", x.draft.title).put("due_date", x.day().toString()).put("due_time", x.remindAt.toString()).put("remind_before", 0)
                .apply { if (x.draft.yearly) put("repeat", "every year") }, emptyList())
        }
        reminders.filterValues { !it.json.optBoolean("ok") }.keys.forEach { problems += "${it.title}: no reminder" }
        val now = added.map { x -> find(to, x.draft) }
        focus = now.singleOrNull()
        if (now.size > 1) listed = now.filterNotNull()
        val undo = undoAdds(added.toMutableList(), to, reminders.values.mapNotNull { it.undo })
        return if (asked.size == 1) one(added.single(), to, now.single(), asked.single().remindAt.takeIf { reminders.values.any { it.json.optBoolean("ok") } }, undo)
        else several(added, asked.size, to, problems, undo)
    }

    private fun Asked.day() = Instant.ofEpochMilli(draft.begin).atZone(ZoneOffset.UTC).toLocalDate()

    private fun twin(d: BookDraft, to: BookPlace): BookEvent? = around(d.begin, d.end).events
        .firstOrNull { it.calendar.key == to.key && VoiceNames.norm(it.title) == VoiceNames.norm(d.title) && it.title.isNotBlank() && it.begin == d.begin && it.allDay == d.allDay }

    /** The event just saved, as the calendar has it, so that "it" can be changed next. */
    private fun find(to: BookPlace, d: BookDraft): Thing? = around(d.begin, d.end).events
        .lastOrNull { it.calendar.key == to.key && it.title == d.title && it.begin == d.begin && it.end == d.end }?.let { Thing.of(it) }

    /** All-day events sit at midnight UTC, which can be another day here. */
    private fun around(begin: Long, end: Long) = book.read(begin - DAY, end + DAY)

    private suspend fun one(x: Added, to: BookPlace, thing: Thing?, remindAt: LocalTime?, undo: suspend () -> JSONObject): Outcome {
        val d = x.draft
        val head = "${d.title}, ${line(d.begin, d.end, d.allDay)}"
        val over = if (d.allDay) null else overlap(d.begin, d.end, thing?.key)
        val subs = mutableListOf<Line>()
        val buttons = mutableListOf<Button>()
        if (x.again != null) {
            subs += Line("In ${cardName(to)}, but without its ${reminderClock(d)} reminder", to.color, strong = true)
            buttons += remindAgain(x.again) { receipt(d, to, null, over, notice = ADDED) }
            buttons += Button("Undo", Act.UNDO)
        } else subs += Line(listOfNotNull(cardName(to), if (d.yearly) "every year" else null, reminderWords(d).takeIf { !d.allDay }).joinToString(" · "), to.color)
        remindAt?.let { subs += Line("Meru reminds you at ${words.clock(moment(today, it))} that day", task = true) }
        over?.let { subs += Line("Overlaps $it", strong = true) }
        val json = JSONObject().put("ok", true).put("say", "Added $head, in ${modelName(to)}" + (if (x.again == null && !d.allDay) ", ${reminderWords(d)}" else "") + (over?.let { ". It overlaps $it" } ?: "") + ".")
        thing?.let { json.put("event", ref(it)) }
        if (x.again != null) json.put("problems", JSONArray().put("its reminder wasn't saved; the event was"))
        return Outcome(json.put(EventCard.KEY, EventCard(Kind.DONE, "DONE", head, subs, buttons = buttons, undo = x.again == null, notice = ADDED).json()), undo)
    }

    private fun remindAgain(again: () -> Boolean, receipt: () -> EventCard): Button {
        lateinit var id: String
        suspend fun retry(): Outcome = if (again()) Outcome(JSONObject().put("ok", true).put("changed", false).put("say", "Its reminder is set.").put(EventCard.KEY, receipt().json()))
        else {
            id = tap { retry() }
            Outcome(fail("the reminder still wasn't saved", EventCard(Kind.FAIL, "NOT CHANGED", "Your phone’s calendar didn’t take the reminder", buttons = listOf(Button("Try the reminder again", Act.ANSWER, id, main = true)))))
        }
        id = tap { retry() }
        return Button("Try the reminder again", Act.ANSWER, id, main = true)
    }

    private fun receipt(d: BookDraft, to: BookPlace, old: String?, over: String?, notice: String) = EventCard(
        Kind.DONE, "DONE", "${d.title}, ${line(d.begin, d.end, d.allDay)}",
        listOfNotNull(old?.let { Line(it, old = true) }, Line(listOfNotNull(cardName(to), if (d.yearly) "every year" else null, reminderWords(d).takeIf { !d.allDay }).joinToString(" · "), to.color), over?.let { Line("Overlaps $it", strong = true) }),
        undo = true, notice = notice,
    )

    private fun several(added: List<Added>, wanted: Int, to: BookPlace, problems: List<String>, undo: suspend () -> JSONObject): Outcome {
        val names = names(added.map { it.draft.title })
        val days = added.map { day(it.draft) }.sorted()
        val leads = added.map { it.draft }.filter { !it.allDay }.map { it.lead }.distinct()
        val sub = listOfNotNull(
            if (days.first() == days.last()) words.day(days.first(), true) else dayRange(days.first(), days.last()),
            when { leads.isEmpty() -> null; leads.size > 1 -> "reminders on"; leads.single() < 0 -> "no reminders"; leads.single() == 0 -> "reminders at the start"; else -> "reminders ${lengthWords(leads.single())} before" },
        ).joinToString(" · ")
        val trouble = problems + added.filter { it.again != null }.map { "${it.draft.title} has no reminder: your phone’s calendar didn’t take it" }
        val card = EventCard(Kind.DONE, if (added.size == wanted) "DONE" else "${added.size} OF $wanted ADDED", "$names ${if (added.size == 1) "is" else "are"} in ${cardName(to)}",
            listOf(Line(sub, to.color)) + trouble.take(3).map { Line(it.trimEnd('.') + ".", strong = true) }, undo = true, notice = ADDED)
        return Outcome(JSONObject().put("ok", true).put("say", "Added ${if (added.size == wanted) "$wanted events" else "${added.size} of $wanted"}: $names, in ${modelName(to)}.")
            .put("events", JSONArray(listed.map { JSONObject().put("event", ref(it)).put("title", it.title.take(60)) }))
            .apply { if (trouble.isNotEmpty()) put("problems", JSONArray(trouble)) }.put(EventCard.KEY, card.json()), undo)
    }

    private fun notSure(d: BookDraft, to: BookPlace, look: () -> Booked): Outcome {
        val again = tap {
            when (val r = look()) {
                is Booked.Done, is Booked.NoReminder -> {
                    unsure = null
                    val x = if (r is Booked.Done) Added(d, r.undo, null) else (r as Booked.NoReminder).let { Added(d, it.undo, it.again) }
                    taps = emptyMap()
                    val t = find(to, d); focus = t
                    one(x, to, t, null, undoAdds(mutableListOf(x), to, emptyList()))
                }
                is Booked.Unsure -> { taps = emptyMap(); notSure(d, to, r.look) }
                else -> { unsure = null; Outcome(fail("it wasn't added", card(Kind.FAIL, "NOT CHANGED", "${d.title} wasn’t added. You can say it again"))) }
            }
        }
        return Outcome(fail("the phone gave no clear answer, so it isn't known whether ${d.title} was added. Say that. Don't add it again unless they ask.",
            EventCard(Kind.FAIL, "NOT SURE", "Meru can’t tell if ${d.title} was added", listOf(Line("Look before adding it again, so you don’t get two.")),
                buttons = listOf(Button("Check again", Act.ANSWER, again, main = true), Button("Open Calendar", Act.OPEN_CALENDAR, d.begin.toString())))))
    }

    /** Takes back what is still as it was saved. What someone has changed since stays, and is named. */
    private fun undoAdds(left: MutableList<Added>, to: BookPlace, reminders: List<suspend () -> JSONObject>): suspend () -> JSONObject {
        val rest = reminders.toMutableList()
        // The ones that go in at a second try are in [left] by then.
        var first: List<Added>? = null
        return {
            val before = first ?: left.toList().also { first = it }
            val all = before.size
            val names = names(before.map { it.draft.title })
            taps = emptyMap(); question = null
            val kept = mutableListOf<BookDraft>()
            var gone = 0
            left.toList().asReversed().forEach { x -> when (x.undo()) { Back.DONE, Back.GONE -> { gone++; left -= x }; Back.CHANGED -> { kept += x.draft; left -= x }; Back.NO_ANSWER -> Unit } }
            rest.toList().forEach { if (it().optBoolean("ok")) rest -= it }
            when {
                left.isNotEmpty() && gone == 0 && kept.isEmpty() -> silent()
                gone == all && left.isEmpty() -> JSONObject().put("ok", true).put("say", "Undone. $names ${if (all == 1) "is" else "are"} out of ${modelName(to)}.")
                    .put(EventCard.KEY, card(Kind.DONE, "DONE", "Undone. $names ${if (all == 1) "is" else "are"} out of ${cardName(to)}").json())
                else -> {
                    val stays = names(kept.map { it.title } + left.map { it.draft.title })
                    val why = if (kept.isNotEmpty()) "${if (kept.size == 1) "was" else "were"} changed since, so ${if (kept.size == 1) "it’s" else "they’re"} still in ${cardName(to)}" else "couldn’t be removed: your phone’s calendar didn’t answer. Try Undo again"
                    val button = kept.singleOrNull()?.takeIf { all == 1 }?.let { d -> find(to, d) ?: around(d.begin, d.end).events.firstOrNull { it.calendar.key == to.key && it.title == d.title }?.let { Thing.of(it) } }
                        ?.let { t -> Button("Open ${t.title}", Act.OPEN_EVENT, open(t)) }
                    val card = EventCard(if (gone > 0) Kind.DONE else Kind.FAIL, if (gone > 0) "$gone OF $all REMOVED" else "NOT CHANGED", "$stays $why", buttons = listOfNotNull(button), undo = left.isNotEmpty())
                    (if (gone > 0) JSONObject().put("ok", true).put("say", "Removed $gone of $all. $stays $why.").put("problems", JSONArray().put("$stays $why")) else JSONObject().put("error", "$stays $why"))
                        .apply { if (left.isNotEmpty()) put("again", true) }.put(EventCard.KEY, card.json())
                }
            }
        }
    }

    private fun silent() = JSONObject().put("error", "the phone's calendar didn't answer, so nothing was undone. They can try undo again.").put("again", true)
        .put(EventCard.KEY, EventCard(Kind.FAIL, "NOT CHANGED", "Your phone’s calendar didn’t answer. Try Undo again", undo = true).json())

    // ---------------------------------------------------------------- following

    /** What was asked about before, so the same calendar is pointed out once. */
    private val pointedOut = mutableSetOf<String>()

    /**
     * Something to follow, found or not. Nothing is opened or added here: every answer is a card, and what it
     * leads to starts with a tap. `links` and `events` are held against the search on voice's own side.
     */
    suspend fun follow(a: JSONObject, heard: List<String>): Outcome {
        // Something new said while a question is open is a new request, not a wrong answer.
        open()?.let { q -> SaidWords(heard.lastOrNull().orEmpty(), today).let { if (!it.refuses && q.answer(it) == null) question = null } }
        answered(heard)?.let { return it }
        val want = a.optString("want").trim()
        val state = book.state()
        if (state == BookState.READY || state == BookState.NO_CALENDARS) {
            val shown = book.shown().let { all -> val own = book.places().map { it.key }; all.filter { it.key !in own } }
            val here = VoiceFollow.match(want, shown)
            val it = here ?: VoiceFollow.match(want, book.hidden())
            if (it != null && pointedOut.add(it.key)) return Outcome(shownToThem(VoiceFollow.have(it, here != null),
                if (here != null) "They already follow ${modelName(it)}, and Meru shows it. Say so. Nothing to add." else "They may already have it: what Meru found is on their screen. Say only that, and that you can look for another."))
        }
        val offers = VoiceFollow.offers(a.optJSONArray("links"))
        val rows = a.optJSONArray("events") ?: JSONArray()
        return when {
            offers.size > 1 -> {
                taps = emptyMap()
                fun one(o: Offer) = Outcome(offered(o))
                val first = heard.lastOrNull()
                val card = VoiceFollow.which(offers) { o -> tap { one(o) } }
                ask("Shown to them; nothing is added. Ask which one: ${offers.joinToString("; ") { if (it.by.isEmpty()) "a site" else VoiceFollow.title(it) }}. Then call follow_calendar with want alone.", card) { said ->
                    if (said.text == first) null else VoiceFollow.choice(said, offers)?.let { { one(it) } }
                }
            }
            offers.size == 1 -> Outcome(offered(offers.single()))
            rows.length() > 0 -> {
                shut(heard, held = { follow(a, heard) }, toTasks = null, wanted = true)?.let { return it }
                review(a, rows, heard, open = false)
            }
            a.optBoolean("no_key") -> Outcome(shownToThem(VoiceFollow.noKey(), "There's no search key, so nothing could be looked up. Say that, and that they can paste a link or add a key: both are on their screen."))
            a.optBoolean("searched") -> Outcome(shownToThem(VoiceFollow.nothing(), "Nothing to follow was found. Say so, and that they can paste a link if they have one."))
            else -> Outcome(JSONObject().put("ok", true).put("changed", false).put("next", "web_search for a calendar of it to subscribe to, best from whoever publishes it. Then call follow_calendar again with links, or with from_list if you only find dates."))
        }
    }

    private fun shownToThem(card: EventCard, say: String) = JSONObject().put("ok", true).put("changed", false).put("say", say).put(EventCard.KEY, card.json())

    private fun offered(o: Offer) = VoiceFollow.offer(o).let { card ->
        shownToThem(card, "Shown to them; nothing is added. Say you found one${if (o.by.isEmpty()) "" else " from ${o.by}"}, and to tap ${card.buttons.single().label}. Never read out an address.")
    }

    // ---------------------------------------------------------------- dates, once

    /** All of them on the screen first. [open]: the list comes up by itself; else the card asks whether to see it. */
    private suspend fun review(a: JSONObject, rows: JSONArray, heard: List<String>, open: Boolean): Outcome {
        val drafts = (0 until rows.length()).map { rows.getJSONObject(it) }.mapNotNull { e -> draft(e, JSONObject().put("remind_before", NO_REMINDER), emptyList(), listed = true, single = false)?.let { it.draft to e } }
        if (drafts.isEmpty()) return Outcome(JSONObject().put("error", "all of these dates have passed or can't be read. Say so."))
        val places = book.places()
        if (places.isEmpty()) return Outcome(nowhere())
        val to = named(places, heard) ?: book.picked() ?: places.first()
        val lead = if (a.has("remind_before")) a.optInt("remind_before").coerceIn(NO_REMINDER, 28 * 24 * 60) else usual() ?: SUGGESTED
        fun here(all: List<BookDraft>, p: BookPlace) = all.map { twin(it, p) != null }
        val there = here(drafts.map { it.first }, to)
        desk.put(Dates(a.optString("site"), places, to, lead, drafts.mapIndexed { i, (d, e) -> DateRow(d, dateLine(d, e), there[i]) }, open), ::here)
        taps = emptyMap()
        val first = heard.lastOrNull()
        val n = drafts.size
        val card = if (open) EventCard(Kind.ASK, "YOUR TURN", if (n == 1) "Look at the date first" else "Look at the $n dates first", listOf(Line("Nothing is saved so far.")), buttons = listOf(Button("See the dates", Act.SEE_DATES, main = true)))
            else VoiceFollow.dates(n, VoiceFollow.plain(a.optString("by")))
        val say = if (open) "The $n dates are on their screen in Meru; nothing is saved. Ask them to look, then tap Add or say yes. On a yes call add_events with nothing else."
            else "There's no calendar to follow, only $n dates. Say that adding them once means they won't change by themselves, and ask if they want to see them."
        return ask(say, card, REVIEW_MS) { said ->
            val words = said.text.lowercase()
            when {
                said.text == first || desk.now.value == null -> null
                desk.now.value?.seen == true && (said.agrees || ADDS.containsMatchIn(words)) -> { { addDates() } }
                said.agrees || ADDS.containsMatchIn(words) || SHOWS.containsMatchIn(words) -> { { notSeen(said) } }
                else -> null
            }
        }.also { it.json.put("dates", true) }
    }

    /** A yes before the list was on the screen brings it up, and the question stays open. */
    private fun notSeen(said: SaidWords): Outcome {
        val n = desk.now.value?.rows?.size ?: 0
        desk.open()
        val card = EventCard(Kind.ASK, "YOUR TURN", if (n == 1) "Look at the date first" else "Look at the $n dates first", listOf(Line("Nothing is saved so far.")), buttons = listOf(Button("See the dates", Act.SEE_DATES, main = true)))
        return ask("They haven't seen the dates yet, so nothing is saved. They are on the screen in Meru now: ask them to look, then tap Add or say yes.", card, REVIEW_MS) { next ->
            val words = next.text.lowercase()
            if (next.text == said.text && desk.now.value?.seen != true || desk.now.value == null) null
            else if (next.agrees || ADDS.containsMatchIn(words)) { { if (desk.now.value?.seen == true) addDates() else notSeen(next) } } else null
        }.also { it.json.put("dates", true) }
    }

    private fun dateLine(d: BookDraft, e: JSONObject): String {
        val day = words.day(day(d), true)
        if (!d.allDay) return "$day, " + if (e.optString("end_time").isBlank()) words.clock(d.begin) else words.range(d.begin, d.end)
        val last = Instant.ofEpochMilli(d.end - 1).atZone(ZoneOffset.UTC).toLocalDate()
        return if (last > day(d)) dayRange(day(d), last) else day + if (e.optString("repeat") == "yearly") " · all day" else " · no time given"
    }

    /** One still to add. [again]: they ticked it though it was there. [look]: the phone gave no clear answer the last time. */
    private class Due(val draft: BookDraft, val again: Boolean, val look: (() -> Booked)? = null)

    /** What is ticked now, and nothing else. The list is gone after it, so it is done once. */
    private fun addDates(): Outcome {
        val d = desk.now.value ?: return Outcome(fail("that list is closed"))
        question = null; taps = emptyMap()
        val due = d.rows.filter { it.ticked }.map { Due(it.draft.copy(lead = if (it.draft.allDay) NO_REMINDER else ringable(d.lead, it.draft.begin, now())), it.already) }
        desk.putAway()
        if (due.isEmpty()) return Outcome(JSONObject().put("ok", true).put("changed", false).put("say", "None were ticked, so nothing was added."))
        if (book.state() != BookState.READY) return Outcome(fail("calendar access is off, so nothing was added", noAccess()))
        val left = mutableListOf<Added>()
        return addDates(due, d.place, due.size, left, mutableListOf(), d.lead).let { if (it.optBoolean("ok")) Outcome(it, undoAdds(left, d.place, emptyList())) else Outcome(it) }
    }

    /** [added] and [there] grow with each try, so one Undo takes back all that Meru put in. */
    private fun addDates(due: List<Due>, to: BookPlace, all: Int, added: MutableList<Added>, there: MutableList<BookDraft>, lead: Int): JSONObject {
        val refused = mutableListOf<Due>()
        for (x in due) {
            val d = x.draft
            val before = x.look?.invoke()
            if ((before == null || before is Booked.Refused) && !x.again && twin(d, to) != null) { there += d; continue }
            // No clear answer: one more look, and then it counts as not in. The next try looks for it first.
            when (val r = (if (before == null || before is Booked.Refused) book.add(to, d) else before).let { if (it is Booked.Unsure) it.look() else it }) {
                is Booked.Done -> added += Added(d, r.undo, null)
                is Booked.NoReminder -> added += Added(d, r.undo, r.again)
                is Booked.Unsure -> refused += Due(d, again = false, look = r.look)
                else -> refused += Due(d, x.again)
            }
        }
        val n = added.size + there.size
        taps = emptyMap()
        fun retry(label: String) = Button(label, Act.ANSWER, tap { addDates(refused, to, all, added, there, lead).let { r ->
            // The first answer's Undo covers these too; with nothing in before, this one is the first.
            if (n > 0 || !r.optBoolean("ok")) Outcome(r.apply { if (optBoolean("ok")) put("changed", false) }) else Outcome(r, undoAdds(added, to, emptyList()))
        } }, main = true)
        if (n == 0) return if (book.state() != BookState.READY) fail("calendar access is off, so nothing was added", noAccess())
            else fail("nothing was added: the phone's calendar didn't take them", EventCard(Kind.FAIL, "NOT CHANGED", "Your phone’s calendar didn’t take them, so nothing was added", buttons = listOf(retry("Try again"))))
        val mine = added.map { it.draft } + there
        val days = mine.map(::day)
        val last = mine.maxOf { Instant.ofEpochMilli(maxOf(it.begin, it.end - 1)).atZone(if (it.allDay) ZoneOffset.UTC else zone).toLocalDate() }
        val reminder = if (added.none { !it.draft.allDay }) null else when { lead < 0 -> "no reminders"; lead == 0 -> "reminders at the start"; else -> "${lengthWords(lead)} before" }
        val span = plainDay(days.min()).let { a -> if (last > days.min()) "$a to ${plainDay(last)}" else a }
        val quiet = added.count { it.again != null }
        val k = refused.size
        val card = EventCard(Kind.DONE, if (k == 0) "DONE" else "$n OF $all ADDED", "${if (n == 1) "1 date is" else "$n dates are"} in ${cardName(to)}",
            if (k > 0) listOf(Line("Your phone’s calendar didn’t take the other $k.", strong = true), Line("Trying again won’t add any twice."))
            else listOfNotNull(Line(listOfNotNull(span, reminder).joinToString(" · "), to.color), if (quiet > 0) Line("$quiet without a reminder: your phone’s calendar didn’t take it.", strong = true) else null, Line("They won’t change by themselves.")),
            buttons = if (k > 0) listOf(retry("Add the other $k")) else emptyList(), undo = added.isNotEmpty(), notice = ADDED)
        focus = null
        return JSONObject().put("ok", true).put("changed", added.isNotEmpty()).put("say", "${if (k == 0) "Added" else "Added $n of"} ${if (all == 1) "1 date" else "$all dates"} to ${modelName(to)}. They won't change by themselves." + if (k > 0) " The phone's calendar didn't take the other $k; they can tap to try those again." else "")
            .apply { if (k > 0) put("problems", JSONArray().put("$k weren't added")) }.put(EventCard.KEY, card.json())
    }

    /** "4 January". */
    private fun plainDay(d: LocalDate) = words.day(d, true).let { if (' ' in it) it.substringAfter(' ') else it.lowercase() }

    // ---------------------------------------------------------------- changing

    /** What it should become: only what was asked for is here. */
    private class To(val title: String?, val place: String?, val day: LocalDate?, val start: LocalTime?, val end: LocalTime?, val minutes: Int?, val lead: Int?) {
        val onlyReminder get() = lead != null && listOfNotNull(title, place, day, start, end, minutes).isEmpty()
    }

    suspend fun change(a: JSONObject, heard: List<String>): Outcome {
        answered(heard)?.let { return it }
        if (heard.lastOrNull().isNullOrBlank()) return Outcome(unheard())
        shut(heard, held = { change(a, heard) }, toTasks = null)?.let { return it }
        val said = heard.map { SaidWords(it, today) }
        val current = said.last()
        // "Okay, thanks" changes nothing. "Four o'clock" does, when Live had asked "to when?".
        if (!current.asksChange && said.dropLast(1).none { it.asksChange }) return Outcome(JSONObject().put("error", "the user didn't ask for a change. Only change an event when their own words ask for it."))
        val id = a.optString("event").trim()
        if (id.startsWith("t")) return Outcome(JSONObject().put("error", "$id is a Meru task: use update_task"))
        val thing = refs[id] ?: return Outcome(JSONObject().put("error", "no event ${id.ifEmpty { "given" }}: look it up again with find_events and use the reference it gives"))

        // An answer like "five o'clock" says nothing about which one: the sentence before it does.
        val before = said.size > 1 && current.whole.pointsBack && said.dropLast(1).any { !it.whole.pointsBack }
        val readings = if (before) listOf(carried(said)) else current.readings
        val named = readings.flatMap { it.old.days + it.new.days }.toSet()
        val read = book.read(midnight(today), midnight(today.plusDays(NEAR)))
        val away = (named + thing.day(zone)).filter { it < today || it >= today.plusDays(NEAR) }
        val more = away.map { book.read(midnight(it), midnight(it.plusDays(1))) }
        if (read.lost || more.any { it.lost }) return Outcome(fail("calendar access is off, so nothing was changed", noAccess()))
        val jobs = tasks.timed(midnight(today), midnight(today.plusDays(NEAR))) + away.flatMap { tasks.timed(midnight(it), midnight(it.plusDays(1))) }
        val things = (read.events + more.flatMap { it.events }).map { Thing.of(it) } + jobs.map { Thing.of(it) }
        val fits = readings.map { it to EventMatch.fits(it, things, focus, listed, zone) }
        // What was looked up may have gone since: its own words still say which one was meant.
        val mine = fits.firstOrNull { (_, f) -> f.any { it.key == thing.key } }
            ?: readings.firstOrNull { r -> things.none { it.key == thing.key } && EventMatch.fits(r, listOf(thing), focus, listed, zone).any { it.key == thing.key } }?.let { it to listOf(thing) }

        val to = wanted(a, thing, (mine?.let { listOf(it.first) } ?: readings), said) ?: return Outcome(problem!!)
        val delete = a.optBoolean("delete")
        if (mine == null) {
            val other = fits.flatMap { it.second }.distinctBy { it.key }
            if (other.isNotEmpty()) return Outcome(JSONObject().put("error", "their words don't fit ${id}, ${thing.title}. They fit " + other.take(4).joinToString { "${ref(it)} ${it.title}" } + ". Use that one, or ask which."))
            return which(listOf(thing)) { apply(it, to, delete) }
        }
        if (mine.second.size > MOST_CHOICES) return Outcome(JSONObject().put("needs_answer", true).put("say", "${mine.second.size} events fit that. Ask which day or time it's on."))
        if (mine.second.size > 1) return which(mine.second.sortedBy { it.begin }) { apply(it, to, delete) }
        return apply(thing, to, delete)
    }

    /** "Move the dentist", "to when?", "four o'clock": the first sentence says which one, the last what to. */
    private fun carried(said: List<SaidWords>): SaidWords.Reading {
        val all = said.map { it.whole }
        val which = all.dropLast(1).lastOrNull { !it.pointsBack } ?: all[all.size - 2]
        val last = all.last()
        val times = (last.old.times + last.new.times).ifEmpty { which.new.times }
        val days = (last.old.days + last.new.days).ifEmpty { which.new.days }
        return SaidWords.Reading(which.old, SaidWords.Part(times, days), which.names, which.ordinal, all.any { it.relative }, all.any { it.length })
    }

    /** The new values, held against the words. Null with [problem] set when they don't agree. */
    private fun wanted(a: JSONObject, thing: Thing, readings: List<SaidWords.Reading>, said: List<SaidWords>): To? {
        fun no(why: String): To? { problem = JSONObject().put("error", why); return null }
        fun time(key: String) = a.optString(key).trim().ifEmpty { null }
        val start = time("start_time")?.let { VoiceNames.clock(it) ?: return no("start_time must be HH:MM") }
        val end = time("end_time")?.let { VoiceNames.clock(it) ?: return no("end_time must be HH:MM") }
        val day = time("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() ?: return no("date must be YYYY-MM-DD") }
        if (start != null && start != thing.time(zone) && readings.none { it.allows(start) }) return no("they didn't say $start. Use the time they said, or ask.")
        if (end != null && readings.none { it.allows(end) }) return no("they didn't say $end. Use the time they said, or ask.")
        if (day != null && day != thing.day(zone) && readings.none { it.allows(day) }) return no("they didn't say $day. Use the day they said, or ask.")
        if (day != null && day < today && day != thing.day(zone)) return no("$day has passed (today is $today). Check the date with them.")
        val words = said.joinToString(" ") { it.text }
        // Another name or place has to be in their words. In another script it can't be compared.
        fun theirs(t: String) = VoiceNames.words(t).ifEmpty { return true }.any { w -> VoiceNames.words(words).any { VoiceNames.same(w, it) } }
        val title = a.optString("title").trim().ifEmpty { null }?.takeIf { it != thing.title }
        if (title != null && !theirs(title)) return no("they didn't say the name '$title'. Use their words.")
        val place = if (a.has("place")) a.optString("place").trim().takeIf { it != thing.event?.place.orEmpty() } else null
        if (place != null && place.isNotEmpty() && !theirs(place)) return no("they didn't say the place '$place'. Use their words.")
        return To(title, place, day, start, end, a.optInt("minutes").takeIf { it in 1 until 24 * 60 }, if (a.has("remind_before")) a.optInt("remind_before").coerceIn(NO_REMINDER, 28 * 24 * 60) else null)
    }

    private fun which(things: List<Thing>, then: suspend (Thing) -> Outcome): Outcome {
        taps = emptyMap()
        val name = things.map { it.title.lowercase() }.distinct().singleOrNull()
        val choices = things.map { t -> Choice(tap { then(t) }, t.title, choiceWhen(t) + " · " + (t.event?.let { cardName(it.calendar) } ?: "Task in Meru"), t.event?.calendar?.color, t.task != null) }
        val said = things.joinToString("; ") { "${ref(it)} ${it.title}, ${choiceWhen(it)}, ${it.event?.let { e -> modelName(e.calendar) } ?: "a task in Meru"}" }
        return ask("Ask which one they mean: $said. Then call update_event again.",
            EventCard(Kind.ASK, "YOUR TURN", "Which ${name ?: "one"}?", listOf(Line(if (things.size == 1) "Tap it, or say yes." else "Tap one, or say its day.")), choices)) { words ->
            EventMatch.choice(words, things, zone)?.let { { then(it) } }
        }
    }

    private suspend fun apply(thing: Thing, to: To, delete: Boolean, confirmed: BookNow? = null): Outcome {
        taps = emptyMap()
        thing.task?.let { t ->
            if (delete) return Outcome(JSONObject().put("error", "${t.id} is a Meru task: use delete_task"))
            return tasks.change(t.id, JSONObject().apply {
                to.title?.let { put("title", it) }; to.day?.let { put("due_date", it.toString()) }; to.start?.let { put("due_time", it.toString()) }
                to.lead?.let { put("remind_before", it) }; to.place?.let { put("notes", "At $it") }
            }, emptyList())
        }
        val event = thing.event!!
        val name = event.title
        fun deleted() = Outcome(fail("$name was deleted, so nothing was changed", card(Kind.FAIL, "NOT CHANGED", "$name was deleted, so there’s nothing to ${if (to.start != null || to.day != null) "move" else "change"}")))
        val here = book.look(event) ?: return deleted()
        if (delete) return Outcome(fail("Meru doesn't delete events. They can in Google Calendar; there's a button for it.",
            EventCard(Kind.FAIL, "NOT CHANGED", "Meru doesn’t delete events. You can in Google Calendar", buttons = listOf(Button("Open $name", Act.OPEN_EVENT, open(thing), main = true)))))
        if (here.hold == BookHold.UNREAD) return Outcome(noAnswer(name))
        if (here.hold == BookHold.SEE_ONLY && to.onlyReminder) return remind(event.copy(title = here.title, begin = here.begin, end = here.end), here, to.lead!!)
        if (here.hold != BookHold.NONE) return held(event, here.hold, here.guests)
        if (event.repeats != null) return held(event, BookHold.REPEATS, 0)
        if (confirmed == null && (here.title != event.title || here.place != event.place || here.begin != event.begin || here.end != event.end)) return still(thing, here, to)

        val edit = edit(here, to) ?: return Outcome(problem!!)
        if (edit.title == here.title && edit.place == here.place && edit.begin == here.begin && edit.end == here.end && (edit.lead == null || edit.lead == here.lead))
            return Outcome(JSONObject().put("ok", true).put("changed", false).put("say", "${here.title} is already ${line(here.begin, here.end, here.allDay)}. Nothing changed."))
        return when (val r = book.change(event, here, edit)) {
            is Booked.Done -> changed(event, here, edit, r.undo, null)
            is Booked.NoReminder -> changed(event, here, edit, r.undo, r.again)
            is Booked.Changed -> still(thing, r.now, to)
            is Booked.Held -> held(event, r.now.hold, r.now.guests)
            Booked.Gone -> deleted()
            is Booked.Refused -> when (r.why) {
                BookWhy.ACCESS -> Outcome(fail("Android has calendar access turned off for Meru, so nothing was changed", noAccess()))
                BookWhy.UNCLEAR -> Outcome(fail("the phone gave no clear answer, so it isn't known whether $name was changed. Say that.",
                    EventCard(Kind.FAIL, "NOT SURE", "Meru can’t tell if $name was changed", listOf(Line("Look before you change it again.")), buttons = listOf(Button("Open Calendar", Act.OPEN_CALENDAR, edit.begin.toString(), main = true)))))
                else -> Outcome(noAnswer(name))
            }
            is Booked.Unsure -> Outcome(noAnswer(name))
        }
    }

    /** For an event they can see but not change: Meru rings, and the calendar stays as it is. */
    private fun remind(event: BookEvent, here: BookNow, asked: Int): Outcome {
        val name = event.title
        fun nothing(say: String) = Outcome(JSONObject().put("ok", true).put("changed", false).put("say", "$say. Nothing changed."))
        fun no(line: String, more: String? = null) = Outcome(fail("no reminder was set: $line", EventCard(Kind.FAIL, "NOT CHANGED", line, listOfNotNull(more?.let { Line(it) }))))
        fun before(lead: Int) = if (lead == 0) "when it starts" else "${lengthWords(lead)} before"
        fun rings(lead: Int) = "${before(lead)}, at ${words.clock(event.begin - lead * 60_000L)}"
        if (event.allDay) return Outcome(JSONObject().put("error", "$name is an all-day event, so there's no time to ring before. Offer a task with a time that day (add_task)."))
        if (asked < 0 && here.ours < 0) return if (here.lead >= 0) held(event, BookHold.SEE_ONLY, 0) else nothing("$name has no reminder")
        if (asked >= 0 && event.begin <= now()) return no("$name has already started, so nothing would ring")
        if (asked >= 0 && here.ours < 0 && here.lead >= 0) return nothing("Google already reminds you ${rings(here.lead)}")
        val lead = ringable(asked, event.begin, now())
        if (lead == here.ours) return nothing("Meru already reminds you ${rings(lead)}")
        val saved = when (val r = book.remind(event, lead)) {
            is Booked.Done -> r
            Booked.Gone -> return Outcome(fail("$name was deleted, so no reminder was set", card(Kind.FAIL, "NOT CHANGED", "$name was deleted, so there’s nothing to ring for")))
            is Booked.Refused -> return when (r.why) {
                BookWhy.QUIET -> no("Notifications are off for Meru, so nothing would ring", "Turn them on in Meru’s Settings, under Notifications.")
                BookWhy.ACCESS -> Outcome(fail("Android has calendar access turned off for Meru, so no reminder was set", noAccess()))
                else -> no("Meru couldn’t set a reminder for $name")
            }
            else -> return no("Meru couldn’t set a reminder for $name")
        }
        val thing = Thing.of(event)
        focus = thing
        val day = local(event.begin).toLocalDate()
        // This week a weekday says which day it is.
        val near = if (day > today.plusDays(1) && day < today.plusDays(7)) day.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())) else low(words.day(day))
        val line = "$name, $near ${words.clock(event.begin)}"
        val set = lead >= 0
        val card = EventCard(
            Kind.DONE, if (set) "REMINDER SET" else "REMINDER OFF", line,
            listOfNotNull(Line("${cardName(event.calendar)} · ${if (set) rings(lead) else "no reminder"}", event.calendar.color), Line("Meru rings. Your calendar isn’t changed.").takeIf { set }),
            undo = true, notice = if (set) "Reminder set" else "Reminder off",
        )
        val say = if (set) "Meru will remind them of $line, ${rings(lead)}. Their calendar isn't changed." else "No reminder for $line now."
        return Outcome(JSONObject().put("ok", true).put("event", ref(thing)).put("say", say).put(EventCard.KEY, card.json())) {
            taps = emptyMap(); question = null
            if (saved.undo() != Back.DONE) silent()
            else ("Undone. " + if (here.ours < 0) "No reminder for $name" else "$name is back to ${before(here.ours)}").let {
                JSONObject().put("ok", true).put("say", "$it.").put(EventCard.KEY, card(Kind.DONE, "DONE", it).json())
            }
        }
    }

    private fun noAnswer(name: String) = fail("the phone's calendar didn't take the change, so $name is as it was", card(Kind.FAIL, "NOT CHANGED", "Your phone’s calendar didn’t take it, so $name is as it was"))

    private fun edit(here: BookNow, to: To): BookEdit? {
        fun no(why: String): BookEdit? { problem = JSONObject().put("error", why); return null }
        val length = here.end - here.begin
        var begin = here.begin
        var end = here.end
        if (here.allDay) {
            if (to.start != null || to.end != null || to.minutes != null) return no("${here.title} is an all-day event. Giving it a time is done in Google Calendar; say so.")
            to.day?.let { begin = utc(it); end = begin + length }
        } else {
            val was = local(here.begin)
            if (to.day != null || to.start != null) { begin = moment(to.day ?: was.toLocalDate(), to.start ?: was.toLocalTime()); end = begin + length }
            to.minutes?.let { end = begin + it * 60_000L }
            to.end?.let { t -> val s = local(begin); end = moment(if (t > s.toLocalTime()) s.toLocalDate() else s.toLocalDate().plusDays(1), t) }
        }
        val lead = to.lead?.let { if (it < 0) it else ringable(it, begin, now()) }
        if (here.allDay && lead != null) return no("${here.title} is an all-day event. Its reminder is changed in Google Calendar; say so.")
        return BookEdit(to.title ?: here.title, to.place ?: here.place, begin, end, lead)
    }

    private suspend fun changed(event: BookEvent, was: BookNow, edit: BookEdit, undo: () -> Back, again: (() -> Boolean)?): Outcome {
        val now = book.look(event)
        val lead = now?.lead ?: edit.lead ?: was.lead
        val d = BookDraft(edit.title, edit.begin, edit.end, was.allDay, edit.place, lead)
        val moved = edit.begin != was.begin || edit.end != was.end
        val saved = event.copy(title = edit.title, place = edit.place, begin = edit.begin, end = edit.end)
        val thing = Thing.of(saved)
        focus = thing
        ref(thing)
        val old = oldWords(was, edit)
        val over = if (moved && !was.allDay) overlap(edit.begin, edit.end, thing.key) else null
        var card = receipt(d, event.calendar, old, over, CHANGED)
        if (edit.place != was.place && edit.place.isNotBlank()) card = card.copy(subs = card.subs + Line("At ${edit.place}"))
        if (again != null) {
            val asked = d.copy(lead = edit.lead ?: lead)
            card = card.copy(subs = listOfNotNull(old?.let { Line(it, old = true) }, Line("In ${cardName(event.calendar)}, but without its ${reminderClock(asked)} reminder", event.calendar.color, strong = true)), undo = false)
                .let { c -> c.copy(buttons = listOf(remindAgain(again) { receipt(asked, event.calendar, old, over, CHANGED) }, Button("Undo", Act.UNDO))) }
        }
        val json = JSONObject().put("ok", true).put("event", ref(thing))
            .put("say", "${edit.title}: now ${line(edit.begin, edit.end, was.allDay)}" + (if (moved) ", was ${if (was.allDay || !sameDay(was, edit)) line(was.begin, was.end, was.allDay) else words.range(was.begin, was.end)}" else "") +
                (if (!was.allDay) ", ${reminderWords(d)}" else "") + (over?.let { ". It overlaps $it" } ?: "") + ".")
        if (again != null) json.put("problems", JSONArray().put("its reminder wasn't saved; the rest was"))
        return Outcome(json.put(EventCard.KEY, card.json())) {
            taps = emptyMap(); question = null
            when (undo()) {
                Back.DONE -> {
                    focus = Thing.of(event.copy(title = was.title, place = was.place, begin = was.begin, end = was.end)).also { ref(it) }
                    val line = "Undone. ${was.title} is back" + if (moved) " at ${if (was.allDay || !sameDay(was, edit)) line(was.begin, was.end, was.allDay) else words.clock(was.begin)}" else " to what it was"
                    JSONObject().put("ok", true).put("say", "$line.").put(EventCard.KEY, card(Kind.DONE, "DONE", line).json())
                }
                Back.GONE -> "${edit.title} was deleted, so there’s nothing to put back".let { line -> JSONObject().put("error", line).put(EventCard.KEY, card(Kind.FAIL, "NOT CHANGED", line).json()) }
                Back.CHANGED -> "${edit.title} was changed since, so it stays as it is".let { line ->
                    JSONObject().put("error", line).put(EventCard.KEY, EventCard(Kind.FAIL, "NOT CHANGED", line, buttons = listOf(Button("Open ${edit.title}", Act.OPEN_EVENT, open(thing)))).json())
                }
                Back.NO_ANSWER -> silent()
            }
        }
    }

    private fun sameDay(was: BookNow, edit: BookEdit) = local(was.begin).toLocalDate() == local(edit.begin).toLocalDate()

    /** What the card strikes through. Null when neither time nor name changed. */
    private fun oldWords(was: BookNow, edit: BookEdit): String? = when {
        edit.begin == was.begin && edit.end == was.end -> was.title.takeIf { it != edit.title }
        was.allDay || !sameDay(was, edit) -> line(was.begin, was.end, was.allDay)
        else -> words.range(was.begin, was.end)
    }

    /** It isn't what was looked up any more. Nothing is written until they've seen the new values. */
    private fun still(thing: Thing, here: BookNow, to: To): Outcome {
        val seen = thing.copy(title = here.title, begin = here.begin, end = here.end, event = thing.event!!.copy(title = here.title, place = here.place, begin = here.begin, end = here.end))
        ref(seen)
        taps = emptyMap()
        val go: suspend () -> Outcome = { apply(seen, to, false, here) }
        val timed = to.start != null && !here.allDay
        val target = if (timed) moment(to.day ?: local(here.begin).toLocalDate(), to.start!!) else 0L
        val is_ = when {
            here.begin == thing.begin && here.end == thing.end -> if (here.title != thing.title) "is now called ${here.title}" else "was changed just now"
            local(here.begin).toLocalDate() == thing.day(zone) && !here.allDay -> "is now at ${words.short(here.begin)}"
            else -> "is now ${line(here.begin, here.end, here.allDay)}"
        }
        val question = "${thing.title} $is_. Still ${if (timed) "move it to ${words.short(target)}" else "change it"}?"
        val stop: suspend () -> Outcome = { Outcome(JSONObject().put("ok", true).put("changed", false).put("say", "Okay. Nothing changed.")) }
        return ask("$question Nothing is saved yet.", EventCard(Kind.ASK, "YOUR TURN", question, listOf(Line("Someone changed it just now. Nothing is saved yet.")),
            buttons = listOf(Button(if (timed) "Move to ${words.clock(target)}" else "Change it", Act.ANSWER, tap(go), main = true), Button("Leave it", Act.ANSWER, tap(stop))))) { said -> go.takeIf { said.agrees } }
    }

    private fun held(event: BookEvent, hold: BookHold, guests: Int): Outcome {
        val (line, more) = when (hold) {
            BookHold.REPEATS -> "${event.title} repeats, so change it in Google Calendar" to "There you can pick just this day or all of them."
            BookHold.GUESTS -> (when (guests) { 0 -> "${event.title} is shared with others or a room"; 1 -> "1 other person is invited to ${event.title}"; else -> "$guests people are invited to ${event.title}" }) to "Google Calendar lets you choose whether to tell them."
            BookHold.OTHERS -> "Someone else made ${event.title}" to "Change your own copy in Google Calendar."
            BookHold.SEE_ONLY -> "You can see ${cardName(event.calendar)} but not change it" to if (event.calendar.followed) "Its times come from the link it follows." else ""
            BookHold.BUSY -> "Meru shows only “Busy” for this calendar" to "Open it in Google Calendar to see or change it."
            BookHold.LONG -> "${event.title} lasts a day or more, so change it in Google Calendar" to ""
            else -> "Meru couldn’t read ${event.title} just now" to "It’s still in Google Calendar."
        }
        return Outcome(fail("not changed. $line. $more".trim(), EventCard(Kind.FAIL, "NOT CHANGED", line, listOfNotNull(more.ifEmpty { null }?.let { Line(it) }),
            buttons = listOf(Button("Open in Google Calendar", Act.OPEN_EVENT, open(Thing.of(event)), main = true)))))
    }

    // ---------------------------------------------------------------- words

    /** "Busy, 16:00–17:00": the first thing on at that time. Null too when a calendar there couldn't be read or is out of date: then nobody knows. */
    private suspend fun overlap(begin: Long, end: Long, mine: String?): String? {
        val read = book.read(begin, end)
        if (read.lost || read.unread.isNotEmpty() || read.asleep.isNotEmpty()) return null
        val events = read.events.filter { !it.allDay && !it.free && it.end - it.begin < DAY && it.begin < end && it.end > begin }.map { Thing.of(it) }
        val jobs = tasks.timed(begin - DAY, end).map { Thing.of(it) }.filter { it.begin < end && maxOf(it.end, it.begin + 1) > begin }
        val others = (events + jobs).filter { it.key != mine }.sortedBy { it.begin }
        val first = others.firstOrNull() ?: return null
        return "${first.title}, ${words.range(first.begin, first.end)}" + if (others.size > 1) ", and ${others.size - 1} more" else ""
    }

    /** "today 5–5:30 pm", "Wed 3 March, all day". */
    private fun line(begin: Long, end: Long, allDay: Boolean): String {
        if (allDay) {
            val first = Instant.ofEpochMilli(begin).atZone(ZoneOffset.UTC).toLocalDate()
            val last = Instant.ofEpochMilli(maxOf(begin, end - 1)).atZone(ZoneOffset.UTC).toLocalDate()
            return if (last > first) dayRange(first, last) else low(words.day(first, true)) + ", all day"
        }
        return low(words.day(local(begin).toLocalDate(), true)) + " " + words.range(begin, end)
    }

    /** "Wed 6 to Fri 8 January". */
    private fun dayRange(first: LocalDate, last: LocalDate): String {
        val a = words.day(first, true)
        val b = words.day(last, true)
        val month = b.substringAfterLast(' ')
        return (if (a.endsWith(" $month")) a.removeSuffix(" $month") else a) + " to " + low(b)
    }

    private fun choiceWhen(t: Thing) = words.day(t.day(zone)) + ", " + if (t.allDay) "all day" else if (t.end > t.begin) words.range(t.begin, t.end) else words.clock(t.begin)
    private fun low(day: String) = if (day == words.day(today) || day == words.day(today.plusDays(1))) day.lowercase() else day
    private fun reminderClock(d: BookDraft) = words.clock(d.begin - d.lead * 60_000L)
    private fun reminderWords(d: BookDraft) = if (d.lead < 0) "no reminder" else "reminder at ${reminderClock(d)}"
    private fun day(d: BookDraft) = Instant.ofEpochMilli(d.begin).atZone(if (d.allDay) ZoneOffset.UTC else zone).toLocalDate()
    private fun lengthWords(m: Int) = if (m < 60) "$m min" else if (m % 60 == 0) "${m / 60} h" else "${m / 60} h ${m % 60} min"

    /** "Stage 1 to Stage 3", "Race and Training", "Race, Training and 2 more". */
    private fun names(all: List<String>): String {
        // "to" only when none is missing between them.
        fun number(s: String) = Regex("""\d+""").findAll(s).singleOrNull()?.value?.toIntOrNull()
        fun stem(s: String) = s.replace(Regex("""\d+"""), "#")
        return when {
            all.size == 1 -> all.single()
            all.size > 2 && all.map(::stem).distinct().size == 1 && all.map(::number).zipWithNext().all { (a, b) -> a != null && b == a + 1 } -> "${all.first()} to ${all.last()}"
            all.size == 2 -> "${all[0]} and ${all[1]}"
            else -> "${all[0]}, ${all[1]} and ${all.size - 2} more"
        }
    }

    private fun card(kind: Kind, kicker: String, line: String) = EventCard(kind, kicker, line)
    private fun fail(why: String, card: EventCard) = JSONObject().put("error", why).put(EventCard.KEY, card.json())
    private fun fail(why: String) = JSONObject().put("error", why)
    private fun unheard() = JSONObject().put("error", "their words didn't arrive, so nothing was changed. Ask them to say it again.")
    private fun open(t: Thing) = "${t.event!!.id} ${t.begin} ${t.end}"

    // ---------------------------------------------------------------- moments

    private fun local(at: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(at), zone)
    private fun moment(day: LocalDate, time: LocalTime) = day.atTime(time).atZone(zone).toInstant().toEpochMilli()
    private fun midnight(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()
    private fun utc(day: LocalDate) = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private fun hhmm(at: Long) = local(at).format(DateTimeFormatter.ofPattern("HH:mm"))

    companion object {
        const val ADDED = "Added to your calendar"
        const val CHANGED = "Event changed"
        /** Minutes: the same length as Meru's own Add, and the same first reminder. */
        private const val LENGTH = 30
        private const val SUGGESTED = 10
        private const val MOST = 12
        private val CHOOSE = Button("Choose calendars", Act.CHOOSE_CALENDARS, main = true)
        private const val MOST_CHOICES = 4
        private const val FAR = 90L
        /** Says when, not which. */
        private val WHEN = setOf("morning", "afternoon", "evening", "night", "tonight", "noon", "midnight", "tomorrow", "day", "week", "weekend", "next") +
            DayOfWeek.entries.map { it.name.lowercase() }
        private val NOT_A_WORD = Regex("[^\\p{L}\\p{M}\\p{N}]+")
        private const val NEAR = 14L
        private const val DAY = 86_400_000L
        private const val OPEN_MS = 120_000L
        /** Reading through a list takes longer than answering a question. */
        private const val REVIEW_MS = 900_000L
        private val SHOWS = Regex("""\b(show|see|look|open)\b""")
        internal val GOOGLE = Regex("""\bgoogle\b""")
        private val KEEP = Regex("""\b(keep|meru|task|tasks|leave it there)\b""")
        private val ADDS = Regex("""\b(add|put|create|schedule|book)\b""")
        private val EVERY = Regex("""\b(every (other |single )?(day|week|month|weekday|weekend|morning|evening|night|\w+day|\d+ \w+|two \w+)|daily|weekly|monthly|(mon|tues|wednes|thurs|fri|satur|sun)days)\b""")

        /** An event kept in Meru: its day and start become the task's, and its place a note. */
        internal fun taskArgs(e: JSONObject, a: JSONObject): JSONObject = JSONObject().put("title", Notes.shortName(e.optString("title"))).put("due_date", e.optString("date")).apply {
            val start = e.optString("start_time").ifBlank { null }
            val remindAt = a.optString("remind_at").trim().ifEmpty { null }?.takeIf { it != "none" }
            // With no start, the reminder they chose is the task's time.
            (start ?: remindAt)?.let { put("due_time", it) }
            if (start != null && a.has("remind_before")) put("remind_before", a.optInt("remind_before")) else if (start == null && remindAt != null) put("remind_before", 0)
            listOfNotNull(e.optString("title").takeIf { it.length > Notes.NAME_MAX }, e.optString("note").ifBlank { null }, e.optString("place").ifBlank { null }?.let { "At $it" }, e.optString("end_date").ifBlank { null }?.let { "until $it" }, e.optString("end_time").ifBlank { null }?.let { "until $it" })
                .takeIf { it.isNotEmpty() }?.let { put("notes", it.joinToString(", ")) }
            if (e.optString("repeat") == "yearly") put("repeat", "every year")
        }
    }
}
