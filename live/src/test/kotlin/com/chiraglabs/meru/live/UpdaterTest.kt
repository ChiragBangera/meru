package com.chiraglabs.meru.live

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class UpdaterTest {
    private fun asset(name: String, url: String = "https://github.com/ChiragBangera/meru/releases/download/x/$name") =
        """{"name":"$name","browser_download_url":"$url","size":24000000}"""

    @Test fun versionsCompareAsNumbers() {
        assertTrue(Updater.newer("0.1.10", "0.1.9"))
        assertTrue(Updater.newer("0.2", "0.1.9"))
        assertFalse(Updater.newer("0.1.1", "0.1.1"))
        assertFalse(Updater.newer("0.1.1", "0.1.2"))
    }

    @Test fun picksTheNewestMeruLiveApkAndIgnoresEverythingElse() {
        val releases = JSONArray("""[
          {"html_url":"a","assets":[]},
          {"html_url":"b","assets":[${asset("MeruLive-0.1.1.apk")}]},
          {"html_url":"c","prerelease":true,"assets":[${asset("MeruLive-0.9.0.apk")}]},
          {"html_url":"d","assets":[${asset("MeruLive-0.1.3.apk", "https://evil.example/MeruLive-0.1.3.apk")}]},
          {"html_url":"e","assets":[${asset("MeruLive-0.1.2.apk")}, ${asset("notes.txt")}]}
        ]""")
        val r = Updater.pick(releases)!!
        assertEquals("0.1.2", r.version)
        assertEquals("e", r.page)
    }

    @Test fun noApkMeansNothingToUpdate() {
        assertNull(Updater.pick(JSONArray("""[{"html_url":"a","assets":[${asset("app-release.aab")}]}]""")))
    }

    @Test fun automaticChecksWaitTwelveHoursEvenInAFreshProcess() {
        val now = 1_800_000_000_000L
        assertTrue(Updater.dueForCheck(0L, now))
        assertFalse(Updater.dueForCheck(now - 60_000L, now))
        assertFalse(Updater.dueForCheck(now - 12 * 60 * 60 * 1000L + 1, now))
        assertTrue(Updater.dueForCheck(now - 12 * 60 * 60 * 1000L, now))
    }
}
