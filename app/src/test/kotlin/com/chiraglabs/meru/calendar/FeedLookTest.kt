package com.chiraglabs.meru.calendar

import com.chiraglabs.meru.live.FeedLink
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.net.InetAddress
import java.time.ZoneId

/** Opening a calendar link once, against a small server on this computer. Its certificate-free half stands in for plain sites. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class FeedLookTest {
    private val server = MockWebServer()
    private val asked = java.util.Collections.synchronizedList(ArrayList<RecordedRequest>())
    private val pages = HashMap<String, MockResponse>()
    private val looked = ArrayList<String>()
    private val home = InetAddress.getByName("10.0.0.7")
    private fun look(most: Long = 5_000_000) = FeedLook(
        lookup = { looked += it; listOf(if (it.startsWith("home")) home else InetAddress.getLoopbackAddress()) }, refused = { it == home }, most = most, patience = 300,
        zone = { ZoneId.of("Asia/Kolkata") }, clock = { 1_798_000_000_000 },
    )
    private val calendar = "BEGIN:VCALENDAR\nX-WR-CALNAME:Tides\nBEGIN:VEVENT\nSUMMARY:High tide\nDTSTART:20270110T140000Z\nEND:VEVENT\nEND:VCALENDAR"

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse { asked += request; return pages[request.path] ?: MockResponse().setResponseCode(404) }
        }
        server.start()
    }
    @After fun stop() = server.shutdown()

    private fun open(path: String, look: FeedLook = look(), scheme: String = "webcal", host: String = "tides.example") =
        runBlocking { look.open(FeedLink.of("$scheme://$host:${server.port}$path")!!) }
    private fun to(path: String, host: String = "tides.example") = MockResponse().setResponseCode(302).setHeader("Location", if (path.startsWith("http")) path else "http://$host:${server.port}$path")

    @Test fun aCalendar() {
        pages["/x.ics"] = MockResponse().setBody(calendar)
        val r = open("/x.ics") as Looked.Inside
        assertEquals("Tides", r.feed.name)
        assertEquals("tides.example", r.site)
        assertEquals("once", 1, asked.size)
    }

    @Test fun aPageAnErrorAndSilence() {
        pages["/page"] = MockResponse().setBody("<html><body>What's on</body></html>").setHeader("Content-Type", "text/html")
        pages["/login.ics"] = MockResponse().setResponseCode(401)
        pages["/cut.ics"] = MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_AFTER_REQUEST)
        pages["/blank.ics"] = MockResponse()
        assertEquals(Looked.WebPage, open("/page"))
        assertEquals(Looked.Failed, open("/login.ics"))
        assertEquals(Looked.Failed, open("/cut.ics"))
        assertEquals(Looked.Failed, open("/blank.ics"))
        assertEquals(Looked.Failed, open("/missing.ics"))
    }

    @Test fun tooBig() {
        pages["/big.ics"] = MockResponse().setBody(calendar + "\n".repeat(9_000))
        pages["/big"] = MockResponse().setBody("<html>" + "x".repeat(9_000))
        assertEquals(Looked.TooBig("tides.example"), open("/big.ics", look(most = 8_000)))
        assertEquals(Looked.WebPage, open("/big", look(most = 8_000)))
    }

    @Test fun aRedirectNamesTheSiteThatAnswered() {
        pages["/x.ics"] = to("/y.ics", "host.example")
        pages["/y.ics"] = MockResponse().setBody(calendar)
        assertEquals("host.example", (open("/x.ics") as Looked.Inside).site)
    }

    @Test fun fiveRedirectsAndNoMore() {
        for (i in 1..6) pages["/$i.ics"] = to("/${i + 1}.ics")
        pages["/7.ics"] = MockResponse().setBody(calendar)
        assertTrue(open("/2.ics") is Looked.Inside)
        assertEquals(Looked.Failed, open("/1.ics"))
    }

    @Test fun nothingIsSentIntoTheHomeNetwork() {
        assertEquals(Looked.Failed, open("/x.ics", host = "home.example"))
        assertTrue(asked.isEmpty())
        for ((i, bad) in listOf("http://home.example:${server.port}/a", "http://127.0.0.1:${server.port}/a", "http://router/a", "file:///etc/hosts", "http://sam:pw@tides.example:${server.port}/a").withIndex()) {
            pages["/r$i.ics"] = to(bad)
            asked.clear()
            assertEquals(bad, Looked.Failed, open("/r$i.ics"))
            assertEquals(bad, listOf("/r$i.ics"), asked.map { it.path })
        }
    }

    @Test fun nothingSaysWhoIsAsking() {
        pages["/x.ics"] = MockResponse().setHeader("Set-Cookie", "id=1").setBody(calendar)
        val look = look()
        open("/x.ics", look); open("/x.ics", look)
        for (r in asked) {
            assertNull(r.getHeader("Cookie")); assertNull(r.getHeader("Accept-Language")); assertNull(r.getHeader("Referer"))
            assertEquals("Mozilla/5.0 (compatible; Meru)", r.getHeader("User-Agent"))
        }
    }

    @Test fun plainOnlyWhenTheLinkSaysSoAndItIsNoSecret() {
        pages["/x.ics"] = MockResponse().setBody(calendar)
        pages["/x.ics?token=abc"] = MockResponse().setBody(calendar)
        assertEquals(Looked.Failed, open("/x.ics", scheme = "https"))
        assertEquals(Looked.Failed, open("/x.ics?token=abc", scheme = "http"))
        assertTrue(asked.isEmpty())
        assertTrue(open("/x.ics", scheme = "http") is Looked.Inside)
    }

    @Test fun nothingIsLogged() {
        ShadowLog.clear()
        pages["/x.ics"] = MockResponse().setBody(calendar)
        open("/x.ics"); open("/missing.ics")
        assertFalse(ShadowLog.getLogs().any { "tides" in it.msg.orEmpty() || "x.ics" in it.msg.orEmpty() })
    }
}
