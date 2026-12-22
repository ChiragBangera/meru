package com.chiraglabs.meru.plan

import com.chiraglabs.meru.ui.calendar.Gap
import java.time.LocalDate
import kotlin.math.abs

/**
 * Why something could be planned, first things first. [SET]: it has a time that day and a meeting landed on it.
 * [LATER] goes in only when it's added by hand, and [THERE] has a time already and only moves by hand.
 */
enum class Rank { SET, DUE, HABIT, SOON, HIGH, LATER, THERE }

enum class Per { DAY, WEEK, MONTH }

/** "45 of 180 min this week". [byThen] also counts what's planned before that day. */
data class Amount(val done: Int, val of: Int, val per: Per, val byThen: Boolean = false)

/** What a weekly or monthly goal still needs until [until], with what's done and set taken off, as [sessions] of a day each. */
data class Goal(val until: LocalDate, val per: Per, val sessions: List<Int>)

/** A task or habit that could go in. No [minutes]: Meru asks. [usual] is when it mostly starts, [at] where it is that day already. */
data class Thing(
    val key: String,
    val title: String,
    val what: What,
    val minutes: Int?,
    val rank: Rank,
    val due: LocalDate? = null,
    val high: Boolean = false,
    val usual: Int? = null,
    val at: Int? = null,
    val amount: Amount? = null,
    val goal: Goal? = null,
)

/** Meru's reason for a time. */
enum class Why { NEXT, USUAL, GAP }

/** One thing in the draft. [hand]: put there by the person. [was]: its time before. [knows]: what was there when they chose this time. */
data class Placed(
    val key: String,
    val from: Int,
    val minutes: Int,
    val why: Why,
    val hand: Boolean = false,
    val keep: Boolean = false,
    val was: Int? = null,
    val knows: List<Taken> = emptyList(),
) {
    val to: Int get() = from + minutes
    val locked: Boolean get() = hand || keep

    fun meets(t: Taken) = t.from < to && t.to > from

    /** They chose this time with [t] in the way, as far as it reaches into it now. */
    fun knew(t: Taken) = knows.any { it.key == t.key && it.from <= maxOf(from, t.from) && it.to >= minOf(to, t.to) }
}

/** [key] is at the same time as [with], or its time has passed when that's null. [next] is where it would fit. */
data class Clash(val key: String, val with: Taken?, val next: Int?)

/** LONG: longer than any gap. LEFT: the gap it needs is used. OPEN: it would fit, in the quarter Meru leaves open. */
enum class NoRoom { LONG, LEFT, OPEN }

/** [gap] is the longest one, [part] what would fit of it, [use] a stretch they keep free that is long enough. */
data class Waiting(val thing: Thing, val minutes: Int, val why: NoRoom, val gap: Int, val part: Int?, val use: Taken?, val canAdd: Boolean)

enum class Held { CLASH, PASSED, GONE }

data class HeldBack(val placed: Placed, val title: String, val why: Held, val with: Taken?)

data class Checked(val fits: List<Placed>, val held: List<HeldBack>)

/**
 * A plan for one day that isn't saved: what goes where, and every change to it, each a new draft. The same
 * day, things and changes always give the same plan. Nothing here knows Android, the clock or the database.
 */
