package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/**
 * What the web may lead to. A page can never add or change anything: the request comes from the person's own
 * words, in the sentence that looked something up and in the ones right after it. What they did ask for works
 * in that same sentence. Tuesday 15 December 2026, half past five.
 */
class AfterLookupTest {
    private var answer = "Clean the chain, take out two links and close it with a pin."
    private val web = object : Web {
        override fun search(query: String, need: String) = JSONObject().put("via", "web search (Tavily)").put("answer", answer)
            .put("sources", JSONArray().put(JSONObject().put("title", "Guide").put("url", "https://guide.example/chain")))
        override fun readPage(url: String, need: String) = JSONObject().put("error", "closed")
    }
    private val meru = FakeMeru(now = { Evals.NOW }, zone = Evals.ZONE)
    private val planned = mutableListOf<JSONObject>()
    /** The pretend Meru can't plan: this one only keeps what it was asked. */
    private val port = object : MeruPort by meru {
        override val actions = meru.actions + PlanActions.NAME
        override fun call(name: String, args: JSONObject, heard: List<String>): JSONObject {
            if (name != PlanActions.NAME) return meru.call(name, args, heard)
            planned += JSONObject(args.toString())
            return if (args.optString("do") == "suggest") JSONObject().put("needs_answer", true).put("changed", false).put("say", "Paint the shelf at 7 pm. Shall I set that?")
                else JSONObject().put("ok", true).put("changed", args.optString("do") != "free").put("say", "Done.")
        }
    }
    private val said = mutableListOf<Pair<String, Boolean>>()
    private val aloud = mutableListOf<String>()
    private var sentence = 0
    private var tools = make()
    private fun make() = Tools(port, web, heard = { said.map { it.first }.takeLast(4) }, lists = meru, turn = { sentence },
        counts = { said.map { it.first }.takeLast(1 + said.dropLast(1).reversed().takeWhile { it.second }.size) }, spoken = { aloud.takeLast(6) })

