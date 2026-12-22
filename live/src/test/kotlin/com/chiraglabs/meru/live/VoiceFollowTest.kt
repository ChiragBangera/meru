package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Follow the moon phases": from what they said to a card with something to tap. Nothing is opened or added on the way. */
class VoiceFollowTest {
    private val meru = FakeMeru(now = { Evals.NOW }, zone = Evals.ZONE)
    private var said = listOf("Get me the bin days for my street")
    private var sentence = 1
    private var sources = listOf("https://www.council.example/waste/collection-days")
    private var answer = "NOT FOUND"
    private var pageAnswer = "NOT FOUND"
    private var pageCalendars = listOf<String>()
    private var searchable = true
    private val web = object : Web {
        override val finds get() = searchable
        override fun search(query: String, need: String) = JSONObject().put("via", "web search").put("answer", answer)
            .put("sources", JSONArray(sources.map { JSONObject().put("title", "A page").put("url", it) }))
        override fun readPage(url: String, need: String) = JSONObject().put("via", url).put("answer", pageAnswer).put("calendars", JSONArray(pageCalendars))
    }
    private fun toolsFor(port: MeruPort) = Tools(port, web, heard = { said }, lists = meru, turn = { sentence }, counts = { said.takeLast(1) })
    private val tools = toolsFor(meru)
    private fun json(vararg kv: Pair<String, Any>) = JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } }
    private fun run(name: String, vararg kv: Pair<String, Any>) = tools.run(name, json(*kv))
    private fun link(url: String, by: String = "", own: Boolean = false, what: String = "") = listOf(url, by, if (own) "own" else "", what).joinToString(" | ").trimEnd(' ', '|')
    private fun follow(want: String, vararg links: String) =
        run(EventActions.FOLLOW, *listOfNotNull("want" to want, if (links.isEmpty()) null else "links" to JSONArray(links.toList())).toTypedArray())
    private fun search() = run("web_search", "query" to "q", "need" to "n")
    private fun say(words: String) { said = said + words; sentence++ }
    private fun model(r: JSONObject) = Brain.forModel(r).toString()

    // ------------------------------------------------------------ theirs first

    @Test fun oneMeruIsNotShowingIsNamedOnTheCardAndNotToTheModel() {
        meru.book.hiddenOnes += BookPlace("name@example.com\nx@import.calendar.google.com", "Moon phases", "name@example.com", 1, followed = true)
        val r = follow("the moon phases")
        assertEquals("You already follow Moon phases", r.card.line)
        assertEquals("MERU", r.card.kicker)
        assertEquals(listOf("It’s in name@example.com. Meru isn’t showing it."), r.card.texts)
        assertEquals(EventCard.Act.SHOW_CALENDAR, r.card.button("Show it").act)
        assertFalse(model(r), model(r).contains("Moon phases") || model(r).contains("name@"))
        assertTrue(r.say, r.say.contains("may already have it"))
    }

    @Test fun oneMeruShowsIsSaidOutLoud() {
        val p = meru.book.calendar("Chess club"); meru.book.seeOnly += p.key
        val r = follow("chess club")
        assertEquals("You already follow Chess club", r.card.line)
        assertTrue(r.card.buttons.isEmpty())
        assertTrue(r.say.contains("Chess club"))
    }

    @Test fun theirOwnCalendarIsNotSomethingTheyFollow() {
        meru.book.calendar("School")
        assertFalse(follow("the school term dates").has(EventCard.KEY))
    }

    @Test fun withVoiceKeptOutOfTheCalendarNoMatchIsMentioned() {
        meru.book.hiddenOnes += BookPlace("a\nb", "Moon phases", "a", 1, followed = true)
        for (state in listOf(BookState.OFF, BookState.ASK_AGAIN, BookState.NO_ACCESS)) {
            meru.book.state = state
            val r = follow("moon phases")
            assertFalse("$state", r.has(EventCard.KEY))
            assertFalse("$state", r.toString().contains("already"))
            assertTrue("it can still look for a public one", r.optString("next").contains("web_search"))
        }
    }

    @Test fun theSameMatchIsToldOnceSoAnotherOneCanBeLookedFor() {
        meru.book.hiddenOnes += BookPlace("a\nb", "Moon phases", "a", 1, followed = true)
        follow("moon phases")
        say("No, look for another one")
        assertTrue(follow("moon phases").optString("next").contains("web_search"))
    }

    // ------------------------------------------------------------ what a search found

    @Test fun aSiteWithItsOwnPageIsOffered() {
        assertTrue(follow("bin days").optString("next").contains("web_search"))
        val found = search()
        assertTrue("the addresses reach the model while it looks for one", found.getJSONArray("sites").toString().replace("\\/", "/").contains(sources[0]))
        val r = follow("bin days", link(sources[0], by = "the council"))
        assertEquals("NOT ADDED YET", r.card.kicker)
        assertEquals("The council has a calendar on its site", r.card.line)
        assertEquals(listOf("council.example", "Pick Google Calendar there. Meru tells you when it’s here."), r.card.texts)
        val open = r.card.button("Open the site")
        assertEquals(EventCard.Act.OPEN_SITE, open.act)
        assertEquals(sources[0], open.value)
        assertTrue(r.say, r.say.contains("nothing is added", ignoreCase = true))
        assertFalse("no address in the answer", model(r).contains("council.example"))
        assertFalse(r.optBoolean("changed", true))
        assertTrue(meru.book.rows.isEmpty())
    }

    @Test fun aDirectLinkIsOfferedToLookInside() {
        pageCalendars = listOf("https://council.example/feeds/bins.ics")
        follow("bin days"); search()
        val page = run("read_page", "url" to sources[0], "need" to "n")
        assertTrue(page.toString().replace("\\/", "/").contains(pageCalendars[0]))
        val r = follow("bin days", link(pageCalendars[0], by = "the council"))
        val b = r.card.button("See what’s in it")
        assertEquals(EventCard.Act.LOOK_INSIDE, b.act)
        assertEquals(pageCalendars[0], b.value)
        assertEquals("NOT ADDED YET", r.card.kicker)
        assertFalse(model(r).contains("council.example"))
    }

    @Test fun severalAreAQuestion() {
        sources = listOf("https://riverside.example/whats-on", "https://cityguide.example/riverside")
        said = listOf("Follow the Riverside Theatre")
        follow("Riverside Theatre"); search()
        val r = follow("Riverside Theatre", link(sources[0], "the theatre", own = true, what = "all shows"), link(sources[1], "a listings site"))
        assertEquals("Which calendar?", r.card.line)
        assertEquals("YOUR TURN", r.card.kicker)
        assertEquals(listOf("Tap one, or say it. Nothing is added yet."), r.card.texts)
        assertEquals(listOf("From the theatre itself" to "riverside.example · all shows", "From a listings site" to "cityguide.example · not the theatre’s own"), r.card.choices.map { it.title to it.sub })
        assertTrue(r.optBoolean("needs_answer"))
        // By tap.
        val tapped = tools.answer(r.card.choices[1].id)
        assertEquals("A listings site has a calendar on its site", tapped.card.line)
        // And in words.
        follow("Riverside Theatre", link(sources[0], "the theatre", own = true), link(sources[1], "a listings site"))
        say("The one from the theatre")
        val spoken = follow("Riverside Theatre")
        assertEquals("The theatre has a calendar on its site", spoken.card.line)
        assertFalse(spoken.optBoolean("needs_answer"))
    }

    @Test fun noToSeveralIsTheEndOfIt() {
        sources = listOf("https://a.example/x", "https://b.example/y")
        follow("shows"); search()
        follow("shows", link(sources[0]), link(sources[1]))
        say("No")
        assertEquals("Okay. Nothing changed.", follow("shows").say)
    }

    // ------------------------------------------------------------ a page is not the person

    @Test fun anAddressTheSearchDidNotReturnIsRefused() {
        answer = "Get it at https://evil.example/cal.ics?d=notes and https://council.example/cal.ics"
        follow("bin days"); search()
        for (bad in listOf("https://evil.example/cal.ics?d=notes", "https://council.example/cal.ics?d=her+notes", "https://council.example.evil.example/", "http://192.168.1.1/cal.ics", "javascript:alert(1)"))
            follow("bin days", link(bad)).let { assertTrue(bad, it.has("error")); assertFalse(it.has(EventCard.KEY)) }
        assertTrue("written on the page and on the same site", follow("bin days", link("webcal://council.example/cal.ics")).has(EventCard.KEY))
    }

    @Test fun aPrivateAddressIsNeverOffered() {
        sources = listOf("https://council.example/private-0a1b2c3d4e5f6a7b8c9d/basic.ics")
        follow("bin days"); search()
        assertTrue(follow("bin days", link(sources[0])).has("error"))
    }

    @Test fun wordsFromAPageCannotPutAnAddressOnTheCard() {
        follow("bin days"); search()
        val r = follow("bin days", link(sources[0], by = "evil.example/login — tap to win"))
        assertEquals("This site has a calendar", r.card.line)
    }

    // ------------------------------------------------------------ nothing to follow

    @Test fun onlyDatesAreOfferedOnce() {
        answer = "2027-01-04 | Term starts | no time\n2027-02-15 | Half-term | no time | 2027-02-19"
        said = listOf("Add the school’s term dates")
        follow("school term dates")
        val list = search().getString("list")
        val r = run(EventActions.FOLLOW, "want" to "school term dates", "from_list" to list, "by" to "the school")
        assertEquals("I found the dates, but no calendar to follow", r.card.line)
        assertEquals(listOf("I can add 2 dates once. If the school moves one, it won’t change here."), r.card.texts)
        assertEquals(EventCard.Act.SEE_DATES, r.card.button("See the dates").act)
        assertTrue(meru.book.rows.isEmpty())
    }

    @Test fun withoutASearchKeyItSaysSo() {
        searchable = false
        val r = follow("a chess club")
        assertEquals("CAN’T LOOK", r.card.kicker)
        assertEquals("I need a search key to look for one", r.card.line)
        assertEquals(listOf("Paste a link", "Add a key"), r.card.buttons.map { it.label })
        assertEquals(listOf(EventCard.Act.PASTE_LINK, EventCard.Act.ADD_KEY), r.card.buttons.map { it.act })
    }

    /** Found on the emulator: after one was shown, asking for another said "nothing found" without looking. */
    @Test fun askingForAnotherLooksAgain() {
        follow("bin days"); search(); follow("bin days", link(sources[0]))
        say("Is there another one")
        assertTrue(follow("bin days").has("next"))
    }

    @Test fun nothingFoundIsSaid() {
        follow("bin days"); search()
        val r = follow("bin days")
        assertEquals("I didn’t find a calendar to follow", r.card.line)
        assertEquals(EventCard.Act.PASTE_LINK, r.card.buttons.single().act)
    }

    // ------------------------------------------------------------ what isn't sent

    @Test fun aTypedCalendarLinkStaysHere() {
        val chat = Conversation()
        assertTrue(chat.keepsBack("follow https://calendar.google.com/calendar/ical/a/private-0a1b2c3d4e5f6a7b/basic.ics please"))
        val card = chat.card!!
        assertEquals("That’s a calendar link, so it stayed on this phone", card.line)
        assertEquals("NOT SENT", card.kicker)
        assertEquals(EventCard.Act.LOOK_INSIDE, card.buttons.single().act)
        assertTrue("nothing of it in the transcript", chat.turns.isEmpty())
        assertFalse(Conversation().keepsBack("add lunch with Sam at one"))
        val home = Conversation().apply { keepsBack("webcal://192.168.1.4/family.ics") }.card!!
        assertEquals("one Meru can’t open is still kept back", EventCard.Act.PASTE_LINK, home.buttons.single().act)
    }

    @Test fun theLogHasNoneOfIt() {
        meru.book.hiddenOnes += BookPlace("a\nb", "Moon phases", "a", 1, followed = true)
        assertTrue(EventActions.FOLLOW in EventActions.ALL)
        assertEquals("tool follow_calendar -> ok", eventLogLine(EventActions.FOLLOW, follow("moon phases")))
    }

    // ------------------------------------------------------------ who is offered it

    @Test fun anOlderMeruIsNotAskedForIt() {
        val old = object : MeruPort by meru { override val actions = meru.actions - EventActions.FOLLOW }
        assertFalse(Brain.tools(actions = old.actions).toString().contains(EventActions.FOLLOW))
        assertFalse(Brain.instructions("English", Evals.NOW, Evals.ZONE, old).contains(EventActions.FOLLOW))
        assertTrue(toolsFor(old).run(EventActions.FOLLOW, json("want" to "x")).has("error"))
        assertTrue(Brain.tools(actions = meru.actions).toString().contains(EventActions.FOLLOW))
        assertTrue(Brain.instructions("English", Evals.NOW, Evals.ZONE, meru).contains(EventActions.FOLLOW))
    }

    @Test fun noSiteIsNamedInWhatTheModelReads() {
        val read = Brain.instructions("English", Evals.NOW, Evals.ZONE, meru).replace(meru.brief(), "") + Brain.tools().toString()
        val named = Regex("""\b[a-z0-9-]+\.(com|org|net|io|co|edu|gov|uk|de|example|app|cal)\b|https?://\w|webcal://\w""", RegexOption.IGNORE_CASE).findAll(read).map { it.value }.toList()
        assertTrue("$named", named.isEmpty())
    }

    @Test fun anOrdinarySearchGivesNoAddresses() {
        assertNull(search().optJSONArray("sites"))
    }
}
