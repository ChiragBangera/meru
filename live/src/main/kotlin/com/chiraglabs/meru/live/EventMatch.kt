package com.chiraglabs.meru.live

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** An event, or a task with a time: either can be what "move client call" means. */
internal data class Thing(val key: String, val title: String, val begin: Long, val end: Long, val event: BookEvent? = null, val task: BookTask? = null) {
    val allDay get() = event?.allDay == true
    fun day(zone: ZoneId): LocalDate = event?.firstDay(zone) ?: Instant.ofEpochMilli(begin).atZone(zone).toLocalDate()
    fun time(zone: ZoneId): LocalTime = Instant.ofEpochMilli(begin).atZone(zone).toLocalTime()

    companion object {
        fun of(e: BookEvent) = Thing("g:${e.calendar.key}:${e.id}", e.title, e.begin, e.end, event = e)
        fun of(t: BookTask) = Thing(t.id, t.title, t.at, t.at + t.minutes * 60_000L, task = t)
    }
}

/** Which of [things] a sentence is about. More than one means nobody can tell without asking. */
internal object EventMatch {
    fun fits(said: SaidWords.Reading, things: List<Thing>, focus: Thing?, listed: List<Thing>, zone: ZoneId): List<Thing> {
        said.ordinal?.let { n -> return listOfNotNull(if (n < 0) listed.lastOrNull() else listed.getOrNull(n)) }
        val all = things.distinctBy { it.key }
        val there = if (said.old.days.isEmpty()) all else things.filter { it.day(zone) in said.old.days }.distinctBy { it.key }
        fun timed(from: List<Thing>) = from.filter { t -> !t.allDay && said.old.times.first().fits(t.time(zone)) }

        fun score(t: Thing) = VoiceNames.words(t.title).let { title -> said.names.count { w -> title.any { VoiceNames.same(w, it) } } }
        val scored = there.map { it to score(it) }
        val best = scored.maxOfOrNull { it.second } ?: 0
        if (best > 0) {
            var fit = scored.filter { it.second == best }.map { it.first }
            // "The Work one": a calendar's name only helps to choose between events that fit already.
            fit.filter { t -> said.names.any { w -> t.event != null && VoiceNames.words(t.event.calendar.name).any { VoiceNames.same(w, it) } } }.let { if (it.isNotEmpty()) fit = it }
            // The time they gave is part of the name: a dentist at three isn't the two o'clock dentist.
            return if (said.old.times.isEmpty()) fit else timed(fit)
        }
        val named = said.names.any { it !in SaidWords.GENERIC }
        if (said.old.times.isNotEmpty() && !named) {
            // "My two o'clock" is today's, and only then a later day's.
            val fit = timed(there)
            val day = fit.minOfOrNull { it.day(zone) }
            return fit.filter { it.day(zone) == day }
        }
        if (named) return emptyList()
        // "It": what was just shown or saved. "The meeting on Friday": the only one there.
        if (said.old.days.isNotEmpty()) return there
        return focus?.let { listOf(it) } ?: listed.distinctBy { it.key }
    }

    /** Which choice an answer picks; null when it fits none, or more than one. */
    fun choice(said: SaidWords, choices: List<Thing>, zone: ZoneId): Thing? {
        val r = said.whole
        if (choices.size == 1 && said.agrees) return choices.first()
        r.ordinal?.let { n -> return if (n < 0) choices.last() else choices.getOrNull(n) }
        val words = VoiceNames.words(said.text)
        fun only(test: (Thing) -> Boolean) = choices.filter(test).singleOrNull()
        val times = r.old.times + r.new.times
        val days = r.old.days + r.new.days
        if ("task" in words && "event" !in words) only { it.task != null }?.let { return it }
        if ("event" in words && "task" !in words) only { it.event != null }?.let { return it }
        if (days.isNotEmpty() || times.isNotEmpty()) return only { t ->
            (days.isEmpty() || t.day(zone) in days) && (times.isEmpty() || !t.allDay && times.any { it.fits(t.time(zone)) })
        }
        only { t -> t.event != null && VoiceNames.words(t.event.calendar.name).any { it in words } }?.let { return it }
        // Names shared by every choice say nothing; what's left can.
        val scores = choices.associateWith { t -> VoiceNames.words(t.title).count { w -> r.names.any { VoiceNames.same(it, w) } } }
        val best = scores.values.max()
        return if (best == 0) null else scores.filterValues { it == best }.keys.singleOrNull()
    }
}
