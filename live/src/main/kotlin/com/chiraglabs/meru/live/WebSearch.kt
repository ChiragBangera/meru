package com.chiraglabs.meru.live

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * The voice's lookups, run by the app (Live's own Google Search isn't free).
 *
 * Every lookup carries a `need`: what a useful answer must contain (for example a date,
 * a start time and its time zone). Pages are read once by a cheap
 * free-tier text model that returns only that, and says MISSING when the source
 * doesn't have it, so the voice never sees a whole page and never guesses.
 *
 * Search: Tavily (the user's own free key) when set, else Wikipedia (no key).
 */
class WebSearch internal constructor(
    private val tavilyKey: String,
    private val http: OkHttpClient,
    private val extractor: PageExtractor,
) : Web {
    constructor(key: String, tavilyKey: String) : this(key, tavilyKey, OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build())

    private constructor(key: String, tavilyKey: String, http: OkHttpClient) :
        this(tavilyKey, http, GeminiPageExtractor(key, http))

    override val finds get() = tavilyKey.isNotBlank()

    override fun search(query: String, need: String): JSONObject =
        if (tavilyKey.isBlank()) wikipedia(query, need) else {
            var why = "failed"
            tavily(query, need) { why = it } ?: if (Thread.currentThread().isInterrupted) JSONObject().put("error", "stopped") else wikipedia(query, need).put("search_down", why)
        }

    /** One page, usually one of the sources a search returned. */
    override fun readPage(url: String, need: String): JSONObject {
        val t0 = System.currentTimeMillis()
        val html = runCatching { get(url, browserLike = true) }.getOrNull()
            ?: return JSONObject().put("error", "couldn't open $url")
        val text = htmlToText(html)
        TestLog.d("read_page $url: ${text.length} chars in ${System.currentTimeMillis() - t0} ms")
        if (text.length < 200) return JSONObject().put("error", "the page had no readable text (it may need a browser)")
        val answer = extractor.extract(need, url, text.take(80_000))?.let { grounded(it, text) }
            ?: return JSONObject().put("error", "couldn't read the page's facts")
        return JSONObject().put("via", url).put("answer", answer).put("calendars", JSONArray(FeedLink.onPage(html, url).map { it.address }))
    }

    private fun tavily(query: String, need: String, down: (String) -> Unit): JSONObject? {
        val t0 = System.currentTimeMillis()
        val body = JSONObject()
            .put("query", query)
            .put("search_depth", "basic")
            .put("max_results", 5)
            .put("include_raw_content", true)
        val req = Request.Builder()
            .url("https://api.tavily.com/search")
            .header("Authorization", "Bearer $tavilyKey")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return runCatching {
            http.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) {
                    TestLog.d("tavily: HTTP ${r.code} ${text.take(160)}")
                    // 432 and 433 are Tavily's own: the plan's searches, or the spending limit, are used up.
                    down(when (r.code) { 429, 432, 433 -> "allowance"; 401, 403 -> "key"; else -> "failed" })
                    return@use null
                }
                val results = JSONObject(text).optJSONArray("results") ?: JSONArray()
                val sb = StringBuilder()
                val sources = JSONArray()
                for (i in 0 until results.length()) {
                    val x = results.optJSONObject(i) ?: continue
                    sources.put(JSONObject().put("title", x.optString("title").take(90)).put("url", x.optString("url")))
                    val content = x.optString("raw_content").ifBlank { x.optString("content") }
                    sb.append("### ").append(sources.length()).append(". ").append(x.optString("title")).append(" (").append(x.optString("url")).append(")\n")
                        .append(content.take(16_000)).append("\n\n")
                }
                TestLog.d("tavily: ${results.length()} results, ${sb.length} chars in ${System.currentTimeMillis() - t0} ms: $sources")
                if (sb.isEmpty()) { down("nothing"); return@use null }
                val answer = extractor.extract(need, "web results for '$query'", sb.toString().take(80_000))?.let { grounded(numbered(it, sources), sb.toString()) } ?: run { down("unread"); return@use null }
                JSONObject().put("via", "web search (Tavily)").put("answer", answer).put("sources", sources)
            }
        }.getOrElse {
            TestLog.d("tavily failed: ${it.message}")
            null
        }
    }

    private fun wikipedia(query: String, need: String): JSONObject {
        val t0 = System.currentTimeMillis()
        return runCatching {
            val find = "https://en.wikipedia.org/w/api.php".toHttpUrl().newBuilder()
                .addQueryParameter("action", "query").addQueryParameter("list", "search")
                .addQueryParameter("srsearch", query).addQueryParameter("srlimit", "6")
                .addQueryParameter("format", "json").build()
            val hits = get(find.toString())?.let { JSONObject(it) }?.optJSONObject("query")?.optJSONArray("search")
            val titles = (0 until (hits?.length() ?: 0)).mapNotNull { hits?.optJSONObject(it)?.optString("title") }
            if (titles.isEmpty()) return JSONObject().put("error", "nothing found for '$query'")
            // Wikipedia ranks "2026 ... Championship" above "2027 ..." for a 2027 question: a title with the
            // query's years and words wins; Wikipedia's own order breaks ties.
            val numbers = Regex("\\d{3,4}").findAll(query).map { it.value }.toList()
            val words = query.lowercase().split(Regex("\\W+")).filter { it.length > 2 }
            val title = titles.withIndex().maxBy { (i, t) ->
                val lt = t.lowercase()
                val otherYears = Regex("\\d{4}").findAll(t).map { it.value }.count { it !in numbers }
                numbers.count { lt.contains(it) } * 100 - otherYears * 50 + words.count { lt.contains(it) } * 3 - i
            }.value
            TestLog.d("wikipedia hits $titles -> '$title'")
            val page = "https://en.wikipedia.org/api/rest_v1/page/html/" + java.net.URLEncoder.encode(title.replace(' ', '_'), "UTF-8").replace("+", "%20")
            val html = get(page) ?: return JSONObject().put("error", "couldn't read '$title'")
            val text = htmlToText(html)
            TestLog.d("search via wikipedia: '$title' ${text.length} chars in ${System.currentTimeMillis() - t0} ms")
            val answer = extractor.extract(need, "Wikipedia: $title", text.take(60_000))?.let { grounded(it, text) }
                ?: return JSONObject().put("error", "couldn't read the facts from '$title'")
            JSONObject().put("via", "Wikipedia").put("page", title).put("answer", answer)
        }.getOrElse { JSONObject().put("error", "search failed: ${it.message}") }
    }
    /** "from 2" becomes that result's address: a number can't lead anywhere else. */
    private fun numbered(answer: String, sources: JSONArray): String = FROM.replace(answer) { m ->
        sources.optJSONObject(m.groupValues[1].toInt() - 1)?.optString("url")?.takeIf { it.isNotBlank() }?.let { "| link $it" }.orEmpty()
    }

    /** Drops dated lines whose date or time isn't written in what was read. */
    private fun grounded(answer: String, source: String): String {
        val g = Grounding.check(answer, source)
        if (g.dropped.isNotEmpty()) TestLog.d("grounding: dropped ${g.dropped.size}: ${g.dropped.joinToString("; ").take(300)}")
        return g.answer
    }

    private fun get(url: String, browserLike: Boolean = false): String? =
        http.newCall(
            Request.Builder().url(url)
                .header("User-Agent", if (browserLike) "Mozilla/5.0 (Linux; Android 14) MeruLive/0.1" else "MeruLive/0.1")
                .build(),
        ).execute().use { if (it.isSuccessful) it.body?.string() else null }

    /** Keeps tables readable ("cell | cell" per row), drops footnotes and markup. */
    private fun htmlToText(html: String): String = html
        .replace(Regex("(?s)<(style|script|noscript|svg)[^>]*>.*?</\\1>"), "")
        .replace(Regex("\\s(data-mw|data-parsoid)='[^']*'"), "")
        .replace(Regex("\\s(data-mw|data-parsoid)=\"[^\"]*\""), "")
        .replace(Regex("(?s)<sup[^>]*class=\"[^\"]*reference[^\"]*\"[^>]*>.*?</sup>"), "")
        .replace(Regex("(?i)</t[dh]>"), " | ")
        .replace(Regex("(?i)</tr>|<br\\s*/?>|</p>|</li>|</h[1-6]>|</div>"), "\n")
        .replace(Regex("<[^>]+>"), " ")
        .replace(Regex("&#(\\d+);")) { m -> m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: "" }
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
        .replace(Regex("[ \\t]+"), " ")
        .replace(Regex("\\n\\s*\\n+"), "\n")
        .trim()

    private companion object { val FROM = Regex("""\|\s*from (\d{1,2})\b""") }
}
