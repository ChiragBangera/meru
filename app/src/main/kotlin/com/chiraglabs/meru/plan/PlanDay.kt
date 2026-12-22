package com.chiraglabs.meru.plan

import com.chiraglabs.meru.data.SetPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalDate

/** How a tap on "Set the plan" ended. */
sealed interface Ending {
    data class Set(val set: SetPlan) : Ending

    /** [held] weren't set, and [set] is what was, if anything. [draft] is how it stood before. */
    data class Partly(val set: SetPlan?, val held: List<HeldBack>, val draft: PlanDraft) : Ending {
        /** Another time can be found for these. */
        val movable: kotlin.collections.Set<String> get() = held.filter { it.why != Held.GONE }.mapTo(HashSet()) { it.placed.key }
        val canMove get() = movable.isNotEmpty()
    }

    data object NotSaved : Ending
}

/** The planning page as it stands. [without]: planned although a calendar couldn't be read, until they leave. */
data class PlanPage(
    val seen: DaySeen? = null,
    val draft: PlanDraft? = null,
    val without: Boolean = false,
    val saving: Boolean = false,
    val end: Ending? = null,
    /** Made on this page, and to be added as soon as they are read back. */
    val wanted: Set<String> = emptySet(),
) {
    /** They haven't said yet when they work. */
    val asks get() = seen != null && seen.planning.hours == null

    /** Something may be missing, so nothing is said about free time. */
    val unsure get() = seen != null && !seen.facts.sure && !without
}

/** One visit to the planning page for [date]. The draft lives here and nowhere else. */
class PlanDay(private val desk: PlanDesk, val date: LocalDate) {
    private val page = MutableStateFlow(PlanPage())
    val state: StateFlow<PlanPage> = page.asStateFlow()

    /** The day was looked at. A draft that is there stays as it is, except when their hours changed. */
    fun saw(seen: DaySeen) = page.update { p ->
        val (day, things) = seen.facts
        val ready = seen.planning.hours != null && (seen.facts.sure || p.without)
        val other = p.seen?.planning?.let { it.hours != seen.planning.hours || it.works(date) != seen.planning.works(date) } == true
        val now = p.draft?.with(day, things)
        val draft = when {
            seen.planning.hours == null -> null
            now != null -> if (other && ready) now.again() else now
            ready -> PlanDraft.make(day, things)
            else -> null
        }
        val here = p.wanted.filterTo(HashSet()) { k -> draft != null && (draft.thing(k) != null || day.taken.any { it.key == k }) }
        p.copy(seen = seen, draft = here.filter { draft?.thing(it)?.at == null }.fold(draft) { d, k -> d?.add(k) }, wanted = p.wanted - here)
    }

    /** A task made here goes into the plan. */
    fun expect(key: String) = page.update { it.copy(wanted = it.wanted + key) }

    fun answer(hours: Hours) = desk.hours.save(hours)
    fun change(how: (PlanDraft) -> PlanDraft) = page.update { p -> p.copy(draft = p.draft?.let(how)) }

    /** "Plan without it". */
    fun without() {
        page.update { it.copy(without = true) }
        page.value.seen?.let(::saw)
    }

    /** Looks once more, then stores what still fits: all of that, or nothing. */
    suspend fun set() {
        val draft = page.value.draft ?: return
        if (page.value.saving) return
        page.update { it.copy(saving = true) }
        val end = try {
            val seen = desk.look(date)
            if (!seen.facts.sure && !page.value.without) { saw(seen); null } else store(draft, seen)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Ending.NotSaved
        } finally {
            page.update { it.copy(saving = false) }
        }
        page.update { it.copy(end = end) }
    }

    private suspend fun store(draft: PlanDraft, seen: DaySeen): Ending {
        val (day, things) = seen.facts
        val checked = draft.check(day, things)
        val lengths = draft.sizes.filterKeys { k -> checked.fits.any { it.key == k } }.mapKeys { it.key.substringAfter(':').toLong() }
        val set = if (checked.fits.isEmpty()) null else desk.save(date, checked.fits, lengths)
        val stored = set?.items.orEmpty().mapTo(HashSet()) { it.key }
        val (kept, lost) = checked.fits.partition { it.key in stored }
        // Put over a meeting on purpose: that's settled for this day.
        kept.filter { p -> day.taken.any { it.what == What.EVENT && p.meets(it) } }.forEach { desk.hours.keep(date, it.key) }
        val held = checked.held + lost.map { HeldBack(it, draft.thing(it.key)?.title.orEmpty(), Held.GONE, null) }
        return if (held.isEmpty() && set != null) Ending.Set(set) else Ending.Partly(set, held, draft)
    }

    /** "Look for another time" for what was held back. */
    suspend fun another() = after { end, seen -> end.draft.with(seen.facts.day, seen.facts.things).only(end.movable) }

    /** "Undo the others": the draft as it was before. False when the phone couldn't, and then nothing changed. */
    suspend fun undoOthers(): Boolean {
        try {
            (page.value.end as? Ending.Partly)?.set?.let { desk.undo(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
        after { end, seen -> end.draft.with(seen.facts.day, seen.facts.things) }
        return true
    }

    private suspend fun after(next: (Ending.Partly, DaySeen) -> PlanDraft) {
        val end = page.value.end as? Ending.Partly ?: return
        val seen = desk.look(date)
        page.update { it.copy(seen = seen, draft = next(end, seen), end = null) }
    }

    /** Back to the draft, when nothing was set. */
    fun back() = page.update { it.copy(end = null) }

    /** "Leave it out", or back to the draft when nothing was saved. */
    fun finish() = page.update { p ->
        when (val end = p.end) {
            is Ending.Partly -> if (end.set != null) p.copy(end = Ending.Set(end.set)) else p.copy(end = null, draft = end.held.fold(end.draft) { d, h -> d.leave(h.placed.key) })
            else -> p.copy(end = null)
        }
    }
}
