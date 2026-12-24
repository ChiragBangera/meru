package com.chiraglabs.meru.plan

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Where [key] should go: at [at], or to the room between [after] and [before] that is nearest [near], or the first. [from]: the day it's on now, when it's set already. */
data class Put(val key: String, val to: LocalDate, val at: Int? = null, val after: Int = 0, val before: Int = DAY, val minutes: Int? = null, val from: LocalDate? = null, val near: Int? = null)

/** Something that can't go where it was put: [with] is in the way, or the time has [passed], or that stretch has no room. [next]: where it would fit that day. */
data class Miss(val put: Put, val title: String, val with: Taken?, val passed: Boolean, val next: Int?)

/** What has no place in the plan. [day] when it belongs to one, and [times] for a goal's sessions. */
data class Unfit(val thing: Thing, val minutes: Int, val why: NoRoom, val gap: Int, val day: LocalDate?, val times: Int)

/** What may be stored. [left]: habits whose time on a day goes, because they went to another. */
data class WeekChecked(val fits: List<Pair<LocalDate, List<Placed>>>, val held: List<Pair<LocalDate, HeldBack>>, val left: List<Pair<Long, LocalDate>>, val lengths: Map<Long, Int>)

/**
 * A plan for one or more days that isn't saved: a [PlanDraft] for each, and the rules for which day.
 * The same days and changes always give the same plan. A single day follows [PlanDraft]'s own rules.
 */
data class WeekDraft(val days: List<PlanDraft>, private val went: List<Went> = emptyList(), private val turn: Int = 0) {
    /** Set for [from] already, and in this draft on [to]. */
    data class Went(val key: String, val from: LocalDate, val to: LocalDate)

    /** Something Meru would plan: on one of [on], in this order. */
    private data class Want(val thing: Thing, val minutes: Int, val on: List<LocalDate>, val day: LocalDate? = null, val session: Int = 0)

    val dates: List<LocalDate> get() = days.map { it.day.date }
    val placed: List<Pair<LocalDate, Placed>> get() = days.flatMap { d -> d.placed.map { d.day.date to it } }

    fun day(date: LocalDate): PlanDraft? = days.firstOrNull { it.day.date == date }
    fun thing(key: String): Thing? = days.firstNotNullOfOrNull { it.thing(key) }

    /** What the person put somewhere themselves, to be put there again in a new draft, and which of it although something was there. */
    fun theirs(): Pair<List<Put>, Set<String>> = placed.filter { it.second.hand }.let { all ->
        all.map { (on, p) -> Put(p.key, on, at = p.from, minutes = p.minutes, from = went.firstOrNull { it.key == p.key && it.to == on }?.from ?: on) } to all.filter { it.second.knows.isNotEmpty() }.map { it.second.key }.toSet()
    }

    /** The day [key] has a time on: in this draft, or set before. */
    fun where(key: String): LocalDate? = placed.firstOrNull { it.second.key == key }?.first ?: days.firstOrNull { d -> d.there.any { it.key == key } }?.day?.date

    /** Days [key] has a time on in this draft, each with the day it was set for before when it came from another one. */
    fun sits(key: String): Map<LocalDate, LocalDate?> = placed.filter { it.second.key == key }.associate { (on, _) -> on to went.firstOrNull { it.key == key && it.to == on && it.from != on }?.from }

    /** When [key] starts on [on]: in this draft, or as it was set. */
    fun start(key: String, on: LocalDate): Int? = day(on)?.let { d -> d.placed.firstOrNull { it.key == key }?.from ?: d.thing(key)?.at }

    /** Tasks Meru can't plan until it knows how long they take. */
    val unsized: List<Thing> get() = tasks().filter { t -> minutes(t) == null && days.none { t.key in it.out } }

    /** Set for a day, something landed on it, and there is no other time that day. */
    val stuck: List<Pair<LocalDate, Thing>> get() = days.flatMap { d -> d.things.filter { t -> t.rank == Rank.SET && t.key !in d.out && d.placed.none { it.key == t.key } }.map { d.day.date to it } }

