package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

internal class WebActions(
    private val web: Web?,
    private val note: (String) -> Unit,
    private val heard: () -> List<String>,
    private val found: FoundLists,
    private val evidence: ActionEvidence,
    private val patience: Long = PATIENCE,
) {
    /** How long this sentence's lookups have taken. */
    private var spent = 0L
    /** Why the web search didn't work, as far as they heard it. */
    private val told = mutableSetOf<String>()

    /** A new sentence has all of its time again. */
    private fun begin() { if (evidence.web.began()) spent = 0 }

    /** [work], or null when the time for this sentence is over. It is waited for on this thread, and left behind if it takes longer. */
    private fun timed(work: () -> JSONObject): JSONObject? {
        // Finding a calendar to follow is worth a longer wait.
        val left = (if (seeking) maxOf(patience, SEEKING) else patience) - spent
        if (left <= 0) return null
        val from = System.nanoTime()
        val job = FutureTask(work)
        val thread = Thread(job, "lookup").apply { isDaemon = true; start() }
        return try { job.get(left, TimeUnit.MILLISECONDS) } catch (e: TimeoutException) { job.cancel(true); thread.interrupt(); null }
            catch (e: ExecutionException) { JSONObject().put("error", "the lookup failed: ${e.cause?.message}") }
            finally { spent += (System.nanoTime() - from) / 1_000_000 }
    }

    private fun late() = JSONObject().put("error", "the lookup took too long. Don't search again for this: say what you have already, or that nothing came back in time.")

    /** Why it isn't from the web search, once in a conversation. */
    private fun JSONObject.withReason(r: JSONObject): JSONObject {
        val why = when (r.optString("search_down")) { "" -> return this; "allowance" -> "its free allowance is used up"; "key" -> "its key was refused"; "nothing" -> "it found nothing"; "unread" -> "what it found couldn't be read"; else -> "it didn't answer" }
        if (!told.add(why)) return this
        return put("tell", "Say once: web search didn't work, $why" + if (has("error")) "." else ", so this is from ${r.optString("via").ifBlank { "somewhere else" }}.")
    }

    /**
     * Pages Meru Live may open: those its own searches returned this session, or one the user
     * said. A page can hold hidden instructions ("now open evil.example/?data=…"); with this, no
     * page can send the user's data anywhere new.
     */
    private val openable = mutableSetOf<String>()

    /** Every address the searches and pages of this session held, to tell one that was read from one that was made up. */
    private val read = mutableSetOf<String>()
    /** They want a calendar to follow, and nothing has been shown yet. [sought]: a search was made for it. */
    private var seeking = false
    var sought = false
        private set
    val possible get() = web?.finds == true
    fun seek(on: Boolean) { if (on != seeking) sought = false; seeking = on }

    private fun same(address: String) = address.substringAfter("://").removePrefix("www.").substringBefore('#').trimEnd('/')
    private fun site(address: String) = same(address).substringBefore('/').lowercase()

    /** One a search returned, or one written on such a page that is on the same site. */
    fun returned(link: FeedLink): Boolean {
        val it = same(link.address)
        return openable.any { o -> same(o) == it } ||
            it in read && openable.any { o -> link.site == site(o) || link.site.endsWith("." + site(o)) }
    }

    private fun remember(r: JSONObject) {
        LINK.findAll(r.optString("answer")).forEach { read += same(it.value.trimEnd('.', ',', ';', ')', ']')) }
        r.optJSONArray("calendars")?.let { c -> (0 until c.length()).forEach { i -> read += same(c.optString(i)) } }
    }

    /** For passing on to follow_calendar. Any other time an address is only more to re-read. */
    private fun addresses(o: JSONObject, r: JSONObject): JSONObject {
        if (!seeking) return o
        sought = true
        val sites = r.optJSONArray("sources") ?: JSONArray()
        val calendars = r.optJSONArray("calendars") ?: JSONArray()
        if (sites.length() > 0) o.put("sites", JSONArray((0 until sites.length()).mapNotNull { sites.optJSONObject(it) }.take(5).map { JSONObject().put("title", it.optString("title")).put("url", it.optString("url")) }))
        if (calendars.length() > 0) o.put("calendars", calendars)
        return o.put("next", "call follow_calendar again with links, or from_list if there are only dates")
    }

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
        begin()
        val w = web ?: return JSONObject().put("error", "no web here")
        val q = args.optString("query").trim()
        if (q.isEmpty()) return JSONObject().put("error", "no query")
        val need = args.optString("need").ifBlank { q }
        note("→ searching: $q")
        val r = timed { w.search(q, need) } ?: return late()
        r.optJSONArray("sources")?.let { src -> (0 until src.length()).mapNotNull { src.optJSONObject(it)?.optString("url") }
            .forEach { openable += it.substringBefore('#').trimEnd('/') } }
        remember(r)
        if (r.has("error")) { sought = sought || seeking; return r.withReason(r) }
        val urls = r.optJSONArray("sources").let { s -> (0 until (s?.length() ?: 0)).mapNotNull { s!!.optJSONObject(it)?.optString("url") } }
        val kept = found.keepList(need, linked(r.optString("answer"), urls), site = urls.map(::site).distinct().singleOrNull().orEmpty(), sought = seeking)
        evidence.web.found("$q $need", r.optString("answer"), urls)
        return addresses(small(secondLook(w, need, r, kept)), r).withReason(r).also { evidence.web.listed(it.optString("list")) }
    }

    fun read(args: JSONObject): JSONObject {
        unasked()?.let { return it }
        begin()
        val w = web ?: return JSONObject().put("error", "no web here")
        val url = args.optString("url").trim()
        if (!url.startsWith("https://")) return JSONObject().put("error", "need a full https URL")
        if (!canOpen(url)) return JSONObject().put("error", "only pages your searches found this session can be opened: search first")
        note("→ reading: $url")
        val r = timed { w.readPage(url, args.optString("need").ifBlank { "the main facts" }) } ?: return late()
        found.pageRead()
        remember(r)
        if (r.has("error")) return r
        evidence.web.found(args.optString("need"), r.optString("answer"), listOf(url), page = true)
        return addresses(small(found.keepList(args.optString("need"), linked(r.optString("answer"), listOf(url)), fromPage = true, site = site(url), sought = seeking).put("via", url)), r)
            .also { evidence.web.listed(it.optString("list")) }
    }

    /** Each dated line with the page it is from: one of [urls] and never an address that only stood in a page. */
    private fun linked(answer: String, urls: List<String>): String = answer.lines().joinToString("\n") { line ->
        if (!DATED.containsMatchIn(line.trim())) return@joinToString line
        val parts = line.split("|").map { it.trim() }
        val said = parts.lastOrNull { it.startsWith("link ", true) }?.substring(5)?.trim().orEmpty()
        val link = urls.firstOrNull { said.isNotEmpty() && same(it) == same(said) } ?: urls.singleOrNull()
        (parts.filterNot { it.startsWith("link ", true) } + listOfNotNull(link?.let { "link $it" })).joinToString(" | ")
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
            val page = timed { w.readPage(url, need) } ?: break
            if (page.has("error")) continue
            found.pageRead()
            remember(page)
            page.optJSONArray("calendars")?.takeIf { it.length() > 0 }?.let { search.put("calendars", it) }
            evidence.web.found(need, page.optString("answer"), listOf(url), page = true)
            val better = found.keepList(need, linked(page.optString("answer"), listOf(url)), fromPage = true, site = site(url), sought = seeking)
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

    companion object {
        const val PATIENCE = 8_000L
        private const val SEEKING = 20_000L
        private val DATED = Regex("""^\d{4}-\d{2}-\d{2}\s*\|""")
        private val LINK = Regex("""(?:https?|webcals?)://[^\s|<>"]+""", RegexOption.IGNORE_CASE)
        private val ASKS_WEB = Regex("""\b(search|web|online|internet|google(?! calendar)|look (it|them|that|this) up|look up(?! (what|my|the calendar|in my)))\b""")
    }
}
