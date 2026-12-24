package com.chiraglabs.meru.live

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.security.MessageDigest
import java.util.Locale

/** Regression oracle for what Live is given (last changed when a lookup could be acted on). Only use a fixed, synthetic brief. */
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
            "ff608d577ba33ce1a2199fe389ba0d7f84782b9574c22bb597c07f14d464e1a0",
            "b2abbda45693a94400496ab3045dffa7cb64743b2c8b62c61d1d1c38457da421",
            "1cfa580588b35a2317a55f52e2e6edfe357ff7ef4ca2955a1e0381f6c96ee830",
            "8ea99c6af2b2da84646fdeaa59b7eaf2e336681cb8eb3ebaadfadab7172921b1",
            "330b398c1772859da9c6188401e80864302a271fa351b2353e740e4e9eda0bfc",
            "ded38ccfd120e7c0f3e3a39309010bd609e17cd0749b8d4c75448703446be351",
            "e3287d386da4f418a6c4f795791e6cf5f832cbfc537862a01da92510bd6f8a35",
        )
    }
}
