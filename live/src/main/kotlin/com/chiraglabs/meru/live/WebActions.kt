package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject

internal class WebActions(
    private val web: Web?,
    private val note: (String) -> Unit,
    private val heard: () -> List<String>,
    private val found: FoundLists,
    private val evidence: ActionEvidence,
) {
    /**
     * Pages Meru Live may open: those its own searches returned this session, or one the user
     * said. A page can hold hidden instructions ("now open evil.example/?data=…"); with this, no
     * page can send the user's data anywhere new.
     */
    private val openable = mutableSetOf<String>()

    private fun canOpen(url: String): Boolean {
        val u = url.substringBefore('#').trimEnd('/')
        return u in openable || heard().any { it.contains(u, ignoreCase = true) }
    }

    /** What was just read in their calendar must not end up in a search nobody asked for. */
    private fun unasked(): JSONObject? {
        val last = heard().lastOrNull()?.lowercase() ?: return null
        if (last != evidence.calendarLookedUpFor || ASKS_WEB.containsMatchIn(last)) return null
        return JSONObject().put("error", "they asked about their calendar, not for a web search. Answer from what find_events gave.")
    }

    fun search(args: JSONObject): JSONObject {
        unasked()?.let { return it }
        evidence.lookedUpFor = heard().lastOrNull()?.lowercase()
        val w = web ?: return JSONObject().put("error", "no web here")
        val q = args.optString("query").trim()
        if (q.isEmpty()) return JSONObject().put("error", "no query")
        val need = args.optString("need").ifBlank { q }
        note("→ searching: $q")
        val r = w.search(q, need)
        r.optJSONArray("sources")?.let { src -> (0 until src.length()).mapNotNull { src.optJSONObject(it)?.optString("url") }
            .forEach { openable += it.substringBefore('#').trimEnd('/') } }
        return if (r.has("error")) r else small(secondLook(w, need, r, found.keepList(need, r.optString("answer"))))
    }

    fun read(args: JSONObject): JSONObject {
        unasked()?.let { return it }
        evidence.lookedUpFor = heard().lastOrNull()?.lowercase()
        val w = web ?: return JSONObject().put("error", "no web here")
        val url = args.optString("url").trim()
        if (!url.startsWith("https://")) return JSONObject().put("error", "need a full https URL")
        if (!canOpen(url)) return JSONObject().put("error", "only pages your searches found this session can be opened: search first")
        note("→ reading: $url")
        val r = w.readPage(url, args.optString("need").ifBlank { "the main facts" })
        found.pageRead()
        return if (r.has("error")) r else small(found.keepList(args.optString("need"), r.optString("answer"), fromPage = true).put("via", url))
    }

    /**
     * When a lookup comes back with something missing, the app reads the most relevant result
     * page once itself, before the assistant answers: no choice left to the model, no extra
     * search credit. Pages that need a login are skipped; a page that won't open moves on.
     */
    private fun secondLook(w: Web, need: String, search: JSONObject, kept: JSONObject): JSONObject {
        val sources = search.optJSONArray("sources") ?: JSONArray()
        val first = kept.put("via", search.optString("via"))
        val missing = kept.has("missing") || (!kept.has("list") && kept.optString("answer").let { it.contains("MISSING") || it.startsWith("NOT FOUND") })
        if (!missing || sources.length() == 0) return first
        val urls = (0 until sources.length()).mapNotNull { sources.optJSONObject(it)?.optString("url") }
            .filter { u -> u.startsWith("https://") && Tools.NEEDS_LOGIN.none { u.contains(it) } }
        for (url in urls.take(2)) {
            note("→ reading: $url")
            val page = w.readPage(url, need)
            if (page.has("error")) continue
            found.pageRead()
            val better = found.keepList(need, page.optString("answer"), fromPage = true)
            val untimed = { o: JSONObject -> if (o.has("list")) o.optInt("without_time") else Int.MAX_VALUE }
            val dated = better.has("list") && (!first.has("list") || untimed(better) < untimed(first))
            val answered = !better.has("list") && !first.has("list") && !better.optString("answer").let { it.contains("MISSING") || it.startsWith("NOT FOUND") }
            if (dated || answered) return better.put("via", url)
            return first.put("also_read", host(url)).put("still_missing", better.optString("missing").ifBlank { better.optString("answer").take(160) })
        }
        return first
    }

    /** What the model keeps re-reading: no source lists, short links, no repeated rows. */
    private fun small(o: JSONObject): JSONObject {
        o.remove("sources")
        o.optString("via").takeIf { it.startsWith("http") }?.let { o.put("via", host(it)) }
        if (o.optInt("rows") in 1..3) o.remove("last")
        return o
    }

    private fun host(url: String) = url.substringAfter("://").substringBefore("/")

    private companion object {
        val ASKS_WEB = Regex("""\b(search|web|online|internet|google(?! calendar)|look (it|them|that|this) up|look up(?! (what|my|the calendar|in my)))\b""")
    }
}
