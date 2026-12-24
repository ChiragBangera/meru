package com.chiraglabs.meru.live

/** A task's name is short, and the rest of it is its note. */
object Notes {
    /** Longer than this, a task's name is a note. */
    const val NAME_MAX = 80

    /** [had] with [more] under it. Sent again, or sent whole with what was there, it isn't doubled. */
    fun added(had: String, more: String): String = when {
        more.isBlank() || holds(had, more) -> had
        had.isBlank() || holds(more, had) -> more
        else -> "$had\n$more"
    }

    /** A name nobody can make shorter by asking, such as one from a page: cut after a word. */
    fun shortName(name: String): String =
        if (name.length <= NAME_MAX) name else name.take(NAME_MAX - 1).let { it.substringBeforeLast(' ', it) }.trimEnd(' ', ',', ';', ':', '-') + "…"

    /** Whole words only: "Room 12" isn't in "Room 120". */
    private fun holds(text: String, part: String): Boolean {
        var at = text.indexOf(part, ignoreCase = true)
        while (at >= 0) {
            val end = at + part.length
            val opens = at == 0 || !(text[at - 1].isLetterOrDigit() && part.first().isLetterOrDigit())
            val closes = end == text.length || !(text[end].isLetterOrDigit() && part.last().isLetterOrDigit())
            if (opens && closes) return true
            at = text.indexOf(part, at + 1, ignoreCase = true)
        }
        return false
    }
}
