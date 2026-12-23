package com.chiraglabs.meru.plan

import com.chiraglabs.meru.data.clockRange

/** Something they planned, and the meeting that landed on it. [words] go in its own row. */
data class PlanClash(val key: String, val title: String, val words: String, val sub: String, val color: Int) {
    companion object {
        /** The first one that day, unless they chose to keep it there. The event is named only when its calendar shows names. */
        fun of(seen: DaySeen, is24: Boolean): PlanClash? {
            val (thing, with) = seen.facts.clash ?: return null
            val event = seen.read.events.firstOrNull { it.key == with.key } ?: return null
            val at = thing.at ?: return null
            if (at + (thing.minutes ?: 0) <= seen.facts.day.now) return null
            val words = "overlaps " + if (event.busyOnly) "a busy time" else event.title
            return PlanClash(thing.key, "${thing.title} $words", words, "${if (event.allDay) "All day" else clockRange(with.from, with.to, is24)} · ${event.source.name}", event.source.color)
        }
    }
}