    val unfit: List<Unfit> by lazy {
        wants().filter { !it.done() }.groupBy { it.thing.key to it.day }.map { (_, all) ->
            val w = all.first()
            val open = w.on.mapNotNull(::day).filter { d -> d.placed.none { it.key == w.thing.key } && w.thing.key !in d.out }
            val on = open.ifEmpty { w.on.mapNotNull(::day) }
            val longest = on.maxOfOrNull { d -> d.open.maxOfOrNull { it.to - it.from } ?: 0 } ?: 0
            val left = on.maxOfOrNull { d -> LENGTHS.firstOrNull { d.roomInPart(w.thing.key, it) != null } ?: 0 } ?: 0
            val why = if (open.isEmpty()) NoRoom.DAYS else if (w.minutes > longest) NoRoom.LONG else if (on.any { it.roomInPart(w.thing.key, w.minutes) != null }) NoRoom.OPEN else NoRoom.LEFT
            Unfit(w.thing, w.minutes, why, if (why == NoRoom.LONG) longest else left, w.day, all.size)
        }
    }

    // ── Changes ──────────────────────────────────────────────────────────

    /**
     * All of [puts] together, against the days as they will be then. What Meru chose itself makes room, and the ones
     * in [anyway] stay where something is in the way of them.
     */
    fun put(puts: List<Put>, anyway: Set<String> = emptySet()): Pair<WeekDraft, List<Miss>> {
        val lengths = puts.map { p -> p.minutes ?: days.firstNotNullOfOrNull { d -> d.placed.firstOrNull { it.key == p.key }?.minutes } ?: at(p.key, p.from)?.let { d -> d.thing(p.key)?.takeIf { it.at != null }?.minutes } ?: day(p.to)?.thing(p.key)?.let { minutes(it) } ?: thing(p.key)?.let(::minutes) ?: DEFAULT }
        var w = this
        // All of them out first, so one can take the place another leaves, in whatever order they were said.
        for (p in puts) w = w.lift(p, went)
        for (p in puts) w = w.known(p, thing(p.key))
        val misses = ArrayList<Miss>()
        val all = puts.zip(lengths).sortedBy { it.first.at == null }
        val waiting = puts.mapTo(HashSet()) { it.key }
        /** Room on that day, with what Meru put there itself and what is moving as well out of the way. */
        fun room(p: Put, minutes: Int, after: Int, before: Int): Int? = w.day(p.to)?.let { d ->
            d.copy(day = d.day.copy(taken = d.day.taken.filter { it.key !in waiting }), placed = d.placed.filter { it.hand && it.key != p.key && it.key !in waiting }).let {
                // Nothing said about when: the part that is planned first.
                (if (after == 0 && before == DAY && p.at == null && p.near == null) it.roomInPart(p.key, minutes) else null) ?: it.room(p.key, minutes, after, before, usual = p.near == null)
            }
        }
        val lost = ArrayList<Pair<Put, Int>>()
        // Only when all of them have their place, so two things can swap.
        val blocked = ArrayList<Triple<Put, Int, Clash>>()
        for ((p, minutes) in all) {
            val d = w.day(p.to) ?: continue
            val spot = p.at ?: p.near?.let { nearest(it) { a, b -> room(p, minutes, maxOf(a, p.after), minOf(b, p.before)) } } ?: room(p, minutes, p.after, p.before)
            if (spot == null) lost += p to minutes else w = w.replace(d.hand(p.key, spot, minutes))
            waiting -= p.key
        }
        waiting += puts.map { it.key }
        for ((p, minutes) in all) {
            waiting -= p.key
            // Of two that were put at the same time, the first one has it.
            val d = w.day(p.to)?.let { d -> d.copy(day = d.day.copy(taken = d.day.taken.filter { it.key !in waiting }), placed = d.placed.filter { it.key !in waiting }) } ?: continue
            if (d.placed.none { it.key == p.key }) { waiting += p.key; continue }
            val c = d.clashes.firstOrNull { c -> c.key == p.key && (c.with == null || d.placed.none { it.key == c.with.key && !it.hand }) } ?: continue
            if (p.key in anyway && c.with != null) w = w.replace(w.day(p.to)!!.anyway(p.key)) else { blocked += Triple(p, minutes, c); waiting += p.key }
        }
        val put = w
        /** Its next time, and there it is in the way of the next one's. */
        fun next(p: Put, minutes: Int, at: Int): Int? = nearest(at) { a, b -> room(p, minutes, a, b) }.also { to -> if (to != null) w = w.replace(w.day(p.to)!!.hand(p.key, to, minutes)); waiting -= p.key }
        for ((p, minutes) in lost) misses += Miss(p, thing(p.key)?.title.orEmpty(), null, passed = w.day(p.to)!!.day.now >= p.before - QUARTER, next = next(p, minutes, p.after))
        for ((p, minutes, c) in blocked) misses += Miss(p, put.day(p.to)?.thing(p.key)?.title.orEmpty(), c.with, c.with == null, next(p, minutes, put.start(p.key, p.to)!!))
        return put.settle() to misses
    }

