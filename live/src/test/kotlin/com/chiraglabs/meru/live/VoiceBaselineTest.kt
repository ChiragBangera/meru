package com.chiraglabs.meru.live

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.security.MessageDigest
import java.util.Locale

/** Regression oracle for the 0.9.0 payload. Only use a fixed, synthetic brief. */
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
            outputs += Brain.tools(real = true, actions = fake.actions).toString()
            outputs += Brain.tools(real = true, report = false, actions = setOf("get_today", "find")).toString()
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
        assertFalse(Brain.tools(real = true).toString().contains("update_event"))
        assertEquals(true, Brain.tools().toString().contains("update_event"))
        assertEquals(true, Brain.days(Evals.NOW.withHour(23).withMinute(59)).contains("Wed 2026-12-16"))
    }

    private companion object {
        val REFERENCE = listOf(
            "884dbf3bc901df616c4f41bd677dfc558086a102c833899ec9e6bb53e6f7dad5",
            "a549fd8d5cd30e4dbbe94ff14aa5d00cb0abba0b3ea6c2bb8c82d78bded8f726",
            "e685efac8c98977e13d3567423d9aaccf2d87fddb23f336cab1646f178ac1e2a",
            "bb50144fbefdbd48f64999d76726a6cd8316a0517a0adf5e27c9a1e03c9fdae7",
            "5acdb6392a6d2c8c5d2bf0bacd2dff644fb39ff3ab9ac9813ada8312b5c4c20e",
            "00309ed20ada2b139a90c4d988cdf0f7075fd9aed46f31bb060ee62e9b5eb5ad",
            "10754522bcddc2bc79a7c634ab63993573f47a10cbb7ac574b52d0a201a8ce16",
        )
    }
}
