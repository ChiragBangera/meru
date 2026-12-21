package com.chiraglabs.meru.live

import java.time.LocalTime
import java.util.Locale

internal object VoiceNames {
    fun num(d: Double) = if (d % 1.0 == 0.0) d.toLong().toString() else String.format(Locale.ENGLISH, "%.1f", d)

    val STOP = setOf(
        "the", "a", "an", "my", "to", "for", "of", "and", "habit", "task", "i", "did", "do", "done", "went", "go", "some", "today",
        "just", "finished", "made", "make", "got", "had", "have", "it", "this", "that", "with", "on", "in", "at",
    )
    fun words(s: String) = s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
    fun norm(s: String) = words(s).joinToString(" ")
    fun clock(s: String): LocalTime? = Regex("(\\d{1,2}):(\\d{2})").matchEntire(s.trim())?.let {
        runCatching { LocalTime.of(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }.getOrNull()
    }
    /** Word match that forgives endings: "meditation" finds Meditate, "groceries" finds Buy groceries. */
    fun matches(q: String, title: String): Boolean {
        val qw = words(q).filter { it !in STOP }
        val tw = words(title)
        if (qw.isEmpty()) return false
        return qw.all { w -> tw.any { t -> same(w, t) } }
    }

    fun same(w: String, t: String) = t == w || (w.length >= 3 && t.length >= 3 && (t.startsWith(w.take(5)) || w.startsWith(t.take(5))))
}
