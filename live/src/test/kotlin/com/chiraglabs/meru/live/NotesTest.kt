package com.chiraglabs.meru.live

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesTest {
    @Test fun whatIsNewIsAddedAndWhatIsThereIsNotDoubled() {
        assertEquals("Room 120\nRoom 12", Notes.added("Room 120", "Room 12"))
        assertEquals("Gate 1\nGate 14", Notes.added("Gate 1", "Gate 14"))
        assertEquals("Bring change.", Notes.added("Bring change.", "bring change"))
        assertEquals("Bring change. And tape.", Notes.added("Bring change.", "Bring change. And tape."))
        assertEquals("New", Notes.added("", "New")); assertEquals("Old", Notes.added("Old", " "))
    }

    @Test fun aLongListedNameBecomesAShortOneAndANote() {
        val name = "The yearly meeting of everybody who has ever helped with the garden behind the old station building"
        val a = VoiceEvents.taskArgs(JSONObject().put("title", name).put("date", "2026-12-30").put("place", "Hall 2"), JSONObject())
        assertTrue(a.getString("title"), a.getString("title").length <= Notes.NAME_MAX && name.startsWith(a.getString("title").removeSuffix("…")))
        assertEquals("$name, At Hall 2", a.getString("notes"))
        assertEquals("Fair", VoiceEvents.taskArgs(JSONObject().put("title", "Fair").put("date", "2026-12-30"), JSONObject()).getString("title"))
    }
}
