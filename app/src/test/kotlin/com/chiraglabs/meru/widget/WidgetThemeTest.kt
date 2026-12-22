package com.chiraglabs.meru.widget

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import com.chiraglabs.meru.settings.DarkModeOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Widgets, placed or in the launcher's picker, are in Meru's own Appearance (F-1). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetThemeTest {
    private val context = RuntimeEnvironment.getApplication()

    private fun texts(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    @Test fun thePickerShowsEveryWidgetInMerusAppearance() {
        for ((_, looks) in WidgetPreviews.all) for (dark in listOf(false, true)) {
            val shown = RemoteViews(context.packageName, if (dark) looks.dark else looks.light).apply(context, FrameLayout(context))
            val colours = texts(shown).map { it.currentTextColor }.toSet()
            assertTrue("name in ink", WidgetPaint(dark).ink in colours)
            assertTrue("nothing left from the other appearance", WidgetPaint(!dark).ink2 !in colours)
        }
    }

    @Test fun aScheduledAppearanceTurnsAtItsOwnTimes() {
        fun next(at: Int, option: DarkModeOption = DarkModeOption.SCHEDULED) = WidgetTheme.nextTurn(option, 19 * 60, 7 * 60, at)
        assertEquals("on at 7 pm", 60, next(18 * 60))
        assertEquals("off at 7 am", 12 * 60, next(19 * 60))
        assertEquals("past midnight", 7 * 60, next(0))
        assertEquals("a turn just made waits for the other", 12 * 60, next(7 * 60))
        assertNull(next(18 * 60, DarkModeOption.DARK))
    }
}
