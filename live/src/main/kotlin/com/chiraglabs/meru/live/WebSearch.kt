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
class WebSearch(private val key: String, private val tavilyKey: String) : Web {
    private companion object { const val BUSY = "\u0000busy" }
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val extractModel = "gemini-3.5-flash-lite"

    override fun search(query: String, need: String): JSONObject =
        if (tavilyKey.isNotBlank()) tavily(query, need) ?: wikipedia(query, need) else wikipedia(query, need)

    /** One page, usually one of the sources a search returned. */
    override fun readPage(url: String, need: String): JSONObject {
        val t0 = System.currentTimeMillis()
        val html = runCatching { get(url, browserLike = true) }.getOrNull()
            ?: return JSONObject().put("error", "couldn't open $url")
        val text = htmlToText(html)
        TestLog.d("read_page $url: ${text.length} chars in ${System.currentTimeMillis() - t0} ms")
        if (text.length < 200) return JSONObject().put("error", "the page had no readable text (it may need a browser)")
        val answer = extract(need, url, text.take(80_000))?.let { grounded(it, text) }
            ?: return JSONObject().put("error", "couldn't read the page's facts")
        return JSONObject().put("via", url).put("answer", answer)
    }

    private fun tavily(query: String, need: String): JSONObject? {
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
                    return@use null
                }
                val results = JSONObject(text).optJSONArray("results") ?: JSONArray()
                val sb = StringBuilder()
                val sources = JSONArray()
                for (i in 0 until results.length()) {
                    val x = results.optJSONObject(i) ?: continue
                    sources.put(JSONObject().put("title", x.optString("title").take(90)).put("url", x.optString("url")))
                    val content = x.optString("raw_content").ifBlank { x.optString("content") }
                    sb.append("### ").append(x.optString("title")).append(" (").append(x.optString("url")).append(")\n")
                        .append(content.take(16_000)).append("\n\n")
                }
                TestLog.d("tavily: ${results.length()} results, ${sb.length} chars in ${System.currentTimeMillis() - t0} ms: $sources")
                if (sb.isEmpty()) return@use null
                val answer = extract(need, "web results for '$query'", sb.toString().take(80_000))?.let { grounded(it, sb.toString()) } ?: return@use null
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
            val answer = extract(need, "Wikipedia: $title", text.take(60_000))?.let { grounded(it, text) }
                ?: return JSONObject().put("error", "couldn't read the facts from '$title'")
            JSONObject().put("via", "Wikipedia").put("page", title).put("answer", answer)
        }.getOrElse { JSONObject().put("error", "search failed: ${it.message}") }
    }

    /**
     * Only what [need] asks for, as compact lines, read by the cheap model. Anything the source
     * doesn't have comes back as a MISSING line, so the assistant knows to look further or say so.
     */
    private fun extract(need: String, title: String, page: String): String? {
        val t0 = System.currentTimeMillis()
        val today = java.time.LocalDate.now()
        val prompt = """
            Read the source below and extract ONLY what this request needs: "$need".
            Today is ${today.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", java.util.Locale.ENGLISH))}.
            Rules:
            - Only what the request names: leave out related or similar items it doesn't name.
            - Upcoming only: leave out anything dated before today, unless the request asks about the past.
              Pages are often out of date; if every dated item on them has passed, say so in the MISSING line.
            - Compact lines, one item per line, no prose, no intro, at most 1800 characters.
            - Dated items, one per line, exactly:  YYYY-MM-DD | full title | HH:MM | Area/City
              With no start time in the source:   YYYY-MM-DD | full title | no time
              Spanning several days:              YYYY-MM-DD | full title | no time | YYYY-MM-DD (the last day)
              A title says in full what the item is, with every name the source gives for it and what it belongs to,
              not just one name or a time. Each item once, even if the source repeats it.
            - Times as HH:MM 24-hour with the time zone the source states, as an IANA zone or UTC. Look for where the source
              says which time zone its times are in. If it gives the local time where it happens, write that place's IANA zone.
              Never convert times yourself, and never make up a time the source doesn't give.
            - If the source lacks part of what's needed (e.g. it has dates but no start times), add a final line:
              MISSING: <what is missing>
            - If the source doesn't answer the request at all, reply exactly: NOT FOUND
            SOURCE: $title
            $page
        """.trimIndent()
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().put("maxOutputTokens", 900).put("temperature", 0))
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$extractModel:generateContent")
            .header("x-goog-api-key", key)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        // Busy (500/503) is usually over in a second or two: one request per try, up to three tries.
        for (attempt in 1..3) {
            val result = runCatching {
                http.newCall(req).execute().use { r ->
                    val text = r.body?.string().orEmpty()
                    if (r.code == 500 || r.code == 503) {
                        val err = runCatching { JSONObject(text).optJSONObject("error")?.optString("message") }.getOrNull()
                        TestLog.d("extract via $extractModel: busy, try $attempt of 3 (${err?.take(80)})")
                        return@use BUSY
                    }
                    if (!r.isSuccessful) {
                        val err = runCatching { JSONObject(text).optJSONObject("error")?.optString("message") }.getOrNull()
                        TestLog.d("extract via $extractModel: HTTP ${r.code} ${err?.take(160)}")
                        return@use null
                    }
                    val j = JSONObject(text)
                    val out = j.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                        ?.let { p -> (0 until p.length()).joinToString("") { p.optJSONObject(it)?.optString("text").orEmpty() } }
                        ?.trim().orEmpty()
                    val u = j.optJSONObject("usageMetadata")
                    TestLog.d("extract via $extractModel: ${out.length} chars in ${System.currentTimeMillis() - t0} ms (read ${u?.optInt("promptTokenCount")} tokens, wrote ${u?.optInt("candidatesTokenCount")}) | ${out.replace('\n', '/').take(300)}")
                    out.take(2_000).ifBlank { null }
                }
            }.getOrElse {
                TestLog.d("extract failed: ${it.message}")
                null
            }
            if (result !== BUSY) return result
            if (attempt < 3) Thread.sleep(1000L * attempt)
        }
        return null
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
}
