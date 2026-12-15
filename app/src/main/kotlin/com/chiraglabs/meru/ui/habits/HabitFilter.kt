package com.chiraglabs.meru.ui.habits

import com.chiraglabs.meru.settings.HabitSortMode

/** Which habits the list shows, by status (HabitFilter board, SHOW). */
enum class HabitShow(val label: String) { ACTIVE("Active"), PAUSED("Paused"), ARCHIVED("Archived") }

/**
 * Everything the Filter and sort sheet sets. [kind] is also the list's type
 * chips; [order] is kept in settings, the rest lasts while the app is open.
 */
data class HabitFilter(
    val kind: TypeChip = TypeChip.ALL,
    val show: Set<HabitShow> = DEFAULT_SHOW,
    val tagIds: Set<Long> = emptySet(),
    val order: HabitSortMode = HabitSortMode.MOMENT,
) {
    val isDefault: Boolean
        get() = kind == TypeChip.ALL && show == DEFAULT_SHOW && tagIds.isEmpty() && order == HabitSortMode.MOMENT

    /** How many things differ from the default, for the filter button's label. */
    val changes: Int
        get() = (if (kind != TypeChip.ALL) 1 else 0) + (if (show != DEFAULT_SHOW) 1 else 0) +
            tagIds.size + (if (order != HabitSortMode.MOMENT) 1 else 0)

    companion object {
        val DEFAULT_SHOW = setOf(HabitShow.ACTIVE, HabitShow.PAUSED)
    }
}

/** One habit as the filter sees it. [strength] is null for running totals. */
data class FilterItem(
    val id: Long,
    val name: String,
    val kind: TypeChip,
    val status: HabitShow,
    val tagIds: Set<Long>,
    val strength: Int?,
    val streak: Int,
    /** Position in the by-moment list, so "First up" follows the list. */
    val rank: Int,
)

object HabitFilters {

    fun inStatus(items: List<FilterItem>, f: HabitFilter) = items.filter { it.status in f.show }

    fun inKind(items: List<FilterItem>, f: HabitFilter) =
        inStatus(items, f).filter { f.kind == TypeChip.ALL || it.kind == f.kind }

    /** Any picked tag matches (the board's "ANY OF 2"). */
    fun result(items: List<FilterItem>, f: HabitFilter) =
        inKind(items, f).filter { f.tagIds.isEmpty() || it.tagIds.any { t -> t in f.tagIds } }

    fun kindCount(items: List<FilterItem>, f: HabitFilter, kind: TypeChip) =
        inStatus(items, f).count { kind == TypeChip.ALL || it.kind == kind }

    fun statusCount(items: List<FilterItem>, status: HabitShow) = items.count { it.status == status }

    fun tagCount(items: List<FilterItem>, f: HabitFilter, tagId: Long) = inKind(items, f).count { tagId in it.tagIds }

    fun sort(items: List<FilterItem>, order: HabitSortMode): List<FilterItem> = when (order) {
        HabitSortMode.ATTENTION -> items.sortedWith(compareBy({ it.strength ?: Int.MAX_VALUE }, { it.rank }))
        HabitSortMode.STREAK -> items.sortedWith(compareByDescending<FilterItem> { it.streak }.thenBy { it.rank })
        HabitSortMode.NAME -> items.sortedBy { it.name.lowercase() }
        HabitSortMode.MOMENT -> items.sortedBy { it.rank }
    }

    /** "Read 48 · Digital sunset 58 · Stretch 64 …", or "Nothing yet". */
    fun preview(items: List<FilterItem>, f: HabitFilter): String {
        val sorted = sort(result(items, f), f.order)
        if (sorted.isEmpty()) return "Nothing yet"
        fun label(h: FilterItem) = when {
            f.order == HabitSortMode.ATTENTION && h.strength != null -> "${h.name} ${h.strength}"
            f.order == HabitSortMode.STREAK && h.streak > 0 -> "${h.name} ${h.streak}"
            else -> h.name
        }
        return sorted.take(3).joinToString(" · ", transform = ::label) + if (sorted.size > 3) " …" else ""
    }

    /** The line under SHOW, one per combination. */
    fun statusNote(show: Set<HabitShow>): String {
        val a = HabitShow.ACTIVE in show
        val p = HabitShow.PAUSED in show
        val r = HabitShow.ARCHIVED in show
        return when {
            a && !p && !r -> "Paused and archived habits are hidden."
            a && p && !r -> "Paused habits sit in their own section at the end."
            a && r -> "Archived habits show settled, with their history."
            !a && p && !r -> "Only paused habits, with when each comes back."
            !a && !p && r -> "Only archived habits. Restore any of them from its card."
            !a && p && r -> "Paused and archived habits only."
            else -> "Pick at least one to see any habits."
        }
    }

    fun showLabel(n: Int) = when (n) {
        0 -> "No habits match"
        1 -> "Show 1 habit"
        else -> "Show $n habits"
    }

    fun tagNote(picked: Int) = when {
        picked > 1 -> "ANY OF $picked"
        picked == 1 -> "1 PICKED"
        else -> ""
    }
}
