package com.chiraglabs.meru.ui.habits

import org.junit.Assert.assertEquals
import org.junit.Test

class LogTimeTextTest {

    private val window = 390 to 430 // 6:30–7:10 am

    @Test
    fun `the verdict says where the start falls`() {
        assertEquals("On plan." to "6:45 am is inside your 6:30–7:10 am window.", LogTimeText.verdict(LogWhen.EARLIER, 405, window, false))
        assertEquals("Off plan, still counts." to "7:42 am is after your window. It adds to today's total and strength.", LogTimeText.verdict(LogWhen.NOW, 462, window, false))
        assertEquals("Logged later.", LogTimeText.verdict(LogWhen.YESTERDAY, 405, window, false).first)
    }

    @Test
    fun `earlier today starts inside a window that has passed`() {
        assertEquals(405, LogTimeText.earlierStart(window, now = 600, minutes = 20))
        assertEquals(350, LogTimeText.earlierStart(window, now = 400, minutes = 20))
    }
}
