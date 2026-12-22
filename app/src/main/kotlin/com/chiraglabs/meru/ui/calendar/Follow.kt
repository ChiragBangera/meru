package com.chiraglabs.meru.ui.calendar

import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.calendar.Choice
import com.chiraglabs.meru.calendar.Feed
import com.chiraglabs.meru.calendar.FeedEvent
import com.chiraglabs.meru.calendar.GoogleCalendar
import com.chiraglabs.meru.calendar.Looked
import com.chiraglabs.meru.data.clockWords
import com.chiraglabs.meru.live.FeedLink
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Why a link didn't lead to a calendar. */
enum class Trouble { NOT_A_LINK, WEB_PAGE, FAILED }

/** Where the person is between a link and a calendar in Meru. Each is one sheet. */
sealed interface FollowStep {
    /** [tapped]: the link came from a site, and nothing was opened yet. */
    data class Link(val text: String = "", val tapped: Boolean = false, val trouble: Trouble? = null, val busy: Boolean = false) : FollowStep
    /** [feed] is null for a file too big to read. [site] is the one that answered. */
    data class Inside(val link: FeedLink, val site: String, val feed: Feed?) : FollowStep { val name get() = feed?.name ?: site }
    data class Have(val inside: Inside, val source: CalendarSource, val shown: Boolean) : FollowStep
    data class Waiting(val accounts: List<String>, val link: FeedLink?) : FollowStep
    data class Here(val source: CalendarSource) : FollowStep
    data class Which(val sources: List<CalendarSource>) : FollowStep
    data class Computer(val link: FeedLink) : FollowStep
}

/** Everything in it is over, for certain. */
val Feed.over get() = coming == 0 && past > 0 && !unsure

/**
 * Following a new calendar: a link, a look inside, Google's own question, and the wait until the calendar
 * is on the phone. The link is only in memory here. What outlives Meru being closed is that it's waiting
 * ([com.chiraglabs.meru.calendar.Expected]).
 */
class Follow(
    private val google: GoogleCalendar,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val open: suspend (FeedLink) -> Looked,
) {
    private val now = MutableStateFlow<FollowStep?>(null)
    val step: StateFlow<FollowStep?> = now.asStateFlow()
    private var work: Job? = null
    /** The browser was opened for this one, and the person isn't back yet. */
    private var away: FeedLink? = null

    private fun go(next: FollowStep?) { work?.cancel(); work = null; now.value = next }

    fun open() = go(FollowStep.Link())
    /** A “subscribe” link on a site, or one that voice kept back or found. */
    fun tapped(link: String) = go(FollowStep.Link(link, tapped = true))
    fun type(text: String) = go(FollowStep.Link(text))
    fun close() = go(null)

    /** Opens the link, once. */
    fun look() {
        val at = now.value as? FollowStep.Link ?: return
        val link = FeedLink.of(at.text) ?: return go(at.copy(trouble = Trouble.NOT_A_LINK, busy = false))
        go(at.copy(trouble = null, busy = true))
        work = scope.launch {
            val found = open(link)
            val inside = when (found) {
                is Looked.Inside -> FollowStep.Inside(link, found.site, found.feed)
                is Looked.TooBig -> FollowStep.Inside(link, found.site, null)
                Looked.WebPage -> return@launch settle(at.copy(trouble = Trouble.WEB_PAGE, busy = false))
                Looked.Failed -> return@launch settle(at.copy(trouble = Trouble.FAILED, busy = false))
            }
            val have = withContext(io) { inside.feed?.let { google.having(it.next) } }
            settle(if (have == null) inside else FollowStep.Have(inside, have, google.choices.state.value.calendars.any { it.key == have.key }))
        }
    }
    /** The end of [work], which must not cancel itself. */
    private fun settle(next: FollowStep) { work = null; now.value = next }

    /** From now on a calendar that wasn't here is the one they're adding. */
    fun expect(name: String) {
        // Without access, nothing can be told apart later.
        if (google.allowed()) google.choices.expect(name, google.sources().map { it.key }.toSet() + google.choices.state.value.calendars.map { it.key }, google.clock())
    }

    /** A site that has a calendar, opened by [open]. Its own button may add it, so what arrives is waited for. */
    fun site(address: String, open: (String) -> Unit) {
        val link = FeedLink.of(address) ?: return
        expect(link.site)
        open(link.address)
    }

    /** Google's own page is open in the browser. */
    fun handedOver(inside: FollowStep.Inside) { expect(inside.name); away = inside.link }

    /** Back in Meru, from wherever. */
    fun returned() {
        val link = away ?: return
        away = null
        if (google.allowed()) meet(link) else close()
    }

    fun again() { (now.value as? FollowStep.Waiting)?.let { meet(it.link) } }

    /** What has reached the phone since. From the card in Calendar too. */
    fun meet(link: FeedLink? = null) {
        work?.cancel()
        work = scope.launch {
            val (news, accounts) = withContext(io) { google.news() to google.sources().map { it.account }.distinct() }
            settle(when (news.size) { 0 -> FollowStep.Waiting(accounts, link); 1 -> FollowStep.Here(news.single()); else -> FollowStep.Which(news) })
        }
    }

    fun pick(source: CalendarSource) = go(FollowStep.Here(source))

    /** The person said yes: only now is it shown. */
    fun show(source: CalendarSource, busyOnly: Boolean, takesTime: Boolean?) {
        val others = google.choices.state.value.calendars.filter { it.key != source.key }
        google.choices.save(others + Choice(source.key, source.name, busyOnly, takesTime))
        close()
    }

    /** They don't want the new one in Meru. */
    fun notNow() { google.choices.stopExpecting(); close() }

    fun computer(inside: FollowStep.Inside) { expect(inside.name); away = null; go(FollowStep.Computer(inside.link)) }
    fun computer(link: FeedLink) = go(FollowStep.Computer(link))
}

