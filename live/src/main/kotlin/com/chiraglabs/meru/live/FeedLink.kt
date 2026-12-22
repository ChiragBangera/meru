package com.chiraglabs.meru.live

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.InetAddress
import java.net.URLEncoder

/**
 * The address of a calendar someone publishes. Whoever holds a private one can see that calendar,
 * and which ones are private is a guess, so none is written to a file or a log, and voice never
 * gets one. [toString] gives only the site.
 */
class FeedLink private constructor(private val url: HttpUrl, private val open: Boolean) {
    /** "riverside.example": all that is shown of it once it was opened. */
    val site: String = url.host.removePrefix("www.")

    /** It holds a long random part, or a word used for secret addresses. */
    val private: Boolean = url.pathSegments.any { secret(it) } || (0 until url.querySize).any { i ->
        url.queryParameterName(i).lowercase() in KEYS || random(url.queryParameterValue(i).orEmpty())
    }

    /** The link itself, to copy or send. */
    val address: String = url.toString()

    val shown: String = if (private) "$site/ ••••" else address.substringAfter("://").removePrefix("www.").removeSuffix("/")

    /** Its address looks like a calendar's, not a page's. */
    val feed: Boolean = isFeed(address)

    /** What to open, in order. Plain only when the link itself says so, and never for a secret. */
    fun tries(): List<String> = listOfNotNull(address, if (open && !private) "http" + address.removePrefix("https") else null)

    /** Google Calendar's own page that asks whether to add this one. */
    fun google(): String = "https://www.google.com/calendar/render?cid=" + URLEncoder.encode("webcal" + address.removePrefix("https"), "UTF-8")

    override fun toString() = "FeedLink($site)"