data class PlanDraft(
    val day: DayRoom,
    val things: List<Thing>,
    val placed: List<Placed> = emptyList(),
    /** Put in by the person, in that order. */
    val added: List<String> = emptyList(),
    val out: Set<String> = emptySet(),
    /** Lengths chosen for tasks without one: kept on the task. */
    val sizes: Map<String, Int> = emptyMap(),
    /** Lengths for this plan only. */
    val parts: Map<String, Int> = emptyMap(),
) {
    private val byKey = things.associateBy { it.key }
    private val placedKeys = placed.mapTo(HashSet()) { it.key }

    fun thing(key: String): Thing? = byKey[key]
    fun minutesOf(t: Thing): Int? = parts[t.key] ?: sizes[t.key] ?: t.minutes

    /** What's on the day besides the draft. */
    val there: List<Taken> = day.taken.filter { it.key !in placedKeys }

    /** The free stretches, with what this plan and earlier ones put there counted as free. */
    val open: List<Gap> = day.gaps { !it.set && it.key !in placedKeys }
    private val longest = open.maxOfOrNull { it.to - it.from } ?: 0
    val free: Int = day.real(open)
    val planned: Int = placed.sumOf { it.minutes } + there.filter { it.set }.sumOf { it.to - it.from }
    val left: Int = (there.filter { it.set }.map { it.from to it.to } + placed.map { it.from to it.to }).let { used ->
        open.sumOf { g -> day.real(between(used, g.from, g.to, atLeast = 1)) }
    }

    /** Offered or added, not in the plan, and not left out. */
    private val outside = things.filter { it.key !in placedKeys && it.key !in out && (it.rank <= Rank.HIGH || it.key in added) }
    val unsized: List<Thing> = outside.filter { minutesOf(it) == null }
    val waiting: List<Waiting> by lazy { outside.mapNotNull { t -> minutesOf(t)?.let { waits(t, it) } } }

    /** What can still be added: nothing that is on the page already. */
    val more: List<Thing> = things.filter { it.rank != Rank.THERE && it.key !in placedKeys && (it.key in out || it.rank == Rank.LATER && it.key !in added) }

    val clashes: List<Clash> by lazy {
        val all = listOfNotNull(day.away) + there.filter { it.blocks } + placed.map(::taken)
        placed.mapNotNull { p ->
            val with = all.firstOrNull { it.key != p.key && p.meets(it) && !p.knew(it) }
            if (with != null || passed(p, day)) Clash(p.key, with, next(p)) else null
        }
    }

    // ── Changes ──────────────────────────────────────────────────────────

    /** To [at], as near as the day allows, whatever is there. */
    fun move(key: String, at: Int): PlanDraft {
        val t = byKey[key] ?: return this
        val old = placed.firstOrNull { it.key == key }
        val minutes = old?.minutes ?: minutesOf(t) ?: return this
        val start = at.coerceIn(minOf(day.earliest, DAY - minutes), DAY - minutes).let { s -> day.taken.firstOrNull { it.what == What.GONE && s in it.from until it.to }?.to ?: s }
        return put((old ?: Placed(key, start, minutes, Why.GAP, was = t.at)).copy(from = start, hand = true))
    }

    /** To the first gap that fits, without locking it there. */
    fun shift(key: String): PlanDraft {
        val p = placed.firstOrNull { it.key == key } ?: return this
        val to = next(p) ?: return this
        return put(p.copy(from = to, why = Why.GAP, knows = emptyList()), sees = false)
    }

    fun length(key: String, minutes: Int): PlanDraft {
        val t = byKey[key] ?: return this
        val d = if (t.minutes == null) copy(sizes = sizes + (key to minutes)) else copy(parts = parts + (key to minutes))
        val p = placed.firstOrNull { it.key == key } ?: return d
        return d.put(p.copy(minutes = minOf(minutes, DAY - p.from), hand = true))
    }

    /** [on] false lets go of it, also when it was put there by hand. */
    fun keep(key: String, on: Boolean): PlanDraft {
        val p = placed.firstOrNull { it.key == key } ?: return this
        return if (on) put(p.copy(keep = true)) else put(p.copy(keep = false, hand = false, knows = emptyList()), sees = false)
    }

    /** Nothing else moves, and planning again doesn't bring it back. */
    fun leave(key: String): PlanDraft = copy(placed = placed.filter { it.key != key }, added = added - key, out = out + key)

    /** It goes in first and the picks make room, unless there is still a gap for it: then nothing else moves. */
    fun add(key: String): PlanDraft {
        val asked = copy(added = added - key + key, out = out - key, placed = placed.filter { it.key != key })
        val first = asked.solve()
        if (first.placedKeys.containsAll(asked.placedKeys)) return first
        val spare = byKey[key]?.let { asked.spot(it, asked.placed) } ?: return first
        return asked.copy(placed = (asked.placed + spare).sorted())
    }
    fun size(key: String, minutes: Int): PlanDraft = copy(sizes = sizes + (key to minutes)).add(key)
    fun part(key: String, minutes: Int): PlanDraft = copy(parts = parts + (key to minutes)).add(key)

    /** Everything without a lock is planned anew. */
    fun again(): PlanDraft = solve()

    /** Another time for just these. */
    fun only(keys: Set<String>): PlanDraft =
        copy(placed = emptyList(), added = things.map { it.key }.filter { it in keys }, out = things.filter { it.key !in keys && it.rank <= Rank.HIGH }.mapTo(HashSet()) { it.key }).solve()

    /** The same draft on what the day looks like now. Nothing moves, but what is gone or has a time elsewhere leaves. */
    fun with(day: DayRoom, things: List<Thing>): PlanDraft {
        val now = things.associateBy { it.key }
        return copy(day = day, things = things, placed = placed.filter { p -> now[p.key].let { it != null && it.at == p.was } })
    }

    /** Before saving: what still fits on [day] as it is now, and what is held back and why. */
    fun check(day: DayRoom, things: List<Thing>): Checked {
        val now = things.associateBy { it.key }
        val fits = ArrayList<Placed>()
        val held = ArrayList<HeldBack>()
        for (p in placed) {
            val t = now[p.key]
            val with = (listOfNotNull(day.away) + day.taken).firstOrNull { it.key !in placedKeys && it.blocks && p.meets(it) && !p.knew(it) }
            val why = when {
                t == null || t.at != p.was -> Held.GONE
                passed(p, day) -> Held.PASSED
                with != null -> Held.CLASH
                else -> null
            }
            if (why == null) fits += p else held += HeldBack(p, (t ?: byKey[p.key])?.title.orEmpty(), why, with.takeIf { why == Held.CLASH })
        }
        return Checked(fits, held)
    }

    // ── For several days side by side ────────────────────────────────────

    /** What a meeting landed on gets another time; nothing else is put in. */
    fun mend(): PlanDraft = copy(placed = things.filter { it.rank == Rank.SET && it.key !in placedKeys && it.key !in out }.fold(placed) { now, t -> now + listOfNotNull(spot(t, now)) }.sorted())

    /** With [key] in it, as long as no more than [quarters] of the free time is used. The rest makes room, unless it stays [still]. Null when it doesn't go. */
    fun fit(key: String, minutes: Int, quarters: Int, still: Boolean): PlanDraft? {
        val t = byKey[key]?.takeIf { key !in placedKeys && key !in out } ?: return null
        if (4 * (planned + minutes) > quarters * free) return null
        val d = if (minutesOf(t) == minutes) this else copy(parts = parts + (key to minutes))
        val (firm, loose) = placed.partition { still || it.locked || byKey[it.key]?.rank == Rank.SET }
        return d.arrange(firm, things.filter { x -> loose.any { it.key == x.key } } + t)?.let { d.copy(placed = it.sorted()) }
    }

    /** The first start for [key] between [after] and [before], or the one nearest its usual time. */
    fun room(key: String, minutes: Int, after: Int = 0, before: Int = DAY): Int? {
        val t = byKey[key] ?: return null
        val starts = gaps(key, placed).mapNotNull { g ->
            val from = maxOf(g.from, after); val to = minOf(g.to, before)
            nextQuarter(from).takeIf { it + minutes <= to }?.let { it..(to - minutes) } ?: from.takeIf { it + minutes <= to }?.let { it..it }
        }
        return t.usual?.takeIf { it in after until before }?.let { u -> starts.map { ((u + QUARTER / 2) / QUARTER * QUARTER).coerceIn(it.first, it.last) }.minByOrNull { abs(it - u) } } ?: starts.firstOrNull()?.first
    }

    /** At [at] for [minutes], chosen by the person. */
    fun hand(key: String, at: Int, minutes: Int): PlanDraft {
        val t = byKey[key] ?: return this
        val d = if (minutesOf(t) == null && t.minutes == null) copy(sizes = sizes + (key to minutes)) else copy(parts = parts + (key to minutes))
        return d.copy(placed = (placed.filter { it.key != key } + Placed(key, at.coerceIn(0, DAY - minutes), minutes, Why.GAP, hand = true, was = t.at)).sorted(), out = out - key)
    }

    /** They want it there although something is in the way. */
    fun anyway(key: String): PlanDraft = placed.firstOrNull { it.key == key }?.let { put(it) } ?: this

    fun without(key: String): PlanDraft = copy(placed = placed.filter { it.key != key })

    /** Meru's own picks that something is in the way of now go to the next gap that day, or out of the draft. */
    fun settle(): PlanDraft {
        var d = this
        for (c in clashes) if (d.placed.any { it.key == c.key && !it.locked }) d = d.without(c.key).let { rest -> rest.spot(byKey.getValue(c.key).copy(usual = null), rest.placed)?.let { rest.copy(placed = (rest.placed + it).sorted()) } ?: rest }
        return d
    }

    // ── Working it out ───────────────────────────────────────────────────

    private fun put(p: Placed, sees: Boolean = true): PlanDraft {
        val others = placed.filter { it.key != p.key }
        val seen = if (!sees) p else p.copy(knows = (listOfNotNull(day.away) + day.taken.filter { t -> t.key != p.key && t.blocks && others.none { it.key == t.key } } + others.map(::taken)).filter(p::meets))
        return copy(placed = (others + seen).sorted(), out = out - p.key)
    }

    private fun taken(p: Placed) = Taken(p.key, byKey[p.key]?.title.orEmpty(), p.from, p.to, byKey[p.key]?.what ?: What.TASK)

    /** Locked things stay. Then what a meeting landed on, then what they added, then Meru's picks up to three quarters. */
    private fun solve(): PlanDraft {
        var now = placed.filter { it.locked }
        val rest = things.filter { t -> t.key !in out && now.none { it.key == t.key } && minutesOf(t) != null }
        for (t in rest.filter { it.rank == Rank.SET }) spot(t, now)?.let { now = now + it }
        val own = added.mapNotNull { k -> rest.firstOrNull { it.key == k && it.rank != Rank.SET } }
        now = fill(now, own) { true }
        val picks = rest.filter { it.rank in Rank.DUE..Rank.HIGH && it.key !in added }
        val set = there.filter { t -> t.set && now.none { it.key == t.key } }.sumOf { it.to - it.from } + now.filter { it.key !in added }.sumOf { it.minutes }
        now = fill(now, picks) { more -> 4 * (set + more) <= 3 * free }
        return copy(placed = now.sorted())
    }

    /** As many of [group] as fit and [allows], in their order. */
    private fun fill(base: List<Placed>, group: List<Thing>, allows: (Int) -> Boolean): List<Placed> {
        val chosen = ArrayList<Thing>()
        var best = base
        for (t in group) {
            if (!allows(chosen.sumOf { minutesOf(it)!! } + minutesOf(t)!!)) continue
            arrange(base, chosen + t)?.let { best = it; chosen += t }
        }
        return best
    }

    /** Near their usual time first, then the longest first. Null when one doesn't fit. */
    private fun arrange(base: List<Placed>, group: List<Thing>): List<Placed>? {
        val (usual, others) = group.partition { it.usual != null }
        var now = base
        for (t in usual + others.sortedByDescending { minutesOf(it) }) now = now + (spot(t, now) ?: return null)
        return now
    }

    private fun spot(t: Thing, now: List<Placed>): Placed? {
        val minutes = minutesOf(t) ?: return null
        val gaps = gaps(t.key, now).filter { it.to - it.from >= minutes }
        if (gaps.isEmpty()) return null
        fun start(g: Gap) = nextQuarter(g.from).takeIf { it + minutes <= g.to } ?: g.from
        val was = t.at
        return when {
            was != null -> Placed(t.key, gaps.map(::start).let { all -> all.firstOrNull { it >= was } ?: all.first() }, minutes, Why.NEXT, was = was)
            t.usual != null -> {
                val near = (t.usual + QUARTER / 2) / QUARTER * QUARTER
                val at = gaps.map { g -> start(g).let { s -> near.coerceIn(s, maxOf(s, (g.to - minutes) / QUARTER * QUARTER)) } }.minBy { abs(it - t.usual) }
                Placed(t.key, at, minutes, if (abs(at - t.usual) <= NEAR) Why.USUAL else Why.GAP)
            }
            else -> Placed(t.key, start(gaps.first()), minutes, Why.GAP)
        }
    }

    /** What's open for [key], a quarter hour clear of everything in [now] and of what a plan set before. */
    private fun gaps(key: String, now: List<Placed>): List<Gap> {
        val others = now.filter { it.key != key }
        fun counts(t: Taken) = t.key != key && others.none { it.key == t.key }
        return day.gaps((others.map { it.from to it.to } + day.taken.filter { it.set && counts(it) }.map { it.from to it.to }).map { (a, b) -> a - QUARTER to b + QUARTER }, ::counts)
    }

    private fun next(p: Placed): Int? = byKey[p.key]?.let { t ->
        copy(parts = parts + (p.key to p.minutes)).spot(t.copy(usual = null, at = null), placed)?.from
    }

    private fun waits(t: Thing, minutes: Int): Waiting {
        val room = gaps(t.key, placed).maxOfOrNull { it.to - it.from } ?: 0
        val canAdd = minutes <= longest && t.key !in added
        val why = when {
            minutes > longest -> NoRoom.LONG
            minutes <= room || canAdd && add(t.key).placedKeys.containsAll(placedKeys + t.key) -> NoRoom.OPEN
            else -> NoRoom.LEFT
        }
        val gap = if (why == NoRoom.LONG) longest else room
        return Waiting(
            t, minutes, why, gap, PARTS.firstOrNull { it <= gap && it < minutes },
            use = there.lastOrNull { k -> k.what == What.KEPT && k.to - k.from >= minutes && k.from >= day.earliest && (there.filter { it.blocks } + placed.map(::taken)).none { it.from < k.from + minutes && it.to > k.from } }.takeIf { why != NoRoom.OPEN },
            canAdd = canAdd,
        )
    }

    companion object {
        fun make(day: DayRoom, things: List<Thing>): PlanDraft = PlanDraft(day, things).solve()

        /** This near to when it mostly starts, and it's "around when you usually start". */
        private const val NEAR = 60
        private val PARTS = listOf(180, 120, 60, 45, 30, 15)

        /** A minute or two after its start is still in time. */
        private fun passed(p: Placed, day: DayRoom) = p.from + QUARTER <= day.now
        private fun List<Placed>.sorted() = sortedWith(compareBy({ it.from }, { it.to }, { it.key }))
    }
}

/** Your own hours and what you keep free are yours to use, so they are never in the way of what you put there. */
private val Taken.blocks get() = what == What.EVENT || what == What.TASK || what == What.HABIT || what == What.TIMER
