package com.chiraglabs.meru.live

import android.content.Intent
import androidx.core.graphics.ColorUtils
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the card carries, and where its buttons lead. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class EventCardTest {
    private val full = EventCard(EventCard.Kind.ASK, "YOUR TURN", "Which one?",
        listOf(EventCard.Line("2–2:45 pm", old = true), EventCard.Line("Work", color = -123), EventCard.Line("Task", task = true, strong = true)),
        listOf(EventCard.Choice("a1", "Design review", "Today", color = 0), EventCard.Choice("a2", "Task", "", task = true)),
        listOf(EventCard.Button("Turn on", EventCard.Act.TURN_ON, "a3", main = true)), undo = true, notice = "Event changed")

    @Test fun aCardComesBackAsItWasSent() {
        val sent = JSONObject(JSONObject().put(EventCard.KEY, full.json()).toString())
        assertEquals(full, EventCard.of(sent))
    }

    @Test fun aNewerMerusUnknownCardIsLeftOut() {
        assertNull(EventCard.of(JSONObject().put("ok", true)))
        assertNull(EventCard.of(JSONObject().put(EventCard.KEY, full.json().put("kind", "LATER"))))
        val odd = full.json().apply { getJSONArray("buttons").getJSONObject(0).put("act", "LATER") }
        assertTrue("only the button is missing", EventCard.of(JSONObject().put(EventCard.KEY, odd))!!.buttons.isEmpty())
    }

    private fun button(act: EventCard.Act, value: String = "") = EventCard.Button("x", act, value)

    @Test fun buttonsOpenTheRightThing() {
        val e = eventIntent(button(EventCard.Act.OPEN_EVENT, "42 1000 2000"), "meru")!!
        assertEquals("content://com.android.calendar/events/42", e.data.toString())
        assertEquals(1000L, e.getLongExtra("beginTime", 0))
        assertEquals(2000L, e.getLongExtra("endTime", 0))
        assertEquals("content://com.android.calendar/time/1000", eventIntent(button(EventCard.Act.OPEN_CALENDAR, "1000"), "meru")!!.data.toString())
        assertEquals("package:com.example.meru", eventIntent(button(EventCard.Act.ANDROID_SETTINGS), "com.example.meru")!!.data.toString())
        for (b in listOf(button(EventCard.Act.OPEN_EVENT, "42"), button(EventCard.Act.OPEN_CALENDAR), button(EventCard.Act.CHOOSE_CALENDARS), button(EventCard.Act.TURN_ON, "a1"),
            // Meru has to know first that a calendar may arrive.
            button(EventCard.Act.OPEN_SITE, "https://council.example/x"), button(EventCard.Act.LOOK_INSIDE, "https://council.example/x.ics"), button(EventCard.Act.SEE_DATES)))
            assertNull(b.toString(), eventIntent(b, "meru"))
    }

    @Test fun theSeparateAppOpensTheRightPlaceInMeru() {
        val open = Intent(Intent.ACTION_MAIN).setPackage("com.example.meru")
        fun extras(act: EventCard.Act) = Intent(open).placed(button(act, "a1")).let { i -> i.extras?.keySet().orEmpty().associateWith { i.getStringExtra(it) } }
        assertEquals("the switch for voice, for the person to tap", mapOf(MeruPlace.TAB to "settings/voice"), extras(EventCard.Act.TURN_ON))
        assertEquals(mapOf(MeruPlace.TAB to "calendar", MeruPlace.ITEM to MeruPlace.CHOOSE), extras(EventCard.Act.CHOOSE_CALENDARS))
        assertTrue(extras(EventCard.Act.SEE_DATES).isEmpty())
        assertEquals("the same app, opened the same way", open.action to open.`package`, open.placed(button(EventCard.Act.TURN_ON)).let { it.action to it.`package` })
    }

    @Test fun everyCalendarColourCanBeSeenOnTheCard() {
        for (c in listOf(0x000000, 0x1A1814, 0x0B1E5B, 0x7A1F1F, 0xFFFFFF, 0x33B679, -13408564)) {
            assertTrue(Integer.toHexString(c), ColorUtils.calculateContrast(seen(c), 0xFF1A1814.toInt()) >= 3.0)
        }
        assertEquals("a colour that can be seen stays itself", 0xFF33B679.toInt(), seen(0x33B679))
        assertFalse(seen(0x000000) == 0xFF000000.toInt())
    }
}
