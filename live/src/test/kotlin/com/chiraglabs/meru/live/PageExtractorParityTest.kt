package com.chiraglabs.meru.live

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class PageExtractorParityTest {
    @Test fun sameRequestSameGroundedRows() {
        val attempts = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        val answer = """{"candidates":[{"content":{"parts":[{"text":"2027-02-01 | Sprint | no time"}]}}]}"""
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            check(request.header("x-goog-api-key") == "fixture")
            check(request.url.encodedPath.endsWith("gemini-3.5-flash-lite:generateContent"))
            attempts += Buffer().apply { request.body!!.writeTo(this) }.readUtf8()
            val code = listOf(500, 503, 200)[attempts.lastIndex]
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code)
                .message("fixture").body(answer.toResponseBody()).build()
        }.build()
        val extractor = GeminiPageExtractor("fixture", http, { Evals.NOW.toLocalDate() }, { delays += it })
        assertEquals("2027-02-01 | Sprint | no time", extractor.extract("race", "Schedule", "Sprint on 1 February 2027"))
        assertEquals(3, attempts.size)
        assertEquals(listOf(1000L, 2000L), delays)
        val request = JSONObject(attempts.distinct().single())
        assertEquals(900, request.getJSONObject("generationConfig").getInt("maxOutputTokens"))
        assertEquals(0, request.getJSONObject("generationConfig").getInt("temperature"))
        val text = request.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text")
        assertTrue(text.contains("Tuesday 15 December 2026"))
        assertTrue(text.endsWith("SOURCE: Schedule\nSprint on 1 February 2027"))
    }

    @Test fun neverMakesAFourthRequestAndDoesNotRetryPermissionDenials() {
        for (code in listOf(500, 503, 403)) {
            var attempts = 0
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                attempts++
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(code).message("unavailable").body("{}".toResponseBody()).build()
            }.build()
            val extractor = GeminiPageExtractor("fixture", http, pause = {})
            assertNull(extractor.extract("race", "Schedule", "page"))
            assertEquals(if (code == 403) 1 else 3, attempts)
        }
    }

    @Test fun ungroundedDatesAndUnreadablePagesStayOutOfResults() {
        var calls = 0
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val html = if (chain.request().url.encodedPath == "/empty") "" else
                "<p>Sprint on 1 February 2027</p>" + "race ".repeat(17_000)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("fixture").body(html.toResponseBody()).build()
        }.build()
        val web = WebSearch("", http, PageExtractor { _, _, page ->
            calls++
            assertEquals(80_000, page.length)
            "2027-02-01 | Sprint | no time\n2027-05-09 | Invented | 09:45 | UTC"
        })
        assertTrue(web.readPage("https://fixture.invalid/empty", "race").has("error"))
        val answer = web.readPage("https://fixture.invalid/series", "race").getString("answer")
        // Rejected names remain in the explanation. They must never become selectable events.
        assertEquals(listOf("2027-02-01 | Sprint | no time"), answer.lines().filterNot { it.startsWith("MISSING:") })
        assertTrue(answer, answer.lines().last().endsWith("Invented (date not in source)"))
        val lists = FoundLists({ Evals.NOW }, Any())
        val id = lists.keepList("race", answer).getString("list")
        assertEquals(listOf("Sprint"), lists.lists.getValue(id).rows.map { it.title })
        assertEquals(1, calls)
    }
}
