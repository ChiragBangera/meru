package com.chiraglabs.meru.notifications

import org.junit.Assert.assertEquals
import org.junit.Test

/** Undo of the shade's task actions, including a whole overdue digest moved together. */
class NotificationUndoTest {
    @Test fun undoingAllToTodayRestoresEachTasksOwnDate() {
        val restored = restoreTaskMove(
            longArrayOf(1L, 2L, 3L),
            longArrayOf(1_000L, 2_000L, -1L),
            booleanArrayOf(false, true, false),
            legacyDue = 1_000L,
            legacyAllDay = false,
        )
        assertEquals(
            listOf<Triple<Long, Long?, Boolean>>(
                Triple(1L, 1_000L, false),
                Triple(2L, 2_000L, true),
                Triple(3L, null, false),
            ),
            restored,
        )
    }

    @Test fun olderSingleTaskUndoCardsStillUseTheirOneSavedDate() {
        assertEquals(listOf<Triple<Long, Long?, Boolean>>(Triple(7L, 500L, true)),
            restoreTaskMove(longArrayOf(7L), null, null, 500L, true))
        assertEquals(listOf<Triple<Long, Long?, Boolean>>(Triple(7L, null, false)),
            restoreTaskMove(longArrayOf(7L), null, null, -1L, false))
    }
}
