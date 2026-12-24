package com.chiraglabs.meru.data

/**
 * A task's name as it is kept: trimmed, and starting with a capital, however it was typed, shared or said.
 * A first word written its own way ("iPhone") and an address stay as they are.
 */
fun taskTitle(given: String): String {
    val title = given.trim()
    val at = title.indexOfFirst { it.isLetterOrDigit() }
    if (at < 0 || !title[at].isLowerCase()) return title
    val rest = title.substring(at)
    if (rest.takeWhile { it.isLetterOrDigit() }.any { it.isUpperCase() } || ADDRESS.containsMatchIn(rest.takeWhile { !it.isWhitespace() })) return title
    return title.replaceRange(at, at + 1, title[at].titlecase())
}

private val ADDRESS = Regex("""@|://|^www\.|^[\w-]+(\.[\w-]+)+/|\.(com|org|net|io|app|dev|edu|gov|info)\b""")
