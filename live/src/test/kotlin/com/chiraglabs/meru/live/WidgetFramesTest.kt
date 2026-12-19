package com.chiraglabs.meru.live

import android.graphics.Bitmap
import android.graphics.Canvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.PI

/** The widget is the app's ring, swirling as one seamless loop: no bars, wobble or two-ring cross-fade (18 Dec 2026). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetFramesTest {
    /** How much two frames differ, 0..255 per channel, averaged over a coarse grid. */
    private fun change(a: Bitmap, b: Bitmap): Double {
        var sum = 0L; var n = 0
        for (x in 0 until a.width step 2) for (y in 0 until a.height step 2) {
            val p = a.getPixel(x, y); val q = b.getPixel(x, y)
            sum += (0..24 step 8).sumOf { s -> kotlin.math.abs(((p ushr s) and 255) - ((q ushr s) and 255)) }; n++
        }
        return sum / (n * 4.0)
    }

    @Test fun everyLookIsASeamlessLoopMovingAtAnEvenPace() {
        for (look in WidgetLook.entries) {
            val f = LiveWidget.frames(look)
            assertEquals("$look", 48, f.size)
            val steps = f.indices.map { change(f[it], f[(it + 1) % f.size]) }
            // Every frame moves smoothly: no big jump from the last frame back to the first and
            // no lurch in the middle. Speaking's breathing pulse slows and speeds the ring
            // gently (within 1.75x); every other look moves at an even pace.
            assertTrue("$look: $steps", steps.all { it > 0.0 })
            val even = if (look == WidgetLook.Speaking) 1.75 else 1.5
            assertTrue("$look: ${steps.max()} vs ${steps.min()}: $steps", steps.max() <= steps.min() * even)
            assertTrue("$look seam ${steps.last()} vs ${steps.max()}: $steps", steps.last() <= steps.max() * even)
        }
    }

    @Test fun eachFrameIsOneRingNotACrossFade() {
        // A cross-fade is two rings blended; the middle frame would not match one renderer pass.
        val frames = LiveWidget.frames(WidgetLook.Listening)
        val n = frames.size
        for (k in listOf(0, n / 2, n - 1)) {
            val single = Bitmap.createBitmap(frames[0].width, frames[0].height, Bitmap.Config.ARGB_8888)
            RingRenderer().drawLoop(Canvas(single), single.width.toFloat(), Phase.Listening, 0f, (2 * PI * k / n).toFloat())
            assertEquals("frame $k", 0.0, change(frames[k], single), 0.0)
        }
        val idle = LiveWidget.frames(WidgetLook.Idle)
        val idleSingle = Bitmap.createBitmap(idle[0].width, idle[0].height, Bitmap.Config.ARGB_8888)
        RingRenderer().drawLoop(Canvas(idleSingle), idleSingle.width.toFloat(), Phase.Ready, 0f, 0f)
        assertEquals("idle frame 0 is the same ring at rest", 0.0, change(idle[0], idleSingle), 0.0)
    }

    @Test fun idleIsCalmerAndADifferentColourFromListening() {
        val idle = LiveWidget.frames(WidgetLook.Idle)
        val listening = LiveWidget.frames(WidgetLook.Listening)
        fun pace(f: List<Bitmap>) = f.indices.sumOf { change(f[it], f[(it + 1) % f.size]) } / f.size
        assertTrue("idle ${pace(idle)} vs listening ${pace(listening)}", pace(idle) < pace(listening) * 0.85)
        fun warmth(b: Bitmap): Double {
            var sum = 0.0; var n = 0.0
            for (x in 0 until b.width step 4) for (y in 0 until b.height step 4) {
                val p = b.getPixel(x, y); val a = (p ushr 24) and 255
                if (a > 0) { sum += ((p ushr 16) and 255) - (p and 255); n += 1.0 }
            }
            return sum / n
        }
        assertTrue("idle should be cool/blue", warmth(idle[0]) < -10)
        assertTrue("listening should be warm/orange", warmth(listening[0]) > 10)
    }

    @Test fun savedIsAGreenRingWithACheckmarkAndDoneLabel() {
        val saved = LiveWidget.frames(WidgetLook.Saved)
        val done = LiveWidget.frames(WidgetLook.Done)
        assertEquals(48, saved.size)
        assertTrue("Saved and Done should differ by the check mark", change(saved[0], done[0]) > 0.0)
        // The saved ring is green (more green than red or blue), not the warm listening ring.
        var green = 0.0; var lit = 0.0
        for (x in 0 until saved[0].width step 2) for (y in 0 until saved[0].height step 2) {
            val p = saved[0].getPixel(x, y); val a = (p ushr 24) and 255
            if (a > 20) {
                green += ((p ushr 8) and 255) - (((p ushr 16) and 255) + (p and 255)) / 2.0
                lit += 1.0
            }
        }
        assertTrue("saved ring should read green, got ${green / lit}", green / lit > 15.0)
        assertEquals("Done", WidgetLook.Saved.label(1))
        assertTrue(saved.sumOf { it.byteCount } <= 4_900_000)
    }

    @Test fun idleWidgetsFlipAtHalfSpeed() {
        assertEquals(R.layout.widget_idle_compact, LiveWidget.idleLayout(R.layout.widget_compact))
        assertEquals(R.layout.widget_idle_square, LiveWidget.idleLayout(R.layout.widget_square))
        assertEquals(R.layout.widget_idle_wide, LiveWidget.idleLayout(R.layout.widget_wide))
        assertEquals(R.layout.widget_idle_large, LiveWidget.idleLayout(R.layout.widget_large))
    }

    @Test fun talkingLooksDifferentAndALoopFitsTheLauncher() {
        val hearing = LiveWidget.frames(WidgetLook.Hearing)
        val listening = LiveWidget.frames(WidgetLook.Listening)
        assertTrue(change(hearing[0], listening[0]) > 0.0)
        // One look is what each update sends: 48 frames of 158 px, about 4.8 MB.
        assertTrue(listening.sumOf { it.byteCount } <= 4_900_000)
    }
}