    /** At most [most] things: what they put there themselves first, then in Meru's own order. The rest is left out. */
    fun limit(most: Int, on: LocalDate? = null): WeekDraft {
        val order = placed.filter { on == null || it.first == on }.sortedWith(compareBy({ !it.second.hand }, { day(it.first)!!.thing(it.second.key)!!.rank }, { day(it.first)!!.thing(it.second.key)!!.due ?: LocalDate.MAX }, { it.first }, { it.second.from }))
        val kept = order.take(most).groupBy({ it.first }, { it.second.key })
        // With room for one more, what has no length yet is still asked about.
        val asks = if (order.size < most) unsized.map { it.key }.toSet() else emptySet()
        return copy(days = days.map { d ->
            if (on != null && d.day.date != on) return@map d
            val stay = kept[d.day.date].orEmpty().toSet() + asks
            d.copy(placed = d.placed.filter { it.key in stay }, out = d.out + d.things.filter { it.key !in stay && (it.rank <= Rank.HIGH || it.goal != null) }.map { it.key })
        })
    }

    /** Left out, on [on] or everywhere, and planning again doesn't bring it back. */
    fun leave(key: String, on: LocalDate?): WeekDraft = copy(days = days.map { if (on == null || key.startsWith("t:") || it.day.date == on) it.leave(key) else it })

    /** How long a task takes. Nothing else moves for it. */
    fun size(key: String, minutes: Int): WeekDraft = copy(
        days = days.map { d -> d.placed.firstOrNull { it.key == key }?.let { d.hand(key, it.from, minutes) } ?: if (d.thing(key)?.minutes == null) d.copy(sizes = d.sizes + (key to minutes)) else d.copy(parts = d.parts + (key to minutes)) },
    ).settle()

    /** The same draft on what the days look like now. Only what something is in the way of moves. */
    fun with(facts: List<Facts>): WeekDraft {
        val old = days.associateBy { it.day.date }
        val now = after(facts)
        return copy(days = now.map { f -> (old[f.day.date] ?: PlanDraft(f.day, f.things, sizes = days.firstOrNull()?.sizes.orEmpty())).with(f.day, f.things).mend() }).settle()
    }

    /** Before saving: what still fits on the days as they are now, and what is held back and why. */
    fun check(facts: List<Facts>): WeekChecked {
        val now = after(facts).associateBy { it.day.date }
        val all = days.mapNotNull { d -> now[d.day.date]?.let { f -> Triple(d.day.date, d, d.check(f.day, f.things)) } }
        val fits = all.filter { it.third.fits.isNotEmpty() }.map { it.first to it.third.fits }
        val keys = fits.flatMap { (_, p) -> p.map { it.key } }.toSet()
        return WeekChecked(
            fits, all.flatMap { (date, _, c) -> c.held.map { date to it } },
            went.filter { m -> m.key.startsWith("h:") && m.from != m.to && fits.any { (day, p) -> day == m.to && p.any { it.key == m.key } } && fits.none { (day, p) -> day == m.from && p.any { it.key == m.key } } }.map { it.key.substringAfter(':').toLong() to it.from }.distinct(),
            days.fold(emptyMap<String, Int>()) { a, d -> a + d.sizes }.filterKeys { it in keys && it.startsWith("t:") }.mapKeys { it.key.substringAfter(':').toLong() },
        )
    }

    // ── Working it out ───────────────────────────────────────────────────

    private fun at(key: String, on: LocalDate?) = (if (on != null) day(on) else null) ?: days.firstOrNull { d -> d.thing(key)?.at != null }
    private fun minutes(t: Thing): Int? = days.firstNotNullOfOrNull { d -> d.thing(t.key)?.let { d.minutesOf(it) } }
    private fun replace(d: PlanDraft) = copy(days = days.map { if (it.day.date == d.day.date) d else it })

