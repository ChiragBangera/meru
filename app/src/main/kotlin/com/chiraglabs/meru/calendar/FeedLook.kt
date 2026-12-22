package com.chiraglabs.meru.calendar

import android.icu.util.TimeZone
import com.chiraglabs.meru.live.FeedLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** What a link turned out to be. [Inside.site] and [TooBig.site]: the site that answered, which may not be the one in the link. */
sealed interface Looked {
    data class Inside(val feed: Feed, val site: String) : Looked
    data class TooBig(val site: String) : Looked
    data object WebPage : Looked
    data object Failed : Looked
}

/**
 * The only place in Meru, outside voice, that goes online: it opens one calendar link, once, when the
 * person taps to see what's in it. What comes back is read in memory and forgotten. No cookies, nothing
 * that says who is asking, nothing in a log, and never an address inside the home network.
 */
class FeedLook(
    private val lookup: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
    private val refused: (InetAddress) -> Boolean = FeedLink::local,
    private val most: Long = 5_000_000,
    /** How long https gets, in milliseconds, when the link may also be opened without it. */
    private val patience: Long = 4_000,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val client by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            // A proxy would look the name up itself, out of reach of the check below.
            .proxy(Proxy.NO_PROXY)
            // The address that is checked is the one that is connected to.
            .dns(object : Dns { override fun lookup(hostname: String) = lookup.invoke(hostname).also { if (it.isEmpty() || it.any(refused)) throw UnknownHostException() } })
            .build()
    }

    suspend fun open(link: FeedLink): Looked = runInterruptible(Dispatchers.IO) {
        runCatching { follow(link) }.getOrElse { if (it is IOException || it is IllegalArgumentException) Looked.Failed else throw it }
    }

    private fun follow(first: FeedLink): Looked {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(SECONDS)
        val plain = first.tries().size > 1
        val without = HashSet<String>()
        var link = first
        repeat(REDIRECTS + 1) {
            answer(if (plain) link.tries() else listOf(link.address), until, without).use { r ->
                if (!r.isRedirect) return read(r, link.site)
                val next = r.header("Location")?.let { r.request.url.resolve(it) } ?: return Looked.Failed
                link = FeedLink.of(next.toString()) ?: return Looked.Failed
            }
        }
        return Looked.Failed
    }

    /** The first of [addresses] that answers at all. A site that is in [without] has no https. */
    private fun answer(addresses: List<String>, until: Long, without: MutableSet<String>): Response {
        var failed: IOException? = null
        for (address in addresses) {
            val url = address.toHttpUrl()
            val spare = address != addresses.last()
            if (spare && url.host in without) continue
            val left = TimeUnit.NANOSECONDS.toMillis(until - System.nanoTime()).let { if (spare) minOf(it, patience) else it }
            if (left <= 0) throw IOException()
            val ask = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (compatible; Meru)").header("Accept", "text/calendar, */*;q=0.5").build()
            try { return client.newBuilder().callTimeout(left, TimeUnit.MILLISECONDS).build().newCall(ask).execute() } catch (e: IOException) { failed = e; if (spare) without += url.host }
        }
        throw failed ?: IOException()
    }

    private fun read(answer: Response, site: String): Looked {
        val body = answer.body
        if (!answer.isSuccessful || body == null) return Looked.Failed
        val source = body.source()
        val whole = !source.request(most + 1)
        val text = source.buffer.readString(minOf(source.buffer.size, most), body.contentType()?.charset() ?: Charsets.UTF_8)
        if (text.isBlank()) return Looked.Failed
        if (!FeedText.isCalendar(text)) return Looked.WebPage
        if (!whole) return Looked.TooBig(site)
        return FeedText.read(text, clock(), zone()) { runCatching { TimeZone.getIDForWindowsID(it, "001") }.getOrNull() }?.let { Looked.Inside(it, site) } ?: Looked.WebPage
    }

    private companion object { const val SECONDS = 15L; const val REDIRECTS = 5 }
}
