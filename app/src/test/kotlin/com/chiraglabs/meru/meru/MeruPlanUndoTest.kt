package com.chiraglabs.meru.meru

import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.PlanKind
import com.chiraglabs.meru.data.PlanOverrideEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 0.4 slice 6: Move to 14:00's Undo is kept on disk, so it works after Android restarts the app. */
class MeruPlanUndoTest {

    @Test
    fun moveUndoRoundTrips() {
        val before = HabitEntity(id = 6, title = "Read", planKind = PlanKind.AFTER_HABIT.ordinal, afterHabitId = 3, planMinute = null, reminderMinutes = 800)
        val ov = PlanOverrideEntity(id = 11, habitId = 6, day = 1_000L, minute = 820, durationMinutes = 40)
        val json = org.json.JSONObject(MeruActions.planBeforeJson(before, ov).toString())
        // Today's copy after Move: a clock time at 14:00.
        val moved = before.copy(planKind = PlanKind.CLOCK.ordinal, afterHabitId = null, planMinute = 840, reminderMinutes = 840)
        val (h, o) = MeruActions.planBeforeOf(moved, json)
        assertEquals(before, h)
        assertEquals(ov, o)

        val (h2, o2) = MeruActions.planBeforeOf(moved, org.json.JSONObject(MeruActions.planBeforeJson(before, null).toString()))
        assertEquals(before, h2)
        assertNull(o2)
    }
}
