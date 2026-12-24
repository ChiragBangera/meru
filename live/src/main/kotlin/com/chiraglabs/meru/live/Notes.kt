package com.chiraglabs.meru.live

/** What a note becomes when more is said for it. */
object Notes {
    /** [had] with [more] under it. Sent again, or sent whole with what was there, it isn't doubled. */
    fun added(had: String, more: String): String = when {
        more.isBlank() || had.contains(more, ignoreCase = true) -> had
        had.isBlank() || more.contains(had, ignoreCase = true) -> more
        else -> "$had\n$more"
    }
}
