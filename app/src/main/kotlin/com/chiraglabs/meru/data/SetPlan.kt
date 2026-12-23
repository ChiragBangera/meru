package com.chiraglabs.meru.data

import java.time.LocalDate

/** A time for one thing: [key] is "t:12" for a task or "h:3" for a habit. */
data class PlanItem(val key: String, val minute: Int, val minutes: Int)

/** What goes on one day, when several are stored together. */
data class DayPlan(val day: LocalDate, val items: List<PlanItem>)

/** What was stored for [day], and how each thing was before and after, for Undo. */
data class SetPlan(val day: LocalDate, val items: List<PlanItem>, val changes: List<Change> = emptyList()) {
    sealed interface Change
    data class OfTask(val before: TaskEntity, val after: TaskEntity) : Change
    /** [done]: how much of it was done that day already. */
    data class OfHabit(val before: PlanOverrideEntity?, val after: PlanOverrideEntity, val done: Double) : Change

    /** A habit that left this day for [to], or for no other day when that's null. It comes back only if it can leave [to]. */
    data class LeftHabit(val before: PlanOverrideEntity, val to: LocalDate?) : Change
}

/** Something Undo left alone: moved by hand since, or [done]. */
data class Stays(val title: String, val done: Boolean)

data class Undone(val back: Int, val stays: List<Stays>)
