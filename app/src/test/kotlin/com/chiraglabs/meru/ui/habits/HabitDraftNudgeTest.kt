package com.chiraglabs.meru.ui.habits

import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.NUDGE_FIRM
import com.chiraglabs.meru.data.NUDGE_NORMAL
import com.chiraglabs.meru.data.NUDGE_QUIET
import org.junit.Assert.assertEquals
import org.junit.Test

/** How Meru nudges, carried by the habit draft: a reminder of None is Quiet. */
class HabitDraftNudgeTest {

    @Test
    fun noReminderMakesItQuietAndAReminderBringsItBack() {
        val d = HabitDraft(title = "Read")
        val none = d.withReminder(ReminderStyle.NONE)
        assertEquals(NUDGE_QUIET, none.nudge)
        assertEquals(NUDGE_NORMAL, none.withReminder(ReminderStyle.AT).nudge)
    }

    @Test
    fun firmStaysFirmWhenTheReminderChangesStyle() {
        val firm = HabitDraft(title = "Medicine", nudge = NUDGE_FIRM)
        assertEquals(NUDGE_FIRM, firm.withReminder(ReminderStyle.PACED).nudge)
    }

    @Test
    fun theNudgeIsReadAndWrittenWithTheHabit() {
        val h = HabitEntity(id = 4, title = "Medicine", nudge = NUDGE_FIRM)
        val d = HabitDraft.from(h, emptySet())
        assertEquals(NUDGE_FIRM, d.nudge)
        assertEquals(NUDGE_QUIET, d.copy(nudge = NUDGE_QUIET).toHabit(h, emptyList(), emptyList()).nudge)
    }
}
