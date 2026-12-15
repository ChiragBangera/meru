package com.chiraglabs.meru.ui.meru

import com.chiraglabs.meru.meru.TaskLine
import org.junit.Assert.assertEquals
import org.junit.Test

/** 5 Nov: TalkBack reads each Tasks page row as one. */
class TasksA11yTest {
    private fun line(name: String, note: String, time: String, overdue: Boolean = false, high: Boolean = false, done: Boolean = false) =
        TaskLine("t:1", name, note, time, overdue, high, done)

    @Test
    fun aRowReadsAsOne() {
        assertEquals("Pay rent, monthly on the 6th, 9 am", taskWords(line("Pay rent", "monthly on the 6th", "9 am")))
        assertEquals("Low task, overdue, Thu", taskWords(line("Low task", "", "Thu", overdue = true)))
        assertEquals("High task, high priority", taskWords(line("High task", "", "", high = true)))
        assertEquals("Dated plain, 6 pm, done", taskWords(line("Dated plain", "", "6 pm", done = true)))
    }
}
