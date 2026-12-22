package com.chiraglabs.meru.live

import com.chiraglabs.meru.live.EventCard.Act
import com.chiraglabs.meru.live.EventCard.Button
import com.chiraglabs.meru.live.EventCard.Kind
import com.chiraglabs.meru.live.EventCard.Line
import org.json.JSONArray
import org.json.JSONObject

/** Somewhere a calendar to follow was found. [by]: whose site it is, in a few words. [own]: they publish it themselves. */
internal data class Offer(val link: FeedLink, val by: String, val own: Boolean, val what: String) {
    fun json(): JSONObject = JSONObject().put("url", link.address).put("by", by).put("own", own).put("what", what)
}

/**
 * What is said and shown while looking for a calendar to follow. Meru writes the cards. The few words on
 * them that come from outside are plain words, and the site beside them is always read from the address.
 */
internal object VoiceFollow {
    /** Marks beside two calendars that aren't here yet: the publisher's own stands out. */
    private const val OWN = 0xFFE88FB0.toInt()
    private const val OTHER = 0xFF9C978E.toInt()

    /** Up to a few plain words. Nothing in it can look like an address or a second sentence. */
    fun plain(text: String): String = text.replace(Regex("\\s+"), " ").trim()
        .takeIf { t -> t.length in 1..32 && t.all { it.isLetterOrDigit() || it in " '’&-" || Character.getType(it) == Character.NON_SPACING_MARK.toInt() || Character.getType(it) == Character.COMBINING_SPACING_MARK.toInt() } }.orEmpty()

    fun offers(a: JSONArray?): List<Offer> = (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it) }.mapNotNull { o ->
        FeedLink.of(o.optString("url"))?.takeIf { !it.private }?.let { Offer(it, plain(o.optString("by")), o.optBoolean("own"), plain(o.optString("what"))) }
    }.distinctBy { it.link.address }.take(MOST)

    /** The one they mean, among calendars they follow. A name of one word has to be all they said. */
    fun match(want: String, places: List<BookPlace>): BookPlace? = places.firstOrNull { p ->
        VoiceNames.matches(want, p.name) || VoiceNames.words(p.name).size > 1 && VoiceNames.matches(p.name, want)
    }

    fun have(p: BookPlace, shown: Boolean) = EventCard(Kind.ANSWER, "MERU", "You already follow ${p.name}",
        listOf(Line(if (shown) "It’s in ${p.account}, and Meru shows it." else "It’s in ${p.account}. Meru isn’t showing it.", p.color)),
        buttons = if (shown) emptyList() else listOf(Button("Show it", Act.SHOW_CALENDAR, p.key, main = true)))

    fun offer(o: Offer): EventCard {
        val who = o.by.ifEmpty { "this site" }.replaceFirstChar { it.uppercase() }
        return if (o.link.feed) EventCard(Kind.ASK, "NOT ADDED YET", "$who has a calendar you can follow", listOf(Line(o.link.site)),
            buttons = listOf(Button("See what’s in it", Act.LOOK_INSIDE, o.link.address, main = true)))
        else EventCard(Kind.ASK, "NOT ADDED YET", if (o.by.isEmpty()) "This site has a calendar" else "$who has a calendar on its site",
            listOf(Line(o.link.site), Line("Pick Google Calendar there. Meru tells you when it’s here.")),
            buttons = listOf(Button("Open the site", Act.OPEN_SITE, o.link.address, main = true)))
    }

    fun which(offers: List<Offer>, tap: (Offer) -> String): EventCard {
        val owner = offers.singleOrNull { it.own }
        return EventCard(Kind.ASK, "YOUR TURN", "Which calendar?", listOf(Line("Tap one, or say it. Nothing is added yet.")), offers.map { o ->
            val more = o.what.ifEmpty { if (owner != null && owner !== o && owner.by.isNotEmpty()) "not ${owner.by}’s own" else "" }
            EventCard.Choice(tap(o), title(o), listOf(o.link.site, more).filter { it.isNotEmpty() && it != title(o) }.joinToString(" · "), if (o === owner) OWN else OTHER)
        })
    }
    fun title(o: Offer) = if (o.by.isEmpty()) o.link.site else "From ${o.by}" + if (o.own) " itself" else ""

    /** "The one from the theatre": its place in the list, its own words, or whose it is. */
    fun choice(said: SaidWords, offers: List<Offer>): Offer? {
        val words = VoiceNames.words(said.text)
        fun only(fits: (Offer) -> Boolean) = offers.filter(fits).singleOrNull()
        return said.whole.ordinal?.let { if (it < 0) offers.last() else offers.getOrNull(it) }
            ?: only { o -> VoiceNames.words(o.by + " " + o.link.site.substringBeforeLast('.')).any { w -> w.length > 2 && w != "the" && words.any { VoiceNames.same(it, w) } } }
            ?: offers.singleOrNull { it.own }?.takeIf { OWNS.containsMatchIn(said.text.lowercase()) }
    }
    private val OWNS = Regex("""\b(own|official|itself|themselves)\b""")

    fun dates(count: Int, by: String) = EventCard(Kind.ASK, "YOUR TURN", "I found the dates, but no calendar to follow",
        listOf(Line("I can add ${if (count == 1) "1 date" else "$count dates"} once. If ${by.ifEmpty { "the site" }} moves one, it won’t change here.")),
        buttons = listOf(Button("See the dates", Act.SEE_DATES, main = true)))

    fun noKey() = EventCard(Kind.FAIL, "CAN’T LOOK", "I need a search key to look for one", listOf(Line("If you have its link, you can paste it yourself.")),
        buttons = listOf(Button("Paste a link", Act.PASTE_LINK, main = true), Button("Add a key", Act.ADD_KEY)))

    fun nothing() = EventCard(Kind.ANSWER, "MERU", "I didn’t find a calendar to follow", listOf(Line("If you have its link, you can paste it yourself.")),
        buttons = listOf(Button("Paste a link", Act.PASTE_LINK, main = true)))

    /** A calendar link that was typed. Whoever holds one can see that calendar, so it goes nowhere. */
    fun keptBack(text: String): EventCard {
        val link = FeedLink.inText(text)
        return EventCard(Kind.ASK, "NOT SENT", "That’s a calendar link, so it stayed on this phone", listOf(Line("Voice never gets these links.")),
            buttons = listOf(if (link != null) Button("See what’s in it", Act.LOOK_INSIDE, link.address, main = true) else Button("Paste a link", Act.PASTE_LINK, main = true)))
    }

    const val MOST = 3
}
