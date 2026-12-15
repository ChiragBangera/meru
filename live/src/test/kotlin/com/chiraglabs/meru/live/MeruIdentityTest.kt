package com.chiraglabs.meru.live

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MeruIdentityTest {
    private val play = "362CDBE1C36FA48755141976789CA0FCD3E451C640FC2604818B61C20B19E706"

    @Test fun onlyMeruItselfIsTalkedTo() {
        assertTrue("Meru from Play", RealMeru.isMeru("com.chiraglabs.sadhana", listOf(play), sameKeyAsUs = false))
        // Android 13+: Play's Meru is signed with a rotated key; its history starts at Google's original.
        val rotated = listOf(play, "1b117ce89d6e284c62ce3a66dc7dc6207c77e9b7512394f38597883f4d653c0c",
            "f633e51a3fdb0c7d497f0ec40e8b2420a7a0983b102a9af6502565f405023a85")
        assertTrue("Meru from Play, rotated key", RealMeru.isMeru("com.chiraglabs.sadhana", rotated, sameKeyAsUs = false))
        assertFalse("only the newest key, no history", RealMeru.isMeru("com.chiraglabs.sadhana", rotated.drop(1), sameKeyAsUs = false))
        assertTrue("a dev pair", RealMeru.isMeru("com.chiraglabs.sadhana.dev", listOf("aa"), sameKeyAsUs = true))
        assertFalse("Meru's name, another key", RealMeru.isMeru("com.chiraglabs.sadhana", listOf("aa"), sameKeyAsUs = false))
        assertFalse("another app with Play Meru's key listed", RealMeru.isMeru("com.example.fake", listOf(play), sameKeyAsUs = true))
    }

    @Test fun howItWentIsReadNotWritten() {
        assertFalse("get_stats" in Brain.WRITES)
        val week = Tools(FakeMeru(), null).run("get_stats", JSONObject().put("span", "week"))
        assertTrue(week.toString(), week.getString("span") == "Last 7 days" && week.getJSONArray("habits").length() > 0)
        assertTrue(Tools(FakeMeru(), null).run("get_stats", JSONObject().put("habit", "h999")).has("error"))
    }
}
