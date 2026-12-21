package com.chiraglabs.meru.ui.calendar

/** Where things go on a day: pure sums, shared by Day, Week, Month and Plan tomorrow. */

/** A block's place when others happen at the same time: the [index]th of [of] side by side. */
data class Lane(val index: Int, val of: Int)

/** Things that really overlap share the width. Things that only touch each keep all of it. */
fun lanes(blocks: List<DayBlock>): Map<String, Lane> {
    val out = HashMap<String, Lane>()
    val group = ArrayList<Pair<DayBlock, Int>>()
    var groupEnd = -1
    fun close() {
        val of = (group.maxOfOrNull { it.second } ?: 0) + 1
        group.forEach { (b, i) -> out[b.key] = Lane(i, of) }
        group.clear()
    }
    // Something without a length still takes a moment, so two at once are both seen.
    fun end(b: DayBlock) = maxOf(b.to, b.from + 1)
    for (b in blocks.sortedWith(compareBy({ it.from }, { -it.to }))) {
        if (b.from >= groupEnd) close()
        val taken = group.filter { end(it.first) > b.from }.map { it.second }
        group += b to generateSequence(0) { it + 1 }.first { it !in taken }
        groupEnd = if (group.size == 1) end(b) else maxOf(groupEnd, end(b))
    }
    close()
    return out
}

/** Free time, in minutes of the day. */
data class Gap(val from: Int, val to: Int)

const val SHORTEST_GAP = 60

/** What [busy] leaves between [from] and [until], an hour or more at a time. */
fun freeGaps(busy: List<Pair<Int, Int>>, from: Int, until: Int): List<Gap> {
    val out = ArrayList<Gap>()
    var free = from
    for ((start, end) in busy.sortedBy { it.first }) {
        if (minOf(start, until) - free >= SHORTEST_GAP) out += Gap(free, minOf(start, until))
        free = maxOf(free, end)
    }
    if (until - free >= SHORTEST_GAP) out += Gap(free, until)
    return out
}

/** Columns [from] to [to] of a week, both included. */
data class Span(val key: String, val from: Int, val to: Int)

/** Which row each long event's bar takes, the first with room. */
fun bars(spans: List<Span>): Map<String, Int> {
    val rows = ArrayList<Int>() // the last column each row reaches
    return spans.sortedWith(compareBy({ it.from }, { it.from - it.to })).associate { s ->
        val row = rows.indexOfFirst { it < s.from }.let { if (it < 0) rows.size.also { rows += s.to } else it.also { i -> rows[i] = s.to } }
        s.key to row
    }
}

/** A month cell under its number: lines kept clear for bars, then chips, then "+N". */
data class CellRows(val barLines: Int, val chips: Int, val more: Int)

const val CELL_LINES = 3
const val CELL_BARS = 2

fun cellRows(barRows: List<Int>, chips: Int): CellRows {
    val lines = barRows.filter { it < CELL_BARS }.maxOrNull()?.plus(1) ?: 0
    val hidden = barRows.count { it >= CELL_BARS }
    val room = CELL_LINES - lines
    val shown = if (chips + hidden <= room && hidden == 0) chips else minOf(chips, room - 1)
    return CellRows(lines, shown, chips - shown + hidden)
}

/** Time a meeting takes, for checking a plan against. */
data class Busy(val title: String, val from: Int, val to: Int)

/** A habit planned into a meeting. [start] is the nearest time that fits, null when none does. */
data class Clash(val with: String, val at: Int, val start: Int?)

/** The first of [events] that [length] minutes from [from] run into; [others] are the day's other habits and tasks. */
fun clash(from: Int, length: Int, events: List<Busy>, others: List<Pair<Int, Int>>, wake: Int, bed: Int): Clash? {
    val hit = events.filter { it.from < from + length && it.to > from }.minByOrNull { it.from } ?: return null
    val taken = events.map { it.from to it.to } + others
    val start = taken.flatMap { listOf(it.first - length, it.second) }
        .filter { s -> s >= wake && s + length <= bed && taken.none { it.first < s + length && it.second > s } }
        .minWithOrNull(compareBy({ kotlin.math.abs(it - from) }, { it }))
    return Clash(hit.title, hit.from, start)
}
