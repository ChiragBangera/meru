package com.chiraglabs.meru.live

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/** One date found on a page. [line]: "Thu 21 January, 6–8 pm". [already]: the same one is in the calendar they'd go to. */
data class DateRow(val draft: BookDraft, val line: String, val already: Boolean = false, val ticked: Boolean = !already)

/**
 * Dates to look at before they are added, once. [site] is empty when they came from several.
 * [lead]: the reminder for ones with a time. [seen]: they were on the screen, so a spoken yes is a yes to them.
 */
data class Dates(
    val site: String, val places: List<BookPlace>, val place: BookPlace, val lead: Int, val rows: List<DateRow>,
    val open: Boolean = false, val seen: Boolean = false,
) {
    val count get() = rows.count { it.ticked }
}

/**
 * The list between voice and the sheet in Meru. It is only in memory. Voice puts it here, the person changes it on
 * the sheet, and voice's own saving reads it back, so a tap and a spoken yes add exactly the same.
 */
class DatesDesk {
    private val at = MutableStateFlow<Dates?>(null)
    val now: StateFlow<Dates?> = at.asStateFlow()
    /** Which of these are in that calendar already. It reads the calendar. */
    private var here: (List<BookDraft>, BookPlace) -> List<Boolean> = { rows, _ -> rows.map { false } }
    /** Meru's own actions, for when no voice session is left to answer to. */
    @Volatile var act: (suspend (action: String, args: JSONObject) -> JSONObject)? = null

    /** Something to show, with nothing known about what is there already. */
    fun show(dates: Dates) = put(dates) { rows, _ -> rows.map { false } }
    internal fun put(dates: Dates, here: (List<BookDraft>, BookPlace) -> List<Boolean>) { this.here = here; at.value = dates }

    fun open() = at.update { it?.copy(open = true) }
    fun seen() = at.update { if (it?.open == true) it.copy(seen = true) else it }
    /** Out of sight; voice can bring it back. A yes after that needs another look. */
    fun hide() = at.update { it?.copy(open = false, seen = false) }
    fun putAway() { at.value = null }
    fun tick(i: Int) = at.update { d -> d?.copy(rows = d.rows.mapIndexed { n, r -> if (n == i) r.copy(ticked = !r.ticked) else r }) }
    fun lead(minutes: Int) = at.update { it?.copy(lead = minutes) }

    /** Another calendar, for these only. What is in it already is a new question there. */
    fun aim(place: BookPlace) {
        val d = at.value ?: return
        if (place.key == d.place.key) return
        val there = here(d.rows.map { it.draft }, place)
        at.update { n -> n?.copy(place = place, rows = n.rows.mapIndexed { i, r -> if (r.already == there[i]) r else r.copy(already = there[i], ticked = !there[i]) }) }
    }

    companion object {
        /** What answers for the button on the sheet. */
        const val ADD = "dates"
        /** The same for "See the dates" on a card that isn't in Meru. */
        const val SEE = "see dates"
    }
}
