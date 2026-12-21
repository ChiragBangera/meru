package com.chiraglabs.meru.live

/** Extract compact facts from one already-fetched source. A null result means unavailable. */
internal fun interface PageExtractor {
    fun extract(need: String, title: String, page: String): String?
}