    companion object {
        const val NO_NAME = "Calendar without a name"
        private val SCHEME = Regex("""^(webcals?|https?)://""", RegexOption.IGNORE_CASE)
        private val LINK = Regex("""(webcals?|https?)://\S+""", RegexOption.IGNORE_CASE)
        private val BARE = Regex("""(?<![\w@./-])[\w-]+(\.[\w-]+)+/\S+""")
        private val KEYS = setOf("token", "key", "apikey", "api_key", "auth", "authkey", "secret", "sig", "signature", "password", "pass", "pw", "hash")
        private val UUID = Regex("""[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}""", RegexOption.IGNORE_CASE)
        private val HOME = listOf("localhost", "local", "lan", "internal", "home", "intranet", "arpa")

        /** Null when it isn't an address out on the internet that Meru may open. */
        fun of(text: String): FeedLink? {
            val bare = trimmed(text)
            if (bare.isEmpty() || bare.any { it.isWhitespace() || it.isISOControl() }) return null
            val scheme = SCHEME.find(bare)
            if (scheme == null && ("://" in bare || Regex("""^[a-zA-Z][\w+.-]*:(?!\d)""").containsMatchIn(bare))) return null
            val rest = if (scheme == null) bare else bare.substring(scheme.range.last + 1)
            val said = scheme?.groupValues?.get(1)?.lowercase()
            val url = "https://$rest".toHttpUrlOrNull()?.newBuilder()?.fragment(null)?.build() ?: return null
            if (url.username.isNotEmpty() || url.password.isNotEmpty() || '@' in rest.substringBefore('/')) return null
            val labels = url.host.trimEnd('.').split('.')
            // A number is an address, in any spelling. Without a dot, or with a home ending, it's in this network.
            if (':' in url.host || labels.size < 2 || labels.last().first().isDigit() || labels.last() in HOME) return null
            return FeedLink(url, open = said == "http" || said == "webcal")
        }

        /** The first calendar link in what was typed or pasted. */
        fun inText(text: String): FeedLink? = links(text).filter(::isCalendar).firstNotNullOfOrNull { of(it) }

        /** Calendars a page links to, in the open. A page's own links are often written without its site. */
        fun onPage(html: String, address: String): List<FeedLink> {
            val base = address.toHttpUrlOrNull() ?: return emptyList()
            return Regex("""href\s*=\s*["']([^"'<>\s]+)["']""", RegexOption.IGNORE_CASE).findAll(html).map { it.groupValues[1].replace("&amp;", "&") }
                .filter(::isCalendar).mapNotNull { link -> of(link.takeIf { SCHEME.containsMatchIn(it) } ?: base.resolve(link)?.toString() ?: return@mapNotNull null) }
                .filter { it.feed && !it.private }.distinctBy { it.address }.take(3).toList()
        }

        /** There is a calendar link in it, whether or not Meru may open it. */
        fun mentioned(text: String): Boolean = links(text).any(::isCalendar)

        /** Google calls a calendar without a name by its link. That is long, and may be a secret. */
        fun safeName(name: String): String {
            LINK.find(name)?.let { return of(it.value)?.site ?: NO_NAME }
            if ('/' !in name) return name
            return of(name)?.takeIf { it.feed || it.private }?.site ?: name
        }

        /** An address inside a home or office network, or the phone itself. */
        fun local(address: InetAddress): Boolean {
            val b = address.address.map { it.toInt() and 0xFF }
            if (b.size == 4) return localV4(b)
            return address.isLoopbackAddress || address.isAnyLocalAddress || address.isLinkLocalAddress || address.isSiteLocalAddress || address.isMulticastAddress ||
                b[0] and 0xFE == 0xFC ||
                // An older address inside a newer one: some mobile networks do this to every site.
                (b.take(12) == NAT64 || b.take(12) == MAPPED) && localV4(b.takeLast(4)) ||
                b[0] == 0x20 && b[1] == 0x02 && localV4(b.subList(2, 6))
        }

        private val NAT64 = listOf(0, 0x64, 0xFF, 0x9B) + List(8) { 0 }
        private val MAPPED = List(10) { 0 } + listOf(0xFF, 0xFF)

        private fun localV4(b: List<Int>): Boolean = b[0] == 0 || b[0] == 10 || b[0] == 127 || b[0] >= 224 || b[0] == 169 && b[1] == 254 || b[0] == 172 && b[1] in 16..31 ||
            b[0] == 192 && (b[1] == 168 || b[1] == 0 && b[2] == 0) || b[0] == 100 && b[1] in 64..127 || b[0] == 198 && b[1] in 18..19

        private fun trimmed(text: String) = text.trim().trim('<', '>', '"', '\'', '“', '”', '(', ')', ',').trimEnd('.', ';')
        private fun links(text: String) = (LINK.findAll(text) + BARE.findAll(text)).map { trimmed(it.value) }
        private fun isCalendar(link: String) = link.startsWith("webcal", ignoreCase = true) || isFeed(link) || of(link)?.private == true
        private fun isFeed(link: String): Boolean {
            val low = link.lowercase()
            return Regex("""\.(ics|ical|ifb|icalendar)(\W|$)""").containsMatchIn(low.substringAfter("://").substringAfter('/', "")) ||
                Regex("""[/=](ical|ics|icalendar|webcal)([/&?]|$)""").containsMatchIn(low.substringAfter("://"))
        }

        private fun secret(part: String) = part.lowercase().let { it.startsWith("private") || it.startsWith("secret") } || random(part)

        /** A run of letters and digits nobody would type: "9f8b7c6d5e4f3a2b1c0d", not "spring-season-2027". */
        private fun random(part: String): Boolean = UUID.containsMatchIn(part) || part.split(Regex("[^A-Za-z0-9]+")).any { run ->
            if (run.length < 16) return@any false
            fun kind(c: Char) = if (c.isDigit()) 0 else if (c.isUpperCase()) 1 else 2
            val turns = run.zipWithNext().count { (a, b) -> kind(a) != kind(b) }
            turns >= 4 && !Regex("""([A-Z]?[a-z]{2,}|[A-Z]{2,})+\d{0,4}""").matches(run)
        }
    }
}
