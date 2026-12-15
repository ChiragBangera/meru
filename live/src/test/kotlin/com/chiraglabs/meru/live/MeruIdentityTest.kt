package com.chiraglabs.meru.live

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MeruIdentityTest {
    private val play = "362CDBE1C36FA48755141976789CA0FCD3E451C640FC2604818B61C20B19E706"

    @Test fun onlyMeruItselfIsTalkedTo() {
        assertTrue("Meru from Play", RealMeru.isMeru("com.chiraglabs.sadhana", listOf(play), sameKeyAsUs = false))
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
