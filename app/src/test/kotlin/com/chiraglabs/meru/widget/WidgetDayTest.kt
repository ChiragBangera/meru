package com.chiraglabs.meru.widget

import com.chiraglabs.meru.meru.DayCardFrame
import com.chiraglabs.meru.meru.DayRow
import com.chiraglabs.meru.meru.DotState
import com.chiraglabs.meru.meru.MalaDot
import com.chiraglabs.meru.meru.MeruAction
import com.chiraglabs.meru.meru.MeruButton
import com.chiraglabs.meru.meru.NowPanel
import com.chiraglabs.meru.meru.RowKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetDayTest {

    private fun dot(key: String, state: DotState, task: Boolean = false) = MalaDot(key, null, task, state)

    private fun frame(
        now: NowPanel? = null,
        overdue: List<DayRow> = emptyList(),
        later: List<DayRow> = emptyList(),
        mala: List<MalaDot> = emptyList(),
        left: Int = 0,
        stamp: String = "SUN 14:05 · 4 KEPT",
        evening: Boolean = false,
    ) = DayCardFrame(
        title = "x", stamp = stamp, mala = mala, now = now, overdue = overdue, later = later,
        finished = emptyList(), finishedWords = "", tuck = MeruButton("Tuck away for 1 hour", MeruAction.TUCK),
        evening = evening, left = left,
    )

    private val read = NowPanel(
        "h:1", "NOW · AFTER LUNCH", "Read", "20 min · on plan until 2:10", RowKind.TIMED,
        listOf(MeruButton("Start 20 min", MeruAction.START, "h:1"), MeruButton("Done", MeruAction.DONE, "h:1")), emptyList(),
    )
    private val water = DayRow(
        "h:2", RowKind.COUNT, "all day", "Water", "5 of 8, on pace", progress = .6f,
        plus = MeruButton("+1", MeruAction.PLUS, "h:2", 1),
    )
    private val rent = DayRow("t:9", RowKind.OVERDUE, "Fri", "Pay rent", "· due Fri", tick = MeruButton("Done", MeruAction.TASK_DONE, "t:9"))
    private val stretch = DayRow("h:3", RowKind.CHECK, "6:00", "Stretch", "after work", tick = MeruButton("Done", MeruAction.DONE, "h:3"))

    @Test
    fun `the header counts the day and shows no clock`() {
        val d = WidgetDay.from(
            frame(
                now = read, later = listOf(water, stretch), left = 3,
                mala = listOf(dot("a", DotState.KEPT), dot("b", DotState.KEPT), dot("h:1", DotState.NOW), dot("h:2", DotState.OPEN), dot("h:3", DotState.OPEN)),
            ),
        )
        assertEquals("3 left today", d.title)
        assertEquals("SUN · 2 KEPT", d.stamp)
        assertEquals(5, d.total)
        assertFalse(d.empty)
    }

    @Test
    fun `what is due now leads with its one button`() {
        val n = WidgetDay.from(frame(now = read, later = listOf(water), left = 2)).now!!
        assertTrue(n.isNow)
        assertEquals("Start 20 min", n.buttonLabel)
        assertEquals(MeruAction.START, n.button?.action)
    }

    @Test
    fun `a next label loses the minutes that would go stale`() {
        val next = read.copy(label = "NEXT · 22:00, IN 10 MIN")
        val n = WidgetDay.from(frame(now = next, left = 1)).now!!
        assertEquals("NEXT · 22:00", n.label)
        assertFalse(n.isNow)
    }

    @Test
    fun `each row gets the mark for its kind`() {
        val timed = DayRow(
            "h:4", RowKind.TIMED, "7:00", "Walk", "20 min",
            tick = MeruButton("Done", MeruAction.DONE, "h:4"),
            choices = listOf(MeruButton("Start 20 min", MeruAction.START, "h:4")),
        )
        val rows = WidgetDay.from(frame(now = read, overdue = listOf(rent), later = listOf(water, stretch, timed), left = 5)).rows
        assertEquals(listOf("Pay rent", "Water", "Stretch", "Walk"), rows.map { it.name })
        assertEquals(listOf(WidgetMark.SQUARE, WidgetMark.PLUS, WidgetMark.CHECK, WidgetMark.START), rows.map { it.mark })
        assertTrue(rows[0].overdue)
        assertEquals("overdue", rows[0].sub)
        assertEquals("+1", rows[1].label)
        assertEquals(MeruAction.TASK_DONE, rows[0].button?.action)
    }

    @Test
    fun `a backlog of overdue tasks waits under today's rows`() {
        val more = rent.copy(key = "t:10", name = "Call mom")
        val rows = WidgetDay.from(frame(now = read, overdue = listOf(rent, more), later = listOf(water, stretch), left = 5)).rows
        assertEquals(listOf("Pay rent", "Water", "Stretch", "Call mom"), rows.map { it.name })
    }

    @Test
    fun `a count always says where it stands`() {
        val late = water.copy(sub = "since 6:15 am", count = "1 of 8")
        val same = water.copy(count = "5 of 8")
        val rows = WidgetDay.from(frame(later = listOf(late, same), left = 2)).rows
        assertEquals("1 of 8 · since 6:15 am", rows[0].sub)
        assertEquals("5 of 8, on pace", rows[1].sub)
    }

    @Test
    fun `a running session leads and what was next drops to the first row`() {
        val running = DayRow("h:7", RowKind.RUNNING, "now", "Meditate", "12 min left")
        val d = WidgetDay.from(frame(now = read, later = listOf(running, water), left = 3))
        assertEquals("IN SESSION", d.now?.label)
        assertEquals("Meditate", d.now?.name)
        assertNull(d.now?.button)
        assertEquals("Open", d.now?.buttonLabel)
        assertEquals(listOf("Read", "Water"), d.rows.map { it.name })
        assertEquals(WidgetMark.START, d.rows[0].mark)
    }

    @Test
    fun `the morning check-in is left to the app`() {
        val ci = read.copy(key = "ci:1", label = "YESTERDAY", buttons = listOf(MeruButton("Yes", MeruAction.CHECKIN_YES, "ci:1")))
        assertNull(WidgetDay.from(frame(now = ci, later = listOf(water), left = 1)).now)
    }

    @Test
    fun `an all kept day and an empty day`() {
        val kept = WidgetDay.from(frame(mala = listOf(dot("a", DotState.KEPT), dot("b", DotState.KEPT))))
        assertEquals("All 2 kept", kept.title)
        assertFalse(kept.empty)
        val none = WidgetDay.from(frame(stamp = "SUN 9:00 · 0 KEPT"))
        assertEquals("Nothing planned", none.title)
        assertEquals("SUN", none.stamp)
        assertTrue(none.empty)
    }

    @Test
    fun `a tap shows at once, on the tapped item alone`() {
        val d = WidgetDay.from(frame(now = read, overdue = listOf(rent), later = listOf(water.copy(count = "5 of 8"), stretch), left = 4))
        val ticked = d.after(MeruAction.TASK_DONE, "t:9", 0)
        assertTrue(ticked.rows[0].kept)
        assertNull(ticked.rows[0].button)
        // An overdue task is not part of "left today".
        assertEquals("4 left today", ticked.title)
        assertFalse(ticked.rows[1].kept)
        assertEquals("3 left today", d.after(MeruAction.DONE, "h:3", 0).title)

        assertEquals("6 of 8, on pace", d.after(MeruAction.PLUS, "h:2", 1).rows[1].sub)
        assertEquals("7 of 8, on pace", d.after(MeruAction.PLUS, "h:2", 2).rows[1].sub)

        val started = d.after(MeruAction.START, "h:1", 0).now!!
        assertEquals("IN SESSION", started.label)
        assertEquals("Open", started.buttonLabel)

        val keptNow = WidgetDay.from(frame(now = read.copy(buttons = listOf(MeruButton("Done", MeruAction.DONE, "h:1"))), left = 1))
            .after(MeruAction.DONE, "h:1", 0)
        assertTrue(keptNow.now!!.kept)
        assertEquals("Kept", keptNow.now!!.buttonLabel)
        // Nothing else moves, and an unknown key changes nothing.
        assertEquals(d, d.after(MeruAction.DONE, "h:404", 0))
    }

    @Test
    fun `a tick fills its bead and counts it, an overdue tick does not`() {
        val mala = listOf(dot("a", DotState.KEPT), dot("h:1", DotState.NOW), dot("h:3", DotState.OPEN))
        val d = WidgetDay.from(frame(now = read, overdue = listOf(rent), later = listOf(stretch), mala = mala, left = 2))
        assertEquals("SUN · 1 KEPT", d.stamp)
        assertEquals("That's all of today · 1 kept", d.end)

        val one = d.after(MeruAction.DONE, "h:3", 0)
        assertEquals(DotState.KEPT, one.dots[2].state)
        assertEquals(2, one.kept)
        assertEquals("SUN · 2 KEPT", one.stamp)
        assertEquals("1 left today", one.title)
        assertEquals("That's all of today · 2 kept", one.end)

        val all = one.after(MeruAction.DONE, "h:1", 0)
        assertEquals("All 3 kept", all.title)
        assertEquals("SUN · 3 KEPT", all.stamp)

        val rentPaid = d.after(MeruAction.TASK_DONE, "t:9", 0)
        assertEquals(1, rentPaid.kept)
        assertEquals(d.stamp, rentPaid.stamp)
        assertEquals(d.dots, rentPaid.dots)
    }

    @Test
    fun `the list ends quietly, in the stamp's own word`() {
        val none = WidgetDay.from(frame(later = listOf(stretch), mala = listOf(dot("h:3", DotState.OPEN)), left = 1))
        assertEquals("That's all of today", none.end)
        val tasks = WidgetDay.from(frame(mala = listOf(dot("t:1", DotState.KEPT, task = true), dot("t:2", DotState.OPEN, task = true)), left = 1))
        assertEquals("SUN · 1 DONE", tasks.stamp)
        assertEquals("That's all of today · 1 done", tasks.end)
    }

    @Test
    fun `the day a tap repaints from survives a dead start`() {
        val d = WidgetDay.from(
            frame(now = read, overdue = listOf(rent), later = listOf(water.copy(count = "5 of 8"), stretch), mala = listOf(dot("h:1", DotState.NOW)), left = 3),
            dark = true,
        ).after(MeruAction.TASK_DONE, "t:9", 0)
        val back = WidgetDayStore.decode(WidgetDayStore.encode(d))
        assertEquals(d, back)
        assertNull(WidgetDayStore.decode("{\"v\":0}"))
        assertNull(WidgetDayStore.decode("not json"))
    }

    @Test
    fun `the shape follows the size`() {
        assertTrue(WidgetShape.small(164f))
        assertFalse(WidgetShape.small(340f))
    }
}