    private fun nearest(at: Int, room: (Int, Int) -> Int?): Int? = listOfNotNull(room(at, DAY), room(0, DAY)).minByOrNull { kotlin.math.abs(it - at) }

    /** Out of where it is, so it can go to another place: the draft, or a day it was set for. */
    private fun lift(p: Put, before: List<Went>): WeekDraft {
        val drafted = days.firstOrNull { d -> (p.from == null || d.day.date == p.from) && d.placed.any { it.key == p.key } }
        if (drafted != null) {
            // A task has one time. A habit's other days stay.
            val w = replace(drafted.without(p.key))
            val old = before.firstOrNull { it.key == p.key && it.to == drafted.day.date } ?: return w
            return w.copy(went = went - old + old.copy(to = p.to))
        }
        val set = at(p.key, p.from)?.takeIf { it.thing(p.key)?.at != null && it.day.date != p.to } ?: return this
        return copy(went = went + Went(p.key, set.day.date, p.to)).replace(set.copy(day = set.day.copy(taken = set.day.taken.filter { it.key != p.key }), things = set.things.filter { it.key != p.key }))
    }

    /** The day it goes to knows of it, also when it isn't one of its days. */
    private fun known(p: Put, t: Thing?): WeekDraft {
        val to = day(p.to)?.takeIf { it.thing(p.key) == null && t != null } ?: return this
        return replace(to.copy(things = to.things + t!!.copy(at = null, rank = Rank.LATER, goal = null)))
    }

    /** [facts] with what this draft moved between days moved there too. */
    private fun after(facts: List<Facts>): List<Facts> {
        val by = facts.associateBy { it.day.date }
        return facts.map { f ->
            val gone = went.filter { it.from == f.day.date && it.from != it.to }.map { it.key }
            val come = went.filter { it.to == f.day.date && it.from != it.to && (it.key in gone || f.things.none { t -> t.key == it.key }) }
                .mapNotNull { m -> by[m.from]?.things?.firstOrNull { it.key == m.key && it.at != null }?.copy(at = null, rank = Rank.LATER) }
            val own = day(f.day.date)?.placed.orEmpty().filter { p -> f.things.none { it.key == p.key } && come.none { it.key == p.key } && p.key.startsWith("t:") }
                .mapNotNull { p -> facts.firstNotNullOfOrNull { o -> o.things.firstOrNull { it.key == p.key && it.at == null } }?.copy(rank = Rank.LATER) }
            if (gone.isEmpty() && come.isEmpty() && own.isEmpty()) f else f.copy(day = f.day.copy(taken = f.day.taken.filter { it.key !in gone }), things = f.things.filter { it.key !in gone } + come + own)
        }
    }

    private fun settle(): WeekDraft = copy(days = days.map { it.settle() }).grow(still = true)

    /** Everything wanted that has no place yet gets one, each on the first day that stays at most half full, or else the first it fits. */
    private fun grow(still: Boolean): WeekDraft {
        var w = this
        for (one in wants()) {
            val want = if (turn == 0 || one.on.size < 2) one else (turn % one.on.size).let { n -> one.copy(on = one.on.drop(n) + one.on.take(n)) }
            if (want in w) continue
            val half = if (days.size == 1) emptyList() else want.on.map { it to 2 }
            val (day, _) = (half + want.on.map { it to 3 }).firstNotNullOfOrNull { (on, quarters) -> w.day(on)?.fit(want.thing.key, minOf(want.minutes, w.day(on)?.thing(want.thing.key)?.minutes ?: want.minutes), quarters, still)?.let { it to on } } ?: continue
            w = w.replace(day)
        }
        return w
    }

    private operator fun contains(want: Want) = with(want) { done() }
    private fun Want.done(): Boolean = when {
        day != null -> day(day)!!.let { d -> d.placed.any { it.key == thing.key } || thing.key in d.out }
        // What was set before and only got another time is already taken off the goal.
        thing.goal != null -> days.count { d -> d.day.date in goalDays(thing) && (d.placed.any { it.key == thing.key && it.was == null } && went.none { it.key == thing.key && it.to == d.day.date } || thing.key in d.out) } > session
        else -> days.any { d -> d.placed.any { it.key == thing.key } || thing.key in d.out }
    }

    /** Every day of the goal's own week or month in this draft. */
    private fun goalDays(t: Thing) = days.filter { it.thing(t.key)?.goal?.until == t.goal!!.until || it.placed.any { p -> p.key == t.key } }.map { it.day.date }

