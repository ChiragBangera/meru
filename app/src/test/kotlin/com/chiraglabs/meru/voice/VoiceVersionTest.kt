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
}
