package com.chiraglabs.meru.live

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.security.MessageDigest
import java.util.Locale

/** Regression oracle for what Live is given (last changed when a task got a length). Only use a fixed, synthetic brief. */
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
            "bd4017011ef1995556268021c87de2442da16204ffddb7a1024ffb31b5fd5b7c",
            "1e8f8b5ed6d056e5ff358c459965def55393e7a784160ab56e7a2af34833aff7",
            "5dfdedbafd5fb02a425f8661348b95745b955db44ad08ac1397dcd2c5a1e721f",
            "f66113a3c52507324eaac65297dfcecfd0745ea69e895c5ce317b4facd83e5a4",
            "eb1834f62cb02fef0c6a3b03c1189a2c215a55a9501a2db570f25d8ed256327a",
            "45cd453724e6430ef91fc7ae5ce1f0b315b58f295404ea85f1496ac967284033",
            "357e7adadff0e9d722862119cda362ca07692a3a2c183833053d68d8965850d1",
        )
    }
}
