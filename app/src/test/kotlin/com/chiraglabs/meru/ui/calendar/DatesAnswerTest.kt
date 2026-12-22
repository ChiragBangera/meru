package com.chiraglabs.meru.ui.calendar

import android.app.Application
import com.chiraglabs.meru.live.BookDraft
import com.chiraglabs.meru.live.BookPlace
import com.chiraglabs.meru.live.DateRow
import com.chiraglabs.meru.live.Dates
import com.chiraglabs.meru.live.DatesDesk
import com.chiraglabs.meru.live.EventCard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Add on the dates sheet: through voice while it's on, else by Meru itself, and never through both. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DatesAnswerTest {
    private val family = BookPlace("k", "Family", "sam@example.com", 0)
    private val asked = ArrayList<String>()
    private var reply = JSONObject().put("ok", true).put(EventCard.KEY, EventCard(EventCard.Kind.DONE, "DONE", "1 date is in Family", undo = true).json())
    private val desk = DatesDesk().apply { act = { name, args -> asked += "$name ${args.optString("id")}".trim(); if (name == "answer_event") putAway(); reply } }
    private var spoken: Boolean? = null
    private val answer = DatesAnswer(desk, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined) { spoken.also { if (it == true) desk.putAway() } }

    private fun found(open: Boolean = true) = Dates("school.example", listOf(family), family, 10, listOf(DateRow(BookDraft("Term starts", 0, 1, true, "", -1), "Mon 4 January")), open)
    private fun put() { desk.show(found()) }

    @Test fun withoutVoiceMeruAddsThemAndSaysSo() {
        put(); answer.add()
        assertEquals(listOf("answer_event dates"), asked)
        assertEquals("1 date is in Family", answer.now.value.card!!.line)
        assertFalse(answer.now.value.busy)
    }

    @Test fun whileVoiceIsOnItsOwnCardAnswers() {
        spoken = true; put(); answer.add()
        assertTrue(asked.isEmpty())
        assertNull(answer.now.value.card)
        assertFalse(answer.now.value.busy)
    }

    @Test fun undoTakesItBackOnce() {
        put(); answer.add()
        reply = JSONObject().put("ok", true).put("say", "Undone. Term starts is out of Family.")
        answer.undo()
        assertEquals("undo", asked.last())
        assertFalse(answer.now.value.card!!.undo)
        answer.close()
        assertNull(answer.now.value.card)
    }

    @Test fun aFailureIsNeverShownAsDone() {
        reply = JSONObject().put("error", "no")
        put(); answer.add()
        assertEquals(EventCard.Kind.FAIL, answer.now.value.card!!.kind)
    }

    @Test fun puttingItAsideNeedsAnotherLookBeforeAYes() {
        put(); desk.seen(); assertTrue(desk.now.value!!.seen)
        desk.hide()
        assertFalse(desk.now.value!!.open); assertFalse(desk.now.value!!.seen)
    }
}
