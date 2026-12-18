package com.chiraglabs.meru.live

import android.graphics.Bitmap
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetFramesTest {
    private fun centerInk(b: Bitmap): Int {
        val mid = b.width / 2
        return (mid - 20..mid + 20).sumOf { x ->
            (mid - 20..mid + 20).count { y -> (x-mid)*(x-mid) + (y-mid)*(y-mid) <= 18*18 && (b.getPixel(x, y) ushr 24) > 180 }
        }
    }

    @Test fun micMotionOnlyWhenWaitingOrHearingSpeech() {
        val idle = LiveWidget.frames(WidgetLook.Idle)
        assertEquals(1, idle.size)
        assertEquals(0, centerInk(idle.single()))
        for (look in listOf(WidgetLook.Listening, WidgetLook.Asking, WidgetLook.Hearing)) {
            val ink = LiveWidget.frames(look).map(::centerInk)
            assertTrue(ink.all { it > 0 })
            assertTrue(ink.distinct().size >= 6)
        }
        assertEquals(0, centerInk(LiveWidget.frames(WidgetLook.Muted).single()))
        assertTrue(LiveWidget.frames(WidgetLook.Hearing).map(::centerInk).average() >
            LiveWidget.frames(WidgetLook.Listening).map(::centerInk).average())
    }

    @Test fun rapidStateChangesReuseFramesAndStayUnderLauncherBudget() {
        val first = LiveWidget.frames(WidgetLook.Listening)
        for (look in WidgetLook.entries) {
            assertTrue(LiveWidget.frames(look).sumOf { it.byteCount } <= 1_300_000)
        }
        assertSame(first, LiveWidget.frames(WidgetLook.Listening))
    }
}
