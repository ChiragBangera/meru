package com.chiraglabs.meru.voice

import com.chiraglabs.meru.live.RealMeru
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VoiceVersionTest {
    @Test fun publishedStandaloneCanStillConnectWithAnEmptyVersionRequest() {
        val reply = VoiceContract.versionReply(JSONObject())
        assertEquals(1, reply.getInt("version"))
        assertFalse(reply.getJSONArray("actions").toString().contains(VoiceContract.LOG_DAY))
    }

    @Test fun currentStandaloneNegotiatesTheNewLogActions() {
        val reply = VoiceContract.versionReply(JSONObject().put("version", RealMeru.CONTRACT_VERSION))
        assertEquals(2, reply.getInt("version"))
        assertTrue(reply.getJSONArray("actions").toString().contains(VoiceContract.LOG_DAY))
    }

    @Test fun theEventActionsAreAnnouncedToNewBuildsOnly() {
        val events = listOf(VoiceContract.FIND_EVENTS, VoiceContract.ADD_EVENTS, VoiceContract.UPDATE_EVENT, VoiceContract.ANSWER_EVENT, VoiceContract.FOLLOW_CALENDAR)
        fun offered(version: Int) = VoiceContract.versionReply(JSONObject().put("version", version)).getJSONArray("actions").toString()
        for (e in events) { assertTrue(e, offered(2).contains(e)); assertFalse(e, offered(1).contains(e)) }
    }
}
