package com.chiraglabs.meru.meru

import org.junit.Assert.assertTrue
import org.junit.Test

class MeruOffTest {
    @Test
    fun theSlideWaitsForThePageToLeave() {
        // The page's pop fades back in over 220 ms; the bead's slide starts after it.
        assertTrue(Meru.OFF_SLIDE_AFTER_MS >= com.chiraglabs.meru.ui.theme.MotionTokens.DurationMedium)
        assertTrue(Meru.OFF_SLIDE_AFTER_MS <= 300L)
    }
}
