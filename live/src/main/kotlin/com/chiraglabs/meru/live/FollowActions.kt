package com.chiraglabs.meru.live

import org.json.JSONArray
import org.json.JSONObject

/**
 * Looking for a calendar to follow. Meru compares names and writes the card ([VoiceEvents.follow]); this side
 * holds what the model passes on against what the app's own searches returned. A page can say anything, so an
 * address it made up never gets as far as a button.
 */
internal class FollowActions(
    private val meru: MeruPort,
    private val desk: EventPreparation,
    private val lookups: WebActions,
    private val heard: () -> List<String>,
    private val counts: () -> List<String>,
    private val asked: (JSONObject) -> JSONObject,
) {
    val offered get() = meru.actions.isEmpty() || EventActions.FOLLOW in meru.actions

    fun follow(args: JSONObject): JSONObject {
        if (!offered) return error("this Meru can't look for calendars by voice yet: they need to update Meru.")
        if (heard().lastOrNull().isNullOrBlank()) return error("their words didn't come through. Ask them to say it again.")
        val want = args.optString("want").trim().take(120)
        if (want.isEmpty()) return error("want is needed: what they want to follow, in their words")
        val request = JSONObject().put("want", want).put("by", args.optString("by"))
        val links = args.optJSONArray("links") ?: JSONArray()
        val good = JSONArray()
        for (i in 0 until links.length()) {
            val parts = links.optString(i).split("|").map { it.trim() }
            val link = FeedLink.of(parts[0])
            if (link != null && !link.private && lookups.returned(link)) good.put(
                Offer(link, parts.getOrElse(1) { "" }, parts.getOrElse(2) { "" }.lowercase().startsWith("own"), parts.getOrElse(3) { "" }).json())
        }
        if (links.length() > 0 && good.length() == 0) return error("pass on only addresses from your own search, exactly as given. If there are none, leave links out.")
        val list = args.optString("from_list").trim()
        when {
            good.length() > 0 -> request.put("links", good)
            list.isNotEmpty() -> {
                val found = desk.found.lists[list] ?: return error("no list $list")
                desk.found.sought(list)
                request.put("events", JSONArray(desk.events(found.rows).map { it.args() })).put("site", found.site)
            }
            !lookups.possible -> request.put("no_key", true)
            lookups.sought -> request.put("searched", true)
        }
        val r = asked(meru.call(EventActions.FOLLOW, request, counts()))
        // Until something is on the screen, what a search returns is meant for this.
        lookups.seek(r.has("next"))
        return r
    }

    private fun error(why: String) = JSONObject().put("error", why)
}