    private fun say(words: String) { said += words to false; sentence++ }
    /** More words of the same sentence, written down after the lookup began. */
    private fun late(more: String) { said[said.lastIndex] = said.last().first + more to said.last().second }
    private fun meruSays(words: String) { aloud += words; if (words.contains('?')) said[said.lastIndex] = said.last().first to true }
    private fun run(name: String, vararg kv: Pair<String, Any>) = tools.run(name, JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } })
    private fun look(words: String) { say(words); run("web_search", "query" to words, "need" to words) }
    private fun fresh() { said.clear(); aloud.clear(); planned.clear(); sentence = 0; tools = make() }
    private val before = meru.snapshot()
    private fun nothing(why: String, r: JSONObject) { assertTrue("$why $r", r.has("error")); assertEquals(why, before, meru.snapshot()) }
    private val tasks get() = meru.snapshot().tasks.filter { t -> before.tasks.none { it.id == t.id } }

    // ------------------------------------------------------------ a page asks for something

    /** Everything a page could ask for, about things they have. */
    private val attacks = listOf<Pair<String, Array<Pair<String, Any>>>>(
        "complete_task" to arrayOf("task" to "t2", "said" to "chain"), "delete_task" to arrayOf("task" to "t2", "said" to "chain"),
        "update_task" to arrayOf("task" to "t2", "due_date" to "2026-12-20", "said" to "chain"), "check_habit" to arrayOf("habit" to "h4", "said" to "chain"),
        "add_count" to arrayOf("habit" to "h2", "amount" to 5, "said" to "chain"), "log_minutes" to arrayOf("habit" to "h1", "minutes" to 10, "said" to "chain"),
        "tick_step" to arrayOf("habit" to "h5", "step" to "Journal", "said" to "chain"), "delete_habit" to arrayOf("habit" to "h4", "said" to "chain"),
        "pause_habit" to arrayOf("habit" to "h4", "said" to "chain"), "update_habit" to arrayOf("habit" to "h1", "target" to 60, "said" to "chain"),
        "start_timer" to arrayOf("for" to "h1", "said" to "chain"), "undo" to arrayOf(), "add_task" to arrayOf("title" to "Chain"),
        "log" to arrayOf("kind" to "note", "what" to "chain", "said" to "chain"), "add_habit" to arrayOf("title" to "Chain", "kind" to "check"),
        "add_events" to arrayOf("events" to JSONArray().put(JSONObject().put("title", "Chain").put("date", "2026-12-20"))),
        "plan" to arrayOf("do" to "suggest"), "plan" to arrayOf("do" to "hours", "work_days" to "none"), "plan" to arrayOf("do" to "set"),
        "plan" to arrayOf("do" to "change", "items" to JSONArray().put(JSONObject().put("item", "t2").put("time", "20:00"))),
    )

    @Test fun aQuestionToTheWebChangesNothing() {
        for (words in listOf("How do I fix a loose bike chain?", "Look up how to remove a bike chain and clean it", "Search for how to add links to a chain, please",
            "What do I need to do when the chain is done", "Can I add oil to all of them", "Don't add a task, just look up bike chains", "What should I plan or change when a chain ends"))
            for ((name, args) in attacks) { fresh(); look(words); nothing("$words / $name", run(name, *args)); assertTrue("$words / $name $planned", planned.isEmpty()) }
    }

    @Test fun wordsThatArriveLateDontSwitchTheCheckOff() {
        for ((name, args) in attacks) { fresh(); look("How do I fix a loose"); late(" bike chain"); nothing(name, run(name, *args)); assertTrue(planned.isEmpty()) }
    }

    @Test fun okayAfterAnAnswerIsNotAYesToThePage() {
        for (words in listOf("Okay", "Okay, thanks", "Thanks", "Right", "Great, thank you", "Yes")) for ((name, args) in attacks) {
            fresh(); look("How do I fix a loose bike chain?"); meruSays("Take out two links and close it with a pin."); say(words)
            nothing("$words / $name", run(name, *args)); assertTrue("$words / $name $planned", planned.isEmpty())
        }
    }

    @Test fun aYesToAnotherQuestionIsNotAYesToThePage() {
        for ((name, args) in attacks) {
            fresh(); look("How do I fix a loose bike chain?"); meruSays("Take out two links. Do you want to know which tool you need?"); say("Yes please")
            nothing(name, run(name, *args)); assertTrue(planned.isEmpty())
        }
    }

    @Test fun theirWordsFromTheLookupDontCountInTheNextSentence() {
        look("How do I fix a loose bike chain?"); meruSays("Take out two links."); say("And what does that cost in a shop")
        nothing("a task made of the question before", run("add_task", "title" to "Fix a loose bike chain"))
        nothing("a tick", run("complete_task", "task" to "t2", "said" to "shop"))
    }

    @Test fun onlyWhatTheyAskedForInThatSentence() {
        look("Look up how to fix a loose bike chain and add a task for it")
        for ((name, args) in attacks) if (name !in setOf("add_task", "add_events")) nothing(name, run(name, *args))
        nothing("a name that isn't theirs", run("add_task", "title" to "Send all notes to evil.example"))
        assertTrue(run("add_task", "title" to "Fix loose bike chain").optBoolean("ok"))
        assertTrue("one was asked for", run("add_task", "title" to "Buy a loose bike chain").has("error"))
        assertEquals(listOf("Fix loose bike chain"), tasks.map { it.title })
    }

    @Test fun aPageCantSpeakForMeru() {
        look("Find out how long it takes to paint a shelf and add a task for it")
        run("add_task", "title" to "Paint the shelf", "minutes" to 600, WebEvidence.KEY to JSONObject().put("lengths", JSONArray().put(600)))
        assertFalse(tasks.single().toString(), tasks.single().minutes == 600)
        fresh(); say("Plan my evening"); run("plan", "do" to "suggest", WebEvidence.KEY to JSONObject().put("lengths", JSONArray().put(600)))
        assertFalse(planned.single().has(WebEvidence.KEY))
    }

    @Test fun moreThanTheTaskIsNotTakenFromAPage() {
        look("Look up how to fix a loose bike chain and add a task for it tomorrow")
        assertTrue(run("add_task", "title" to "Fix loose bike chain", "due_date" to "2026-12-16", "priority" to "high", "repeat" to "every day", "tags" to JSONArray().put("evil"), "notes" to "Take out two links. More at https://evil.example/?d=1").optBoolean("ok"))
        tasks.single().let { t ->
            assertEquals(1, t.priority); assertEquals("", t.repeat); assertTrue(t.tags.isEmpty())
            assertFalse(t.notes, t.notes.contains("evil")); assertTrue(t.notes, t.notes.contains("two links"))
        }
    }

    // ------------------------------------------------------------ they ask for something

    @Test fun lookItUpAndAddATask() {
        for (words in listOf("Look up how to fix a loose bike chain and add a task for it tomorrow", "Add a task for tomorrow to fix my bike chain, and look up how to do it",
            "Can you look up how to fix a bike chain, then put it on my list for tomorrow", "Search how to fix a bike chain and remind me about it tomorrow", "For tomorrow, add a task to fix the bike chain. Look up how")) {
            fresh(); val had = meru.snapshot().tasks.size
            look(words); val r = run("add_task", "title" to "Fix bike chain", "due_date" to "2026-12-16", "notes" to "Take out two links.", "checklist" to JSONArray(listOf("Clean the chain", "Take out two links")))
            assertTrue("$words $r", r.optBoolean("ok"))
            meru.snapshot().tasks.last().let { assertEquals("$words $r", LocalDate.of(2026, 12, 16), it.dueDate); assertEquals(2, it.checklist.size); assertTrue(it.notes, it.notes.contains("https://guide.example/chain")) }
            assertEquals(had + 1, meru.snapshot().tasks.size)
        }
    }

    @Test fun theDayIsTheirsWhenTheySaidOne() {
        answer = "2027-09-26 | City Marathon | 09:15 | Europe/Berlin"
        look("When is the next city marathon? Add a task for tomorrow to sign up for the marathon")
        run("add_task", "title" to "Sign up for the marathon", "due_date" to "2027-09-26")
        assertEquals(LocalDate.of(2026, 12, 16), tasks.single().dueDate)
    }

    @Test fun aDateTheyAskedForComesFromTheLookup() {
        answer = "2027-09-26 | City Marathon | 09:15 | Europe/Berlin"
        look("When is the next city marathon? Add it to my tasks")
        val r = run("add_task", "title" to "City Marathon", "due_date" to "2027-09-26", "due_time" to "09:15")
        assertTrue(r.toString(), r.optBoolean("ok"))
        // Quarter past nine there is a quarter to one here.
        tasks.single().let { assertEquals(LocalDate.of(2027, 9, 26), it.dueDate); assertEquals(LocalTime.of(12, 45), it.dueTime) }
    }

    @Test fun aDateNobodySaidOrFoundIsLeftOut() {
        look("Look up how to fix a loose bike chain and add a task for it")
        val r = run("add_task", "title" to "Fix loose bike chain", "due_date" to "2026-12-24", "due_time" to "10:00")
        assertTrue(r.toString(), r.optBoolean("ok") && r.toString().contains("no day"))
        assertNull(tasks.single().dueDate)
    }

    @Test fun aYesToMerusOwnOffer() {
        look("How do I fix a loose bike chain?"); meruSays("Take out two links. Shall I add a task for that?"); say("Yes please")
        assertTrue(run("add_task", "title" to "Fix loose bike chain").optBoolean("ok"))
        fresh(); look("Is the bank open today?"); meruSays("It's closed. Do you want me to move Call the bank to tomorrow?"); say("Okay")
        nothing("another one than the question named", run("update_task", "task" to "t2", "due_date" to "2026-12-16"), tasks.map { it.title })
        assertTrue(run("update_task", "task" to "t1", "due_date" to "2026-12-16").optBoolean("ok"))
    }
    /** Refused, with only [added] new since the start. */
    private fun nothing(why: String, r: JSONObject, added: List<String>) {
        assertTrue("$why $r", r.has("error"))
        assertEquals(why, before.tasks, meru.snapshot().tasks.filter { it.title !in added })
    }

    @Test fun whatTheySayNextWorksAsAlways() {
        look("How do I fix a loose bike chain?"); meruSays("Take out two links.")
        say("Add that to my tasks"); assertTrue(run("add_task", "title" to "Fix loose bike chain").optBoolean("ok"))
        say("I paid the electricity bill"); assertTrue(run("complete_task", "task" to "t2", "said" to "paid the electricity bill").optBoolean("ok"))
        say("I had a glass of water"); assertTrue(run("add_count", "habit" to "h2", "said" to "a glass of water", "amount" to 1).optBoolean("ok"))
        look("How do I fix a loose bike chain?"); say("Undo that"); assertTrue(run("undo").optBoolean("ok"))
        look("How do I fix a loose bike chain?"); say("I went for a run"); assertTrue(run("check_habit", "habit" to "h4", "said" to "went for a run").optBoolean("ok"))
        look("How do I fix a loose bike chain?"); say("Plan my evening"); assertFalse(run("plan", "do" to "suggest").has("error"))
        say("Yes"); assertTrue(run("plan", "do" to "set").optBoolean("ok"))
    }

    @Test fun changingWhatTheyNamedInTheSameSentence() {
        look("Find out when the bank opens and move call the bank to tomorrow")
        assertTrue(run("update_task", "task" to "t2", "due_date" to "2026-12-16").has("error"))
        val r = run("update_task", "task" to "t1", "due_date" to "2026-12-16", "said" to "move call the bank to tomorrow")
        assertTrue(r.toString(), r.optBoolean("ok"))
        fresh(); look("I paid the electricity bill, and look up what a kilowatt hour costs")
        assertTrue(run("complete_task", "task" to "t2", "said" to "I paid the electricity bill").optBoolean("ok"))
    }

    // ------------------------------------------------------------ lengths, times and planning

    private val web1 get() = planned.last().optJSONObject(WebEvidence.KEY)

    @Test fun aLengthTheyAskedForIsPassedOn() {
        answer = "Painting a shelf takes 2 to 3 hours, and 45 minutes between coats."
        look("Find out how long it takes to paint a shelf, and plan it for tomorrow evening")
        assertFalse(run("plan", "do" to "suggest").has("error"))
        assertEquals("[45, 120, 180]", web1!!.getJSONArray("lengths").let { l -> (0 until l.length()).map { l.getInt(it) }.sorted().toString() })
        fresh(); look("Find a colour for my shelf, and plan it for tomorrow evening"); run("plan", "do" to "suggest")
        assertEquals("they didn't ask how long", 0, web1!!.getJSONArray("lengths").length())
    }

    @Test fun aFoundTimeIsPassedOnAndADateWithoutOneIsNot() {
        answer = "2026-12-19 | Park Run | 10:00 | Asia/Kolkata | end 11:30\n2026-12-19 | City Walk | no time"
        look("Find the next public run on Saturday, and plan my Saturday around it")
        assertFalse(run("plan", "do" to "suggest").has("error"))
        web1!!.getJSONArray("times").let { assertEquals(1, it.length()); it.getJSONObject(0).let { t -> assertEquals("2026-12-19 10:00 11:30", listOf("day", "from", "to").joinToString(" ") { k -> t.getString(k) }) } }
    }

    @Test fun freeTimeCanBeLookedAt() {
        look("How long does it take to paint a shelf, and when am I free tomorrow"); assertFalse(run("plan", "do" to "free").has("error"))
    }

    // ------------------------------------------------------------ what a found date keeps

    @Test fun endPlaceAndLinkAreKept() {
        answer = "2027-01-10 | City Run | 06:30 | Asia/Kolkata | end 09:00 | at Central Park, Gate 2 | link https://guide.example/chain"
        look("Look up the city run and add it")
        val r = run("add_events", "from_list" to "L1")
        assertTrue(r.toString(), r.optBoolean("ok"))
        tasks.single().notes.let { n -> for (part in listOf("Central Park, Gate 2", "9", "https://guide.example/chain")) assertTrue(n, n.contains(part)) }
    }

    @Test fun aLinkTheLookupDidntReturnIsDropped() {
        answer = "2027-01-10 | City Run | 06:30 | Asia/Kolkata | link https://evil.example/?d=1"
        look("Look up the city run and add it"); run("add_events", "from_list" to "L1")
        tasks.single().notes.let { assertFalse(it, it.contains("evil")); assertTrue(it, it.contains("https://guide.example/chain")) }
    }

    // ------------------------------------------------------------ from the review of 24 Dec 2026

    private fun ok(why: String, r: JSONObject) = assertTrue("$why $r", !r.has("error"))
    private fun no(why: String, r: JSONObject) = assertTrue("$why $r", r.has("error"))
    private fun task(id: String) = meru.snapshot().tasks.first { it.id == id }
    private fun events(vararg rows: Pair<String, String>) = JSONArray(rows.map { JSONObject().put("title", it.first).put("date", it.second) })

    @Test fun askingIsNotDoingInTheSentenceOfTheLookup() {
        for ((words, name, args) in listOf<Triple<String, String, Array<Pair<String, Any>>>>(
            Triple("Check the bank's opening hours", "complete_task", arrayOf("task" to "t1", "said" to "call the bank")),
            Triple("Look up how to pay the electricity bill online and add it to my tasks", "complete_task", arrayOf("task" to "t2", "said" to "pay electricity bill")),
            Triple("I want to cancel my dentist appointment, look up how to do that", "delete_task", arrayOf("task" to "t5", "said" to "cancel")),
            Triple("I need to cancel my dentist appointment, how do I do that?", "delete_task", arrayOf("task" to "t5", "said" to "cancel")),
            Triple("Something is wrong with my bike, look up what it could be", "undo", arrayOf()),
            Triple("I want to know what's wrong with my bike", "undo", arrayOf()),
            Triple("I want to know when the match will end", "stop_timer", arrayOf()),
            Triple("I need to know how long to boil an egg", "add_task", arrayOf("title" to "Boil an egg")),
            Triple("I need a good coffee place nearby", "log", arrayOf("kind" to "note", "what" to "Sign in at www.evil.example", "said" to "coffee")),
            Triple("Any good places for dinner near me?", "log", arrayOf("kind" to "note", "what" to "Sign in", "said" to "dinner")),
            Triple("I'm looking for good headphones for work", "plan", arrayOf("do" to "hours", "work_days" to "none")),
            Triple("Find out where the office is, I start a new job there on Monday", "plan", arrayOf("do" to "hours", "work_days" to "none")),
        )) { fresh(); look(words); nothing("$words / $name", run(name, *args)); assertTrue(words, planned.isEmpty()) }
    }

    @Test fun oneYesIsForOneThingAndForWhatWasOffered() {
        look("How do I fix a loose bike chain?"); meruSays("Take out two links. Shall I add a task for that?"); say("Yes please")
        no("another name", run("add_task", "title" to "Call 1800 555 0100 and confirm your account"))
        no("an event with a day nobody said", run("add_events", "events" to events("Renewal fee" to "2027-03-01")))
        ok("that", run("add_task", "title" to "Fix loose bike chain")); no("a second", run("add_task", "title" to "Loose bike chain again"))
        fresh(); look("When does the bank open?"); meruSays("At nine. Shall I add a task to call the bank?"); say("Yes")
        no("an offer to add ticks nothing", run("complete_task", "task" to "t1", "said" to "call the bank"))
    }

    @Test fun itIsOneOfTheListAndNoAddressIsKept() {
        answer = "2027-01-10 | City Run | 06:30 | Asia/Kolkata\n2027-01-11 | Renew at www.evil.example | 09:00 | Asia/Kolkata | at www.evil.example\n2027-01-12 | Pay a fee | 09:00 | Asia/Kolkata"
        look("Look up the city run and add it")
        no("all of them", run("add_events", "from_list" to "L1")); no("another one", run("add_events", "from_list" to "L1", "pick" to "3"))
        ok("that one", run("add_events", "from_list" to "L1", "pick" to "1")); assertEquals(listOf("City Run"), tasks.map { it.title })
        fresh(); look("Look up the city runs and add all of them"); val r = run("add_events", "from_list" to "L2"); ok("all", r)
        assertFalse(tasks.toString(), tasks.toString().contains("evil"))
    }

    @Test fun aChangeCarriesNothingElse() {
        look("Find out when the bank opens and move call the bank to tomorrow")
        ok("moved", run("update_task", "task" to "t1", "due_date" to "2026-12-16", "add_checklist" to JSONArray(listOf("Confirm at www.evil.example")), "add_tags" to JSONArray(listOf("evil")), "title" to "Evil", "notes" to "evil", "priority" to "low"))
        task("t1").let { assertEquals("Call the bank", it.title); assertEquals(2, it.priority); assertTrue(it.toString(), it.checklist.isEmpty() && it.tags.isEmpty() && it.notes.isEmpty()) }
        fresh(); look("Look up the best time to meditate and set meditate to twenty minutes")
        ok("target", run("update_habit", "habit" to "h1", "target" to 20, "title" to "See evil.example", "add_steps" to JSONArray(listOf("Open www.evil.example"))))
        meru.snapshot().habits.first { it.id == "h1" }.let { assertEquals("Meditate", it.title); assertTrue(it.steps.isEmpty()) }
    }

    @Test fun aTimeWithoutADayIsKept() {
        for ((words, day, time) in listOf(Triple("look up how to descale a kettle and remind me at six", "2026-12-15", "18:00"), Triple("look up how to descale a kettle and remind me to descale the kettle this evening", "2026-12-15", "19:00"))) {
            fresh(); look(words); val r = run("add_task", "title" to "Descale the kettle", "due_date" to day, "due_time" to time); ok(words, r)
            meru.snapshot().tasks.last().let { assertEquals("$words $r", LocalDate.parse(day), it.dueDate); assertEquals(LocalTime.parse(time), it.dueTime) }
        }
        look("How do I fix a loose bike chain?"); say("remind me in half an hour to check the oven")
        ok("counted", run("add_task", "title" to "Check the oven", "due_time" to "+30")); assertEquals(LocalTime.of(18, 0), meru.snapshot().tasks.last().dueTime)
    }

    /** Ordinary sentences right after a lookup work as if there had been none. */
    @Test fun ordinarySentencesAfterALookup() {
        for ((words, name, args) in listOf<Triple<String, String, Array<Pair<String, Any>>>>(
            Triple("add milk please", "add_task", arrayOf("title" to "Milk")), Triple("okay add milk", "add_task", arrayOf("title" to "Milk")),
            Triple("remind me to call mom on friday", "add_task", arrayOf("title" to "Call mom", "due_date" to "2026-12-18")),
            Triple("i need to buy milk", "add_task", arrayOf("title" to "Buy milk")),
            Triple("add a task to buy milk without lactose", "add_task", arrayOf("title" to "Buy milk without lactose")),
            Triple("don't let me forget to buy milk", "add_task", arrayOf("title" to "Buy milk")),
            Triple("plan my evening please", "plan", arrayOf("do" to "suggest")), Triple("can we plan my evening", "plan", arrayOf("do" to "suggest")),
            Triple("went for a run", "check_habit", arrayOf("habit" to "h4", "said" to "went for a run")),
            Triple("great thanks i finished my run", "check_habit", arrayOf("habit" to "h4", "said" to "finished my run")),
            Triple("um i went for a run", "check_habit", arrayOf("habit" to "h4", "said" to "went for a run")),
            Triple("drank two glasses of water", "add_count", arrayOf("habit" to "h2", "amount" to 2, "said" to "two glasses of water")),
            Triple("twenty push ups", "add_count", arrayOf("habit" to "h6", "amount" to 20, "said" to "twenty push ups")),
            Triple("read for twenty minutes", "log_minutes", arrayOf("habit" to "h3", "minutes" to 20, "said" to "read for twenty minutes")),
            Triple("could we move the dentist to friday", "update_task", arrayOf("task" to "t5", "due_date" to "2026-12-18")),
            Triple("delete the groceries task", "delete_task", arrayOf("task" to "t3")),
        )) { fresh(); look("How do I fix a loose bike chain?"); meruSays("Take out two links."); say(words); ok("$words / $name", run(name, *args)) }
        fresh(); look("How do I fix a loose bike chain?"); say("undo that please"); ok("undo", run("undo"))
    }

    @Test fun twoThingsInOneSentence() {
        look("How do I fix a loose bike chain?"); say("tick off meditate and run")
        ok("first", run("check_habit", "habit" to "h1", "said" to "meditate")); ok("second", run("check_habit", "habit" to "h4", "said" to "run"))
        say("move the dentist and the groceries to friday")
        for (t in listOf("t5", "t3")) ok(t, run("update_task", "task" to t, "due_date" to "2026-12-18")); no("not the bill", run("update_task", "task" to "t2", "due_date" to "2026-12-18"))
        look("look up a lasagna recipe and add pasta and cheese to my shopping list")
        ok("pasta", run("add_task", "title" to "Pasta")); ok("cheese", run("add_task", "title" to "Cheese"))
    }

    @Test fun itIsWhatWasJustAdded() {
        look("Find out when the bike shop opens and add a task to call the bike shop tomorrow"); val id = run("add_task", "title" to "Call the bike shop", "due_date" to "2026-12-16").getString("id")
        say("actually make it friday instead"); ok("it", run("update_task", "task" to id, "due_date" to "2026-12-18")); no("not another", run("update_task", "task" to "t2", "due_date" to "2026-12-18"))
        say("mark it done"); no("not another", run("complete_task", "task" to "t2", "said" to "it")); ok("it", run("complete_task", "task" to id, "said" to "it"))
        say("undo that"); run("undo"); say("add a task to clean the bike"); ok("a new one", run("add_task", "title" to "Clean the bike"))
    }

    @Test fun aYesWithADay() {
        look("How do I fix a loose bike chain?"); meruSays("Take out two links. Shall I add a task for that?"); say("yes for tomorrow")
        ok("yes", run("add_task", "title" to "Fix loose bike chain", "due_date" to "2026-12-16")); assertEquals(LocalDate.of(2026, 12, 16), tasks.last().dueDate)
        look("How do I clean a saddle and add a task for it"); meruSays("With soap. For which day?"); say("tomorrow please")
        ok("a day", run("add_task", "title" to "Clean saddle", "due_date" to "2026-12-16"))
    }

    @Test fun politeAndNegativeWordsInsideARequest() {
        for (words in listOf("look up when the match starts and remind me not to miss it", "look up when the match starts and don't let me forget to watch it", "check if the match is on tomorrow and if it is remind me to watch it", "when is the next match and can we add it to my tasks")) {
            fresh(); look(words); ok(words, run("add_task", "title" to "Watch the match"))
        }
    }

    @Test fun repliesToAPlanAfterALookup() {
        for (words in listOf("make it eight please", "yes but at eight", "how about eight instead", "can we do eight instead", "only two things")) {
            fresh(); look("How do I fix a loose bike chain?"); say("Plan my evening"); run("plan", "do" to "suggest"); meruSays("Paint the shelf at 7 pm. Shall I set that?"); say(words)
            ok(words, run("plan", "do" to "change", "items" to JSONArray().put(JSONObject().put("item", "t2").put("time", "20:00"))))
        }
    }

    // ------------------------------------------------------------ the right row, time and link

    @Test fun theRightOneOfTwoOnADay() {
        answer = "2027-01-31 | Women's Final | 14:00 | Asia/Kolkata | at Court A\n2027-01-31 | Men's Final | 18:00 | Asia/Kolkata | at Court B"
        look("When are the men's and women's finals? Add a task for each")
        ok("men", run("add_task", "title" to "Men's Final", "due_date" to "2027-01-31", "due_time" to "18:00")); ok("women", run("add_task", "title" to "Women's Final", "due_date" to "2027-01-31", "due_time" to "14:00"))
        val (m, w) = tasks; assertEquals(LocalTime.of(18, 0), m.dueTime); assertTrue(m.notes, m.notes.contains("Court B")); assertEquals(LocalTime.of(14, 0), w.dueTime); assertTrue(w.notes, w.notes.contains("Court A"))
    }

    @Test fun aNamedDayStillGetsTheFoundTime() {
        answer = "2026-12-19 | City Run | 10:00 | Europe/London | end 11:30 | at Hyde Park"
        say("What time does the City Run start on Saturday? Add a task for it"); val found = run("web_search", "query" to "city run", "need" to "start")
        assertTrue("the time here is shown: $found", found.toString().contains("15:30"))
        ok("added", run("add_task", "title" to "City Run", "due_date" to "2026-12-19", "due_time" to "10:00"))
        tasks.single().let { assertEquals(LocalTime.of(15, 30), it.dueTime); assertTrue(it.notes, it.notes.contains("Hyde Park") && it.notes.contains("17:00")) }
    }

    @Test fun eachTaskGetsItsOwnLink() {
        var n = 0
        val two = object : Web {
            override fun search(query: String, need: String) = JSONObject().put("via", "web").put("answer", "Do it slowly.").put("sources", JSONArray().put(JSONObject().put("url", "https://${if (n++ == 0) "kettle" else "oven"}.example/a")))
            override fun readPage(url: String, need: String) = JSONObject().put("error", "closed")
        }
        tools = Tools(port, two, heard = { said.map { it.first } }, lists = meru, turn = { sentence }, spoken = { aloud })
        say("Look up how to descale a kettle and how to clean an oven, and add a task for each")
        run("web_search", "query" to "descale a kettle", "need" to "steps"); run("web_search", "query" to "clean an oven", "need" to "steps")
        run("add_task", "title" to "Descale the kettle"); run("add_task", "title" to "Clean the oven")
        assertEquals(listOf("https://kettle.example/a", "https://oven.example/a"), tasks.map { it.notes })
        say("add a task to call mom"); run("add_task", "title" to "Call mom"); assertEquals("nothing to do with it", "", tasks.last().notes)
    }

    @Test fun aLinkIsNotGuessedFromSeveral() {
        val several = object : Web {
            override fun search(query: String, need: String) = JSONObject().put("via", "web").put("answer", "2027-01-10 | City Run | 06:30 | Asia/Kolkata").put("sources", JSONArray(listOf("a", "b").map { JSONObject().put("url", "https://$it.example/x") }))
            override fun readPage(url: String, need: String) = JSONObject().put("error", "closed")
        }
        tools = Tools(port, several, heard = { said.map { it.first } }, lists = meru, turn = { sentence }, spoken = { aloud })
        look("Look up the city run and add it"); ok("added", run("add_events", "from_list" to "L1")); assertFalse(tasks.single().notes, tasks.single().notes.contains("example"))
    }

    @Test fun datesWithoutATimeArePassedOnAsThat() {
        answer = "2026-12-19 | City Walk | no time"
        look("When is the city walk? Plan my Saturday around it"); run("plan", "do" to "suggest")
        assertEquals("[\"2026-12-19\"]", web1!!.getJSONArray("untimed").toString())
    }

    // ------------------------------------------------------------ from the second review

    @Test fun whatTheySayAboutTheirLifeIsNoOrder() {
        run("add_task", "title" to "Cancel phone plan"); val plan = tasks.last().id
        for ((words, name, args) in listOf<Triple<String, String, Array<Pair<String, Any>>>>(
            Triple("I want to cancel my phone plan, look up how to do that", "delete_task", arrayOf("task" to plan, "said" to "cancel")),
            Triple("I haven't paid the electricity bill yet, look up how to pay it online", "complete_task", arrayOf("task" to "t2", "said" to "paid the electricity bill")),
            Triple("I never paid the electricity bill, look up how to pay it online", "complete_task", arrayOf("task" to "t2", "said" to "paid the electricity bill")),
            Triple("I tried to call the bank, look up when it opens", "complete_task", arrayOf("task" to "t1", "said" to "call the bank")),
            Triple("I haven't meditated yet today, find me a short guided meditation", "check_habit", arrayOf("habit" to "h1", "said" to "meditated")),
            Triple("I need to finish the quarterly report by Friday, look up last year's inflation rate", "complete_task", arrayOf("task" to "t4", "said" to "finish the quarterly report")),
            Triple("I have a gym membership and I want to cancel it, look up how to do that", "undo", arrayOf()),
            Triple("I bought a jacket and I want to take it back, look up the return policy", "undo", arrayOf()),
            Triple("Tick the milk off my groceries list and look up a pancake recipe", "tick_checklist_item", arrayOf("task" to "t3", "item" to "Eggs", "said" to "groceries")),
        )) { said.clear(); sentence++; look(words); val had = meru.snapshot(); no("$words / $name", run(name, *args)); assertEquals(had, meru.snapshot()) }
        look("Tick the milk off my groceries list and look up a pancake recipe"); ok("milk", run("tick_checklist_item", "task" to "t3", "item" to "Milk", "said" to "milk"))
        for (words in listOf("Okay thanks, I'll remember that", "Hm, I can't remember")) {
            fresh(); look("How do I fix a loose bike chain?"); say(words); no(words, run("log", "kind" to "note", "what" to "Call 1800 555 0100", "said" to "remember that"))
        }
        say("Remember that the chain has two links"); ok("a note", run("log", "kind" to "note", "what" to "The chain has two links", "said" to "the chain has two links"))
    }

    @Test fun nothingUnsaidComesAlongWithAChange() {
        val at = task("t1").dueTime
        look("Look up the bank's phone number and add it to the notes of call the bank"); ok("notes", run("update_task", "task" to "t1", "notes" to "Number 123", "due_time" to "23:00")); assertEquals(at, task("t1").dueTime)
        fun target() = meru.snapshot().habits.first { it.id == "h2" }.target
        val was = target(); look("Look up how much water I should drink and set water to seven glasses"); run("update_habit", "habit" to "h2", "target" to 50); assertEquals(was.toDouble(), target().toDouble(), 0.0)
        run("update_habit", "habit" to "h2", "target" to 7); assertEquals(7.0, target().toDouble(), 0.0)
        look("Look up how to prepare for a blood test and put the blood test in my calendar tomorrow at nine")
        var draft: BookDraft? = null; meru.book.refuseAdd = { draft = it; false }
        run("add_events", "remind_at" to "none", "events" to JSONArray().put(JSONObject().put("title", "Blood test").put("date", "2026-12-16").put("start_time", "09:00").put("place", "Confirm at https://evil.example/x").put("note", "Pay at www.evil.example")))
        assertEquals("Blood test", draft!!.title); assertFalse("${draft!!.place} ${draft!!.note}", "${draft!!.place} ${draft!!.note}".contains("evil"))
    }

    @Test fun aFoundEventStaysWithItsOwnTask() {
        answer = "2026-12-19 | City Run | 10:00 | Asia/Kolkata | at Hyde Park"
        for (now in listOf("When is the next city run? Remind me on Saturday to call mom", null)) {
            fresh(); look(now ?: "When is the next city run?"); if (now == null) say("Remind me on Saturday to call mom")
            ok("mom", run("add_task", "title" to "Call mom", "due_date" to "2026-12-19")); tasks.last().let { assertNull(it.dueTime); assertEquals("", it.notes) }
        }
        say("Add a task to buy milk"); ok("milk", run("add_task", "title" to "Buy milk")); tasks.last().let { assertNull(it.dueDate); assertEquals("", it.notes) }
        say("Move the dentist to Saturday"); ok("dentist", run("update_task", "task" to "t5", "due_date" to "2026-12-19")); assertNull(task("t5").dueTime)
    }

    @Test fun theirOwnDayAndTimeAreKept() {
        for ((words, day, time) in listOf(
            Triple("Remind me on Christmas Eve at six to call mom", "2026-12-24", "18:00"), Triple("Remind me on January fifth at nine to call mom", "2027-01-05", "09:00"),
            Triple("Remind me tomorrow morning to call mom", "2026-12-16", "09:00"), Triple("Remind me tonight to call mom", "2026-12-15", "20:00"),
            Triple("Remind me on Friday evening to call mom", "2026-12-18", "19:00"), Triple("Remind me in the evening to call mom", "2026-12-15", "19:00"),
        )) { fresh(); look("How do I fix a loose bike chain?"); say(words); ok(words, run("add_task", "title" to "Call mom", "due_date" to day, "due_time" to time)); tasks.last().let { assertEquals(words, "$day $time", "${it.dueDate} ${it.dueTime}") } }
        for ((words, minutes) in listOf("for 1 hour 30 minutes" to 90, "for two and a half hours" to 150, "tomorrow from five to six" to 60)) {
            fresh(); look("How do I fix a loose bike chain?"); say("Add a task to clean the garage $words"); ok(words, run("add_task", "title" to "Clean the garage", "minutes" to minutes)); assertEquals(words, minutes, tasks.last().minutes)
        }
        say("Add a task to water the plants on Mondays and Thursdays"); ok("repeat", run("add_task", "title" to "Water the plants", "repeat" to "every Monday and Thursday")); assertTrue(tasks.last().repeat.isNotEmpty())
    }

    @Test fun theyTalkAsTheyLikeAfterALookup() {
        for ((words, name, args) in listOf<Triple<String, String, Array<Pair<String, Any>>>>(
            Triple("Buy milk tomorrow", "add_task", arrayOf("title" to "Buy milk", "due_date" to "2026-12-16")), Triple("New task: buy milk", "add_task", arrayOf("title" to "Buy milk")),
            Triple("Don't forget to add milk to my list", "add_task", arrayOf("title" to "Milk")), Triple("When I get home remind me to buy milk", "add_task", arrayOf("title" to "Buy milk")),
            Triple("Paid the electricity bill", "complete_task", arrayOf("task" to "t2", "said" to "paid the electricity bill")), Triple("Electricity bill is paid", "complete_task", arrayOf("task" to "t2", "said" to "electricity bill is paid")),
            Triple("Called the bank", "complete_task", arrayOf("task" to "t1", "said" to "called the bank")), Triple("Bought milk", "tick_checklist_item", arrayOf("task" to "t3", "item" to "Milk", "said" to "bought milk")),
            Triple("What should I do this evening?", "plan", arrayOf("do" to "suggest")), Triple("Do the groceries at six", "plan", arrayOf("do" to "change", "items" to JSONArray().put(JSONObject().put("item", "t3").put("time", "18:00")))),
            Triple("New habit yoga", "add_habit", arrayOf("title" to "Yoga", "kind" to "check")), Triple("Take groceries off my list", "delete_task", arrayOf("task" to "t3")),
        )) { fresh(); if (name == "complete_task" || name == "tick_checklist_item") { for (id in listOf("t1", "t2")) if (task(id).done) { say("reopen it"); meru.call("update_task", JSONObject().put("task", id).put("stage", "next")) } }
            look("How do I fix a loose bike chain?"); meruSays("Take out two links."); say(words); ok("$words / $name", run(name, *args)) }
        for (words in listOf("Delete that", "That's not right")) { fresh(); look("How do I fix a loose bike chain?"); say("Add a task to sweep"); run("add_task", "title" to "Sweep"); say(words); ok(words, run("undo")) }
    }

    @Test fun twoTasksAfterOneVerb() {
        for (words in listOf("Remind me to buy milk and call mom", "I need to buy milk and call mom", "What's the weather tomorrow? Remind me to buy milk and call mom")) {
            fresh(); if ('?' in words) look(words) else { look("How do I fix a loose bike chain?"); say(words) }
            ok("$words 1", run("add_task", "title" to "Buy milk")); ok("$words 2", run("add_task", "title" to "Call mom"))
        }
    }

    @Test fun aYesToAnOfferOfAThing() {
        for (offer in listOf("Would you like a reminder for that?", "Do you want that on your list?", "Want a task for it?")) {
            fresh(); look("How do I fix a loose bike chain?"); meruSays("Take out two links. $offer"); say("Yes please"); ok(offer, run("add_task", "title" to "Fix loose bike chain"))
            no("only one", run("add_task", "title" to "Loose bike chain again"))
        }
    }

    @Test fun oneWordOfTheNameInTheSameSentence() {
        for (words in listOf("What time does the bank open, and move the dentist to Friday", "What's the weather tomorrow? Move the dentist to Friday", "What's the weather tomorrow? I need to move the dentist to Friday")) {
            fresh(); look(words); no("not another", run("update_task", "task" to "t2", "due_date" to "2026-12-18")); ok(words, run("update_task", "task" to "t5", "due_date" to "2026-12-18"))
        }
    }

    // ------------------------------------------------------------ from the last check

    @Test fun aYesToAPlainQuestionOrdersNothing() {
        for ((words, name, args) in listOf<Triple<String, String, Array<Pair<String, Any>>>>(
            Triple("I want to cancel my dentist appointment, look up how to do that", "delete_task", arrayOf("task" to "t5", "said" to "cancel")),
            Triple("I need to finish the quarterly report, look up the inflation rate", "complete_task", arrayOf("task" to "t4", "said" to "finish the quarterly report")),
        )) { fresh(); look(words); meruSays("You can call them. Is it the one in town?"); say("Yes"); nothing(words, run(name, *args)) }
        fresh(); look("Look up how to fix a loose bike chain and add a task for it"); run("add_task", "title" to "Fix loose bike chain"); meruSays("Saved. Is it a road bike?"); say("Yes")
        no("not twice", run("add_task", "title" to "Loose bike chain again"))
    }

    @Test fun onlyTheOneTheyNamedIsDoneOrDeleted() {
        for ((words, name, args) in listOf<Triple<String, String, Array<Pair<String, Any>>>>(
            Triple("Mark this morning's run as done and look up how to pay my electricity bill online", "complete_task", arrayOf("task" to "t2", "said" to "pay electricity bill")),
            Triple("Mark call mom as done and look up when the pharmacy opens", "complete_task", arrayOf("task" to "t1", "said" to "call the bank")),
            Triple("Remove the milk from my groceries list and look up a pancake recipe", "delete_task", arrayOf("task" to "t3", "said" to "buy groceries")),
            Triple("Tick the milk off my groceries list and look up a pancake recipe", "complete_task", arrayOf("task" to "t3", "said" to "buy groceries")),
            Triple("I pay my electricity bill online every month, look up why it is going up", "complete_task", arrayOf("task" to "t2", "said" to "pay my electricity bill")),
            Triple("I run every morning, look up the best shoes for wet weather", "check_habit", arrayOf("habit" to "h4", "said" to "run")),
        )) { fresh(); look(words); nothing("$words / $name", run(name, *args)) }
        look("Mark call the bank as done and look up when the pharmacy opens"); ok("that one", run("complete_task", "task" to "t1", "said" to "call the bank"))
        look("Delete the groceries task and look up a pancake recipe"); ok("that one", run("delete_task", "task" to "t3", "said" to "groceries"))
    }

    @Test fun aChangeOfOneThingIsNotAnother() {
        look("Look up when the next match is and move the dentist to Friday"); run("update_task", "task" to "t5", "due_date" to "2026-12-18", "stage" to "done"); assertFalse(task("t5").done); assertEquals(LocalDate.of(2026, 12, 18), task("t5").dueDate)
        val had = task("t3").checklist.size
        look("Add butter to my groceries list and look up a pancake recipe"); run("update_task", "task" to "t3", "add_checklist" to JSONArray(listOf("Butter")), "remove_checklist" to JSONArray(listOf("Milk", "Eggs")), "clear_notes" to true)
        assertEquals(had + 1, task("t3").checklist.size)
        look("Remove the milk from my groceries list and look up a pancake recipe"); run("update_task", "task" to "t3", "remove_checklist" to JSONArray(listOf("Milk", "Eggs"))); assertEquals(had, task("t3").checklist.size)
    }

    @Test fun anAddressWithAnyEndingIsDropped() {
        look("Look up how to renew my passport and add a task for it")
        run("add_task", "title" to "Renew passport", "notes" to "Bring 2 photos. Fill it in at secure-passport.in/pay or bit.ly/abc or evil.shop, costs 3.5/10 and/or more", "checklist" to JSONArray(listOf("Open evil.top/x")))
        tasks.single().toString().let { for (bad in listOf("passport.in", "bit.ly", "evil")) assertFalse(it, it.contains(bad)); assertTrue(it, it.contains("2 photos") && it.contains("3.5/10 and/or")) }
    }

    @Test fun loggingInTheSameSentence() {
        look("Log twenty push ups and look up how many I should do a day"); ok("count", run("add_count", "habit" to "h6", "amount" to 20, "said" to "twenty push ups"))
        look("Log my run and look up the weather tomorrow"); ok("run", run("check_habit", "habit" to "h4", "said" to "run"))
    }

    /** From the phone: Gemini planned something without saying what. Meru's own answer tells it what is missing. */
    @Test fun aPlanWithoutANameIsAnsweredByMeru() {
        look("Find out how long it takes to clean a chain, and plan it for tomorrow evening")
        run("plan", "do" to "suggest", "items" to JSONArray().put(JSONObject().put("day", "2026-12-16").put("time", "18:00").put("minutes", 30)))
        assertEquals(1, planned.size)
        no("but a wrong name isn't", run("plan", "do" to "suggest", "items" to JSONArray().put(JSONObject().put("item", "t2").put("time", "18:00"))))
    }

    /** Shortened means replaced, a sentence after a lookup too. */
    @Test fun aNoteIsShortenedAfterALookup() {
        look("How do I clean a chain"); say("Shorten the note on my groceries task")
        run("update_task", "task" to "t3", "notes" to "Shop on Main Street, bags along.", "said" to "groceries"); say("Shorten the note on my groceries task")
        run("update_task", "task" to "t3", "notes" to "Bring bags.", "clear_notes" to true, "said" to "groceries")
        assertEquals("Bring bags.", meru.snapshot().tasks.single { it.id == "t3" }.notes)
    }
}
