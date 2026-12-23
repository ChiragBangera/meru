package com.chiraglabs.meru.live

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.security.MessageDigest
import java.util.Locale

/** Regression oracle for what Live is given (last changed when what was done got its day). Only use a fixed, synthetic brief. */
class VoiceBaselineTest {
    private fun fingerprint(text: String) = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray()).joinToString("") { "%02x".format(Locale.ROOT, it) }

    @Test fun fixedInputsKeepInstructionsToolsAndAliases() {
        val fake = FakeMeru(now = { Evals.NOW }, zone = Evals.ZONE, existingLunch = true)
        val host = object : MeruPort by fake {
            override fun brief() = "Synthetic day."
        }
        val outputs = mutableListOf<String>()
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            for (port in listOf(host, fake)) for (talk in listOf(false, true)) {
                outputs += Brain.instructions("English", Evals.NOW, Evals.ZONE, port, talkBack = talk)
            }
            outputs += Brain.tools().toString()
            outputs += Brain.tools(actions = fake.actions).toString()
            outputs += Brain.tools(report = false, actions = setOf("get_today", "find")).toString()
        } finally {
            Locale.setDefault(previous)
        }
        assertEquals(REFERENCE, outputs.map(::fingerprint))
        val original = JSONObject().put("do", "start").put("habit", "h3")
        val (timer, args) = Brain.resolve("timer", original)
        assertEquals("start_timer", timer)
        assertEquals("h3", args.getString("for"))
        assertFalse(args.has("do"))
        assertEquals("start", original.getString("do"))
        assertEquals("delete_habit", Brain.resolve("habit_state", JSONObject().put("do", "archive")).first)
        assertEquals("tick_step", Brain.resolve("tick", JSONObject().put("in", "h5")).first)
        assertEquals("tick_checklist_item", Brain.resolve("tick", JSONObject().put("in", "t3")).first)
        assertEquals("use timer (start)", Brain.forModel(JSONObject().put("say", "use start_timer")).getString("say"))
        assertFalse(Brain.tools(actions = setOf("add_events")).toString().contains("update_event"))
        assertEquals(true, Brain.tools().toString().contains("update_event"))
        assertEquals(true, Brain.days(Evals.NOW.withHour(23).withMinute(59)).contains("Wed 2026-12-16"))
    }

    private companion object {
        val REFERENCE = listOf(
            "d4a1f4541420499e50c71d2e3e58058a21ef97880dcf5b4d5aa1f84abb4b55fc",
            "73f88547b2856bce967b7912862b5682368438106286c1855c4bceab7f4b2924",
            "79423e8c4e6d4d3c9837c4c003768a1210b5c9ec65ff014061f7ca66e45a67f0",
            "31872ee35249514668ddd18f7ec7c0123cdf5580a7798dbdc39b1dd5e417c027",
            "4cbdbaa75e5d91f33e4b2e6a35843806e8d76bbf888685a0df9cd458adc54d00",
            "c72ad83dd4cae18ad4fc813daa603e9d47568d1e0745406e997eafa666d5289f",
            "3ab1b1dccac984786df93620f9de7468bdcee44ea4957910bf6b0ba5cc7f764a",
        )
    }
}
