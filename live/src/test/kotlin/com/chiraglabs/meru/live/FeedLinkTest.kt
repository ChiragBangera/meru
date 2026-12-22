package com.chiraglabs.meru.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

/** What a pasted or tapped link is, and how little of it is ever shown. */
class FeedLinkTest {
    private fun link(text: String) = FeedLink.of(text) ?: error("refused: $text")

    @Test fun everyKindOfCalendarLinkIsRead() {
        for (text in listOf("https://riverside.example/season.ics", "http://riverside.example/season.ics", "webcal://riverside.example/season.ics", "webcals://riverside.example/season.ics",
            "WEBCAL://Riverside.example/season.ics", "riverside.example/season.ics", "  <https://www.riverside.example/season.ics>\n")) {
            assertEquals(text, "riverside.example", link(text).site)
            assertTrue(text, link(text).feed)
        }
    }

    @Test fun httpsIsTriedFirstAndPlainOnlyWhenTheLinkSaysSo() {
        assertEquals(listOf("https://a.example/x.ics"), link("https://a.example/x.ics").tries())
        assertEquals(listOf("https://a.example/x.ics"), link("webcals://a.example/x.ics").tries())
        assertEquals(listOf("https://a.example/x.ics"), link("a.example/x.ics").tries())
        assertEquals(listOf("https://a.example/x.ics", "http://a.example/x.ics"), link("http://a.example/x.ics").tries())
        assertEquals(listOf("https://a.example/x.ics", "http://a.example/x.ics"), link("webcal://a.example/x.ics").tries())
        assertEquals("never in the open", 1, link("http://a.example/cal/9f8b7c6d5e4f3a2b1c0d.ics").tries().size)
    }

    @Test fun whatIsNotAnAddressOutThereIsRefused() {
        for (text in listOf("", "hello", "Riverside Theatre", "ftp://a.example/x.ics", "file:///sdcard/x.ics", "content://a/x", "javascript:alert(1)", "intent://a.example#Intent;end",
            "https://sam:secret@a.example/x.ics", "webcal://sam@a.example/x.ics", "https://router/x.ics", "https://localhost/x.ics", "http://nas.local/x.ics", "https://box.home.arpa/x",
            "http://192.168.1.4/x.ics", "http://127.0.0.1/x.ics", "http://0x7f.1/x.ics", "http://2130706433/x.ics", "http://[::1]/x.ics", "https://8.8.8.8/x.ics", "https://a.example/one two")) assertNull(text, FeedLink.of(text))
    }

    @Test fun aSecretLooksPrivate() {
        for (text in listOf("https://calendar.google.com/calendar/ical/sam%40example.com/private-0a1b2c3d4e5f/basic.ics", "https://club.example/feed?token=abc", "https://club.example/feed.ics?key=77",
            "https://club.example/u/9f8b7c6d5e4f3a2b1c0d/cal.ics", "https://club.example/8c1f0a52-7a3e-4d7b-9f11-2a0c9be1d6aa.ics", "webcal://club.example/cal/aB3dE6gH9jK2mN5pQ8.ics")) {
            assertTrue(text, link(text).private)
            assertEquals(text, "${link(text).site}/ ••••", link(text).shown)
        }
        for (text in listOf("https://riverside.example/season.ics", "https://riverside.example/spring-season-for-the-whole-family-2027.ics", "https://a.example/InternationalChessChampionship.ics",
            "https://a.example/calendar.php?category=music&year=2027")) assertFalse(text, link(text).private)
        assertEquals("riverside.example/season.ics", link("webcal://www.riverside.example/season.ics").shown)
    }

    @Test fun itNeverPrintsItself() = assertEquals("FeedLink(club.example)", link("https://club.example/feed?token=abc").toString())

    @Test fun googleIsAskedWithItsOwnLink() {
        assertEquals("https://www.google.com/calendar/render?cid=webcal%3A%2F%2Fa.example%2Fx.ics%3Fa%3D1%26b%3D2", link("https://a.example/x.ics?a=1&b=2").google())
        assertEquals("https://a.example/x.ics", link("webcal://a.example/x.ics").address)
    }

    @Test fun aCalendarLinkInWhatWasTypedIsNoticed() {
        for (text in listOf("follow webcal://a.example/x", "add https://a.example/x.ics please", "a.example/x.ics", "HTTPS://A.EXAMPLE/X.ICS", "see (https://a.example/ical/77)", "webcal://sam:pw@a.example/x",
            "https://a.example/feed?format=ics", "https://a.example/calendar?token=9f8b7c6d5e4f3a2b1c0d")) assertTrue(text, FeedLink.mentioned(text))
        for (text in listOf("add milk", "read https://blog.example/post for me", "see the news on paper.example", "lunch at 1.30")) assertFalse(text, FeedLink.mentioned(text))
        assertEquals("a.example", FeedLink.inText("follow webcal://a.example/x please")!!.site)
        assertNull(FeedLink.inText("webcal://sam:pw@a.example/x"))
    }

    @Test fun aNameThatIsALinkBecomesItsSite() {
        assertEquals("council.example", FeedLink.safeName("https://council.example/feeds/9f8b7c6d5e4f3a2b1c0d.ics"))
        assertEquals("council.example", FeedLink.safeName("council.example/bins.ics"))
        assertEquals("council.example", FeedLink.safeName("webcal://council.example/x (imported)"))
        assertEquals(FeedLink.NO_NAME, FeedLink.safeName("webcal://sam:pw@council.example/x"))
        for (name in listOf("Moon phases", "Work / home", "Term 1/2", "A.B. Smith", "meru.example", "Családi naptár", "")) assertEquals(name, FeedLink.safeName(name))
    }

    @Test fun theHomeNetworkIsKnownInEverySpelling() {
        for (a in listOf("127.0.0.1", "10.0.0.3", "172.16.4.1", "192.168.1.1", "169.254.169.254", "100.64.0.1", "0.0.0.0", "224.0.0.1", "255.255.255.255", "198.18.0.1", "::1", "::", "fe80::1", "fd00::1", "ff02::1",
            "::ffff:10.0.0.1", "64:ff9b::c0a8:101", "2002:c0a8:0101::1")) assertTrue(a, FeedLink.local(InetAddress.getByName(a)))
        for (a in listOf("93.184.216.34", "8.8.8.8", "2606:2800:220:1:248:1893:25c8:1946", "64:ff9b::808:808", "172.32.0.1", "100.128.0.1")) assertFalse(a, FeedLink.local(InetAddress.getByName(a)))
        assertNotNull(FeedLink.of("https://riverside.example:8443/x.ics"))
    }
}