/** One line about what's in a link: what it is about, the answer, and more about it. */
data class FollowRow(val label: String, val value: String, val sub: String = "")

private fun LocalDate.words(pattern: String) = format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))

/** "10 January to 27 June 2027". */
fun spanWords(first: LocalDate, last: LocalDate): String = when {
    first == last -> last.words("d MMMM yyyy")
    first.year != last.year -> first.words("d MMMM yyyy") + " to " + last.words("d MMMM yyyy")
    first.month != last.month -> first.words("d MMMM") + " to " + last.words("d MMMM yyyy")
    else -> "${first.dayOfMonth} to " + last.words("d MMMM yyyy")
}

private fun FeedEvent.whenWords(today: LocalDate, is24: Boolean, zone: ZoneId): String {
    val dateOnly = allDay || !timeKnown
    val day = Instant.ofEpochMilli(begin).atZone(if (dateOnly) ZoneOffset.UTC else zone).toLocalDate()
    val date = day.words(if (day < today.plusMonths(11)) "EEEE, d MMMM" else "EEEE, d MMMM yyyy")
    return if (dateOnly) date else date + ", " + clockWords(CalendarModel.minuteOf(begin, begin, zone), is24)
}

/** What is in a link, before it's added. [feed] is null when it was too big to read. */
fun insideRows(feed: Feed?, today: LocalDate, is24: Boolean, zone: ZoneId): List<FollowRow> {
    fun events(n: Int) = if (n == 1) "1 event" else "$n events"
    val changes = FollowRow("Changes", "Google checks for them", "How often is up to Google")
    if (feed == null) return listOf(FollowRow("In it", "Too big for Meru to look inside"), changes)
    val next = feed.next.firstOrNull()
    if (next == null) return when {
        feed.over -> listOf(FollowRow("In it", events(feed.past), spanWords(feed.first!!, feed.last!!)), FollowRow("Next", "Nothing", "Everything in it is over"))
        feed.unsure -> listOf(FollowRow("In it", if (feed.past > 0) events(feed.past) else "Events", "Some of it Meru can’t read"), FollowRow("Next", "Meru can’t tell"), changes)
        else -> listOf(FollowRow("In it", "Nothing in it yet"), changes)
    }
    val last = feed.last!!
    return listOfNotNull(
        if (feed.endless) FollowRow("In it", events(feed.coming) + " in the next year", "Goes on without an end") else FollowRow("In it", events(feed.coming), spanWords(feed.first!!, last)),
        FollowRow("Next", next.title, next.whenWords(today, is24, zone)), changes,
        if (feed.endless || feed.unsure) null else FollowRow("After " + last.words(if (last < today.plusMonths(11)) "MMMM" else "MMMM yyyy"), "Nothing yet", "A new season may need a new link"),
    )
}