    /** Late, or due in these days or the day after, and without a time in any of them. For one day, that day's own rule. */
    private fun tasks(): List<Thing> {
        val last = dates.last().plusDays(1)
        return days.flatMap { it.things }.filter { it.key.startsWith("t:") }.groupBy { it.key }.values.mapNotNull { all ->
            val t = all.minBy { it.rank }
            val timed = days.any { d -> d.day.taken.any { it.key == t.key } }
            t.takeIf { !timed && t.rank in Rank.DUE..Rank.HIGH && (days.size == 1 || t.due == null || t.due <= last) }
        }.sortedWith(compareBy({ it.rank == Rank.HIGH }, { it.due ?: LocalDate.MIN }, { !it.high }, { it.key.substringAfter(':').toLong() }))
    }

    private fun wants(): List<Want> {
        if (days.size == 1) return days[0].things.filter { it.rank in Rank.DUE..Rank.HIGH }.mapNotNull { t -> minutes(t)?.let { Want(t.copy(goal = null), it, dates) } }
        val (high, tasks) = tasks().mapNotNull { t -> minutes(t)?.let { m -> Want(t, m, dates.filter { d -> day(d)!!.thing(t.key) != null && (t.due == null || d <= t.due || t.due < dates.first()) }) } }.partition { it.thing.rank == Rank.HIGH }
        val own = days.flatMap { d -> d.things.filter { it.rank == Rank.HABIT && it.goal == null && it.key.startsWith("h:") }.map { Want(it, d.minutesOf(it)!!, listOf(d.day.date), day = d.day.date) } }
        return tasks + own + goals() + high
    }

    private fun goals(): List<Want> = days.flatMap { d -> d.things.filter { it.goal != null }.map { d.day.date to it } }.groupBy { (_, t) -> t.key to t.goal!!.until }.values.flatMap { all ->
        val t = all.first().second
        val on = all.map { it.first }
        val goal = t.goal!!
        val whole = dates.last() >= goal.until
        val left = ChronoUnit.DAYS.between(maxOf(dates.first(), today() ?: dates.first()), goal.until) + 1.0
        val share = dates.count { it <= goal.until } / left
        val times = when { whole -> goal.sessions.size; goal.per == Per.WEEK -> ceil(goal.sessions.size * share).toInt(); else -> (goal.sessions.size * share).roundToInt() }
        (0 until times).map { i ->
            // As far apart as the days allow, and round again when one is full.
            val first = (i * on.size / times).coerceAtMost(on.size - 1)
            Want(t, goal.sessions[i], on.drop(first) + on.take(first), session = i)
        }
    }.sortedWith(compareBy({ it.session }, { it.thing.key.substringAfter(':').toLong() }))

    private fun today(): LocalDate? = days.firstOrNull { it.day.today }?.day?.date

    companion object {
        private const val DEFAULT = 30
        private val LENGTHS = listOf(480, 360, 300, 240, 180, 150, 120, 90, 60, 45, 30, 15)

        /** The days as they are. Only what is put in goes in: nothing is planned beside it. */
        fun of(facts: List<Facts>) = WeekDraft(facts.map { f -> PlanDraft(f.day, f.things, out = f.things.filter { it.rank <= Rank.HIGH || it.goal != null }.mapTo(HashSet()) { it.key }) })

        /** Another time that day for what something landed on, and nothing else. */
        fun mending(facts: List<Facts>) = of(facts).let { w -> w.copy(days = w.days.map { d -> d.copy(out = d.out - d.things.filter { it.rank == Rank.SET }.map { it.key }.toSet()).mend() }) }

        /** [out]: what stays out on which day. [sizes]: lengths they told. [turn]: which version, from 0. */
        fun make(facts: List<Facts>, out: Map<LocalDate, Set<String>> = emptyMap(), sizes: Map<String, Int> = emptyMap(), turn: Int = 0): WeekDraft =
            if (facts.size == 1) facts[0].let { WeekDraft(listOf(PlanDraft.make(it.day, it.things, out[it.day.date].orEmpty(), sizes, turn))) }
            else WeekDraft(facts.map { PlanDraft(it.day, it.things.sortedWith(PlanThings.ORDER), out = out[it.day.date].orEmpty(), sizes = sizes, turn = turn).mend() }, turn = turn).grow(still = false)
    }
}
