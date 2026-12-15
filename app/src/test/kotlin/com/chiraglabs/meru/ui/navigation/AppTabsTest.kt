package com.chiraglabs.meru.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class AppTabsTest {

    @Test
    fun `a habit page lights the tab it was opened from`() {
        assertEquals("habits", AppTabs.tabFor("habitHistory/{habitId}", from = "habits"))
        assertEquals("effort", AppTabs.tabFor("habitHistory/{habitId}", from = "effort"))
        assertEquals("habits", AppTabs.tabFor("habitHistory/{habitId}"))
        assertEquals("effort", AppTabs.tabFor("weeklyReview"))
    }
}
