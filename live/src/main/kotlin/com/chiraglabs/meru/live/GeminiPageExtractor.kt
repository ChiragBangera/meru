package com.chiraglabs.meru.live

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

internal class GeminiPageExtractor(
    private val key: String,
    private val http: OkHttpClient,
    private val date: () -> LocalDate = LocalDate::now,
    private val pause: (Long) -> Unit = Thread::sleep,
) : PageExtractor {
    private companion object { const val BUSY = "\u0000busy" }
    private val extractModel = "gemini-3.5-flash-lite"

    /**
     * Only what [need] asks for, as compact lines, read by the cheap model. Anything the source
     * doesn't have comes back as a MISSING line, so the assistant knows to look further or say so.
     */
    override fun extract(need: String, title: String, page: String): String? {
        val t0 = System.currentTimeMillis()
        val today = date()
        val prompt = """
            Read the source below and extract ONLY what this request needs: "$need".
            Today is ${today.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", java.util.Locale.ENGLISH))}.
            Rules:
            - Only what the request names: leave out related or similar items it doesn't name.
            - Upcoming only: leave out anything dated before today, unless the request asks about the past.
              Pages are often out of date; if every dated item on them has passed, say so in the MISSING line.
            - Asked how long something takes, how it is done or anything else that isn't an event: answer just that, such as
              "30 to 60 minutes" or the steps, from every part that says it. Dates and start times don't matter then and aren't missing.
            - Compact lines, one item per line, no prose, no intro, at most 1800 characters.
            - Dated items (events, matches, deadlines), one per line, exactly:  YYYY-MM-DD | full title | HH:MM | Area/City
              With no start time in the source:   YYYY-MM-DD | full title | no time
              Spanning several days:              YYYY-MM-DD | full title | no time | YYYY-MM-DD (the last day)
              When there are at most five, add at the end what the source gives for that same item:
              | end HH:MM | at Place and address | from N (the number of the ### part it stands in)
              A title says in full what the item is, with every name the source gives for it and what it belongs to,
              not just one name or a time. Each item once, even if the source repeats it.
            - Times as HH:MM 24-hour with the time zone the source states, as an IANA zone or UTC. Look for where the source
              says which time zone its times are in. If it gives the local time where it happens, write that place's IANA zone.
              Never convert times yourself, and never make up a time the source doesn't give.
            - If the source lacks part of what the request itself asks for (e.g. events with no start times), add a final line:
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
            if (attempt < 3) pause(1000L * attempt)
        }
        return null
    }
}
