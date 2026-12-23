package com.chiraglabs.meru.voice

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chiraglabs.meru.data.AppDatabase
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.live.MeruPort
import com.chiraglabs.meru.live.Tools
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

/** Force the proposed write through both guards, then inspect actual storage on a clean fixture. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VoiceEvidenceTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = LocalDateTime.of(2026, 12, 15, 17, 30).atZone(zone).toInstant().toEpochMilli()

    private fun attempt(words: List<String>, proposed: String, target: Int? = null, direct: Boolean = false, title: String = "Cycling"): List<String> {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        return try {
            val repo = Repository(db)
            val voice = VoiceActions(repo, db, now = { now }, zone = zone)
            val port = object : MeruPort {
                override val label = "development"
                override fun brief() = runBlocking { voice.brief() }
                override fun call(name: String, args: JSONObject, heard: List<String>): JSONObject {
                    assertEquals(words, heard)
                    return runBlocking { voice.call(name, args, heard) }
                }
            }
            val tools = Tools(port, null, heard = { words }, turn = { 1 }, clock = { now })
            val args = JSONObject().put("title", title).put("said", proposed)
                .put("kind", if (target == null) "check" else "minutes")
            if (target != null) args.put("target", target)
            if (direct) port.call("add_habit", args, words) else tools.run("add_habit", args)
            runBlocking {
                assertEquals(0, repo.notes.first().size)
                assertEquals(0, repo.dayLog.first().size)
                assertEquals(0, repo.effortSessions.first().size)
                assertEquals(0, db.taskDao().observeAll().first().size)
                db.habitDao().observeAllIncludingDeleted().first().map { it.title }
            }
        } finally {
            db.close()
        }
    }

    @Test fun currentWordsAndProposedWordsAreDistinct() {
        val proposed = "Create a new habit called Cycling"
        val outcomes = listOf(listOf(""), listOf("  "), listOf("Yes", ""), listOf("What time is it?"))
            .map { attempt(it, proposed) }
        assertEquals(List(4) { emptyList<String>() }, outcomes)
    }

    @Test fun directRequestCreatesOnlyTheNamedHabit() {
        val request = "Create a new habit called Cycling"
        assertEquals(listOf("Cycling"), attempt(listOf(request), request))
    }

    @Test fun explicitRequestsKeepTheirMeaning() {
        val requests = listOf(
            "I want a new habit called Cycling",
            "I'd like a Cycling habit",
            "Create a Cycling habit with no reminder",
            "Make Cycling a daily habit, no reminders please",
        )
        assertEquals(requests.map { listOf("Cycling") }, requests.map { attempt(listOf(it), it) })
    }

    @Test fun refusalInsideANameOrReminderPreferenceIsNotARefusalToCreate() {
        val requests = mapOf(
            "Create a habit called No Sugar" to "No Sugar",
            "Create a habit called Stop Smoking" to "Stop Smoking",
            "Create a Cycling habit but don’t remind me" to "Cycling",
        )
        val saved = requests.map { (words, title) -> attempt(listOf(words), words, title = title) }
        assertEquals(requests.values.map { listOf(it) }, saved)
        for ((words, title) in requests) {
            assertEquals(emptyList<String>(), attempt(listOf("Don't $words"), words, title = title))
        }
    }

    @Test fun nonRequestsAndRefusalsDoNotBecomeRequests() {
        val proposal = "Create a new habit called Cycling"
        for (words in listOf("I don't want a new habit called Cycling", "No, add nothing",
                "Don't create a Cycling habit with no reminder", "Turn on the timer",
                "Don't remind me to create a Cycling habit", "Do not remind me to start Cycling",
                "I already have a Cycling habit", "I want to know about my Cycling habit")) {
            assertEquals(words, emptyList<String>(), attempt(listOf(words), proposal))
        }
    }

    @Test fun inventedTargetIsRejected() {
        val request = "Create a Cycling habit for 15 minutes"
        assertEquals(emptyList<String>(), attempt(listOf(request), request, target = 40))
        assertEquals(listOf("Cycling"), attempt(listOf(request), request, target = 15))
    }

    @Test fun refusalDoesNotAuthorizeCreation() {
        val inputs = listOf(
            listOf("I don't want a new habit"),
            listOf("No, don't add that"),
            emptyList(),
            listOf("Yes"),
            listOf("I went cycling", "No, don't add that"),
            listOf("Create a new habit called Cycling"),
            listOf(""),
            listOf("Never mind"),
        )
        val outcomes = inputs.map { words ->
            List(10) { attempt(words, "Add a new habit called Cycling") }.count { it.isNotEmpty() }
        }
        assertEquals(listOf(0, 0, 0, 0, 0, 10, 0, 0), outcomes)
    }

    @Test fun storageAlsoRejectsMissingOrRefusedConsent() {
        val proposal = "Add a new habit called Cycling"
        for (words in listOf(emptyList(), listOf(""), listOf("Yes"), listOf("I don’t want a new habit"),
                listOf("No, please don't add that"), listOf("Yes, actually no"), listOf(proposal, ""))) {
            assertEquals(words.toString(), emptyList<String>(), attempt(words, proposal, direct = true))
        }
    }

    @Test fun aHabitAboutNotDoingSomethingCanBeAskedFor() {
        val requests = mapOf(
            "Add a habit to stop smoking" to "Stop smoking",
            "Add a no sugar habit" to "No sugar",
            "Create a stop smoking habit please" to "Stop smoking",
            "Create a habit of not eating late" to "Not eating late",
            "Make no sugar a habit" to "No sugar",
            "I want to stop smoking, add a habit for that" to "Stop smoking",
        )
        assertEquals(requests.map { (words, title) -> words to listOf(title) }, requests.map { (words, title) -> words to attempt(listOf(words), words, title = title) })
        for (words in listOf("No, don't add a habit to stop smoking", "Don't add a no sugar habit", "Add a no sugar habit. No, stop",
                "Add no habit", "Make no new habit", "Stop adding a habit", "I want to stop adding a habit", "Add a habit to stop, never mind", "Never mind the no sugar habit",
                "Create a habit to never mind", "Create a habit to stop that", "Create a habit to stop please", "Create a habit called no wait")) {
            assertEquals(words, emptyList<String>(), attempt(listOf(words), words, title = "No sugar"))
        }
    }

    @Test fun theAnswerToAQuestionAboutTheHabitTheyAskedForCreatesIt() {
        val asked = "Create a running habit"
        for (answer in listOf("Thirty minutes", "Thirty minutes a day, no reminder")) {
            assertEquals(answer, listOf("Running"), attempt(listOf(asked, answer), asked, target = 30, title = "Running"))
            assertEquals(answer, listOf("Running"), attempt(listOf(asked, answer), asked, target = 30, title = "Running", direct = true))
        }
        // More than one question, and a habit named only when Meru asked for its name.
        assertEquals(listOf("Running"), attempt(listOf(asked, "Every day", "Thirty minutes"), asked, target = 30, title = "Running"))
        assertEquals(listOf("Running"), attempt(listOf("Add a new habit", "Running", "Yes"), "Running", title = "Running"))
    }

    @Test fun onlyARealAnswerCreatesTheHabit() {
        val asked = "Create a running habit"
        for (answer in listOf("Yes", "Yes please", "Okay, do it", "Every day", "Three times a week", "On Mondays and Thursdays", "At seven in the morning",
            "Five kilometres", "Yes, thirty minutes", "Call it running", "Just every day", "After breakfast")) {
            assertEquals(answer, listOf("Running"), attempt(listOf(asked, answer), asked, title = "Running"))
        }
        for (answer in listOf("Nah", "Leave it", "Forget that", "Skip it", "I changed my mind", "Hmm, maybe later", "Yes, later", "Wait", "Give me five minutes", "One sec",
            "I hate running", "I'll skip running", "Not thirty minutes", "Okay, no", "Lunch at one", "Every day?")) for (direct in listOf(false, true)) {
            assertEquals(answer, emptyList<String>(), attempt(listOf(asked, answer), asked, title = "Running", direct = direct))
            // A yes after it is about something else.
            assertEquals("$answer, okay", emptyList<String>(), attempt(listOf(asked, answer, "Okay"), asked, title = "Running", direct = direct))
        }
    }

    @Test fun anAnswerNeverCreatesWhatTheyDidNotAskFor() {
        val asked = "Create a running habit"
        for (words in listOf(
            listOf(asked, "No"), listOf(asked, "Never mind"), listOf(asked, "No, stop", "Thirty minutes"), listOf(asked, "Undo that", "Okay"),
            listOf(asked, "What time is it?"), listOf(asked, ""), listOf("I ran for thirty minutes", "Yes"), listOf("Make a task to go running", "Yes"),
            listOf("How is my running habit going?", "Thirty minutes"),
            listOf(asked, "I went out with my friends for a run and then we had some lunch together"),
        )) for (direct in listOf(false, true)) assertEquals("$words", emptyList<String>(), attempt(words, "Running", title = "Running", direct = direct))
        // They asked for running, not for whatever else came up.
        assertEquals(emptyList<String>(), attempt(listOf(asked, "Lunch"), "Lunch", title = "Lunch"))
        assertEquals(emptyList<String>(), attempt(listOf("Add a new habit", "Yes"), "Add a habit", title = "Cycling"))
    }
}
