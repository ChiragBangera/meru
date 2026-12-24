package com.chiraglabs.meru.live

import android.content.Context
import android.view.View
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every size of the widget, as the home screen draws it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetLayoutTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val sizes = listOf(R.layout.widget_compact, R.layout.widget_square, R.layout.widget_slim, R.layout.widget_wide, R.layout.widget_large)
    private val withWords = listOf(R.layout.widget_wide, R.layout.widget_large)

    private fun draw(size: Int, face: WidgetFace, levels: List<Int> = List(44) { 1_000 }, moving: Boolean = true): View =
        LiveWidget.layout(context, size, face, levels, moving).apply(context, FrameLayout(context))

    private fun View.shown(): Boolean { var v: View? = this; while (v != null) { if (v.visibility != View.VISIBLE) return false; v = v.parent as? View }; return true }
    private fun View.words(): List<String> = when {
        !shown() -> emptyList()
        this is android.view.ViewGroup -> (0 until childCount).flatMap { getChildAt(it).words() }
        this is TextView && this !is CompoundButton && text.isNotEmpty() -> listOf(text.toString())
        else -> emptyList()
    }
    private fun View.has(id: Int) = findViewById<View>(id)?.shown() == true

    private val rest = WidgetFace.of(Seen(false, Phase.Ready))
    private fun live(phase: Phase, more: Seen.() -> Seen = { this }) = WidgetFace.of(Seen(true, phase).more())

    @Test fun atRestThereIsOnlyTheRingAndTheCallButton() {
        for (size in sizes) {
            val w = draw(size, rest)
            assertEquals(emptyList<String>(), w.words())
            val call = w.findViewById<CompoundButton>(R.id.call)
            assertFalse(call.isChecked)
            assertEquals("Call Meru", call.contentDescription)
            assertTrue(w.has(R.id.ring_rest))
        }
    }

    @Test fun duringACallTheButtonIsRedAndEndsIt() {
        for (size in sizes) for (phase in listOf(Phase.Connecting, Phase.Listening, Phase.Working, Phase.Speaking, Phase.Asking, Phase.Muted)) {
            val call = draw(size, live(phase)).findViewById<CompoundButton>(R.id.call)
            assertTrue("$phase", call.isChecked)
            assertEquals("End call", call.contentDescription)
        }
    }

    @Test fun theRingIsMerusAndTheWaveIsYours() {
        for (size in withWords) {
            val you = draw(size, live(Phase.Listening))
            assertTrue(you.has(R.id.bars))
            for (ring in listOf(R.id.ring_rest, R.id.ring_speaking, R.id.ring_done, R.id.ring_still)) assertFalse(you.has(ring))
            val meru = draw(size, live(Phase.Speaking))
            assertTrue(meru.has(R.id.ring_speaking))
            assertFalse(meru.has(R.id.bars))
            assertEquals(listOf("Meru is speaking"), meru.words())
        }
    }

    @Test fun callingRunsALightAndWorkingReadsYourLastWords() {
        for (size in withWords) {
            assertTrue(draw(size, live(Phase.Connecting)).has(R.id.dots))
            val work = draw(size, live(Phase.Working))
            assertTrue(work.has(R.id.bars) && work.has(R.id.veil))
        }
    }

    @Test fun aSaveNamesItAndATimeStaysOnOneLine() {
        for (size in withWords + R.layout.widget_square) {
            val w = draw(size, live(Phase.Listening) { copy(done = "Guitar practice · 8 pm", sinceSave = 0) })
            assertEquals(listOf("Done", "Guitar practice · 8\u00A0pm"), w.words())
        }
        assertEquals("the low row has room for one line", listOf("Guitar practice · 8\u00A0pm"),
            draw(R.layout.widget_slim, live(Phase.Listening) { copy(done = "Guitar practice · 8 pm", sinceSave = 0) }).words())
    }

    @Test fun theBarsFollowTheVoice() {
        val w = draw(R.layout.widget_large, live(Phase.Listening), List(44) { it * 100 })
        val bars = LiveWidget.BARS.mapNotNull { w.findViewById<ImageView>(it) }
        assertEquals(40, bars.size)
        assertEquals("the newest on the right", 4_300, bars.last().drawable.level)
    }

    @Test fun withReducedMotionNothingMoves() {
        for (size in sizes) for (phase in Phase.entries) {
            val face = if (phase == Phase.Ready || phase == Phase.Done) WidgetFace.of(Seen(false, phase)) else live(phase)
            val w = draw(size, face, moving = false)
            for (id in listOf(R.id.ring_rest, R.id.ring_speaking, R.id.ring_done, R.id.dots, R.id.veil)) assertFalse("$phase", w.has(id))
        }
    }

    @Test fun aWaveStepIsSmallAndSendsNoPictures() {
        for (views in listOf(LiveWidget.step(context, R.layout.widget_wide, List(44) { 5_000 }), LiveWidget.layout(context, R.layout.widget_wide, live(Phase.Speaking), List(44) { 0 }, true))) {
            val p = android.os.Parcel.obtain()
            views.writeToParcel(p, 0)
            assertTrue("${p.dataSize()} bytes", p.dataSize() < 16_000)
            p.recycle()
        }
    }

    @Test fun beforeSetupTheTapOpensMeruAndTheButtonCannotTurnRed() {
        val w = LiveWidget.layout(context, R.layout.widget_large, rest, emptyList(), true, setup = true).apply(context, FrameLayout(context))
        assertTrue(w.has(R.id.setup))
        assertEquals("Call Meru", w.findViewById<View>(R.id.setup).contentDescription)
        assertFalse(draw(R.layout.widget_large, rest).has(R.id.setup))
        assertNull(draw(R.layout.widget_large, rest).findViewById<View>(R.id.setup).contentDescription)
    }

    @Test fun eachSizeGetsTheLargestLayoutThatFits() {
        assertEquals(R.layout.widget_large, LiveWidget.sizeFor(264f, 196f))
        assertEquals(R.layout.widget_wide, LiveWidget.sizeFor(352f, 92f))
        assertEquals(R.layout.widget_wide, LiveWidget.sizeFor(264f, 120f))
        assertEquals(R.layout.widget_slim, LiveWidget.sizeFor(352f, 60f))
        assertEquals(R.layout.widget_square, LiveWidget.sizeFor(164f, 164f))
        assertEquals(R.layout.widget_compact, LiveWidget.sizeFor(84f, 84f))
        assertEquals(R.layout.widget_compact, LiveWidget.sizeFor(40f, 40f))
    }

    /** A save that failed must never look like an ordinary wave. */
    @Test fun badNewsInTheMiddleOfACallIsReadableInEverySize() {
        val failed = "That didn’t save. Say it another way."
        val full = WidgetFace.of(Seen(true, Phase.Connecting, heard = true, overflow = true))
        for (size in sizes - R.layout.widget_compact) {
            assertTrue(failed.trimEnd('.') in draw(size, live(Phase.Listening) { copy(error = failed) }).words())
            assertTrue(full.hint in draw(size, full).words())
        }
    }

    @Test fun whenNothingMovesEveryStateHasWords() {
        for (size in sizes - R.layout.widget_compact) for (phase in Phase.entries - Phase.Ready - Phase.Done)
            assertTrue("$phase", draw(size, live(phase), moving = false).words().isNotEmpty())
    }

    @Test fun theSmallestShowsOneSignAtATime() {
        val over = WidgetFace.of(Seen(false, Phase.Done, done = "Lunch", sinceSave = 0))
        assertFalse(draw(R.layout.widget_compact, over).has(R.id.tick))
    }

    /** The home screen glides from one step to the next: jumping a whole bar at a time looks like shaking. */
    @Config(shadows = [RealAnimator::class])
    @Test fun aStepOfTheWaveStartsWhereTheLastOneStoodAndGlides() {
        for (size in sizes - R.layout.widget_compact) {
            val levels = List(Wave.BARS) { 700 + it * 100 }
            val view = LiveWidget.layout(context, size, live(Phase.Listening), levels, moving = true).apply(context, android.widget.FrameLayout(context))
            val row = view.findViewById<android.view.ViewGroup>(R.id.bars)
            LiveWidget.step(context, size, levels).reapply(context, view)
            val glide = row.animation as android.view.animation.TranslateAnimation
            assertEquals("as long as a step", LiveService.STEP, glide.duration)
            assertTrue("at one speed", glide.interpolator is android.view.animation.LinearInterpolator)
            val bars = row.childCount
            glide.initialize(bars * 10, 60, bars * 10, 60)
            val at = { ms: Long -> android.view.animation.Transformation().also { glide.startTime = 1; glide.getTransformation(1 + ms, it) }.matrix.let { m -> FloatArray(9).also(m::getValues)[2] } }
            assertEquals("one bar to the right, so it looks like before", 10f, at(0), .05f)
            assertEquals("half way", 5f, at(LiveService.STEP / 2), .1f)
        }
    }
}

/** Robolectric's own stand-in only remembers the number; this one leaves Android's real code in place. */
@org.robolectric.annotation.Implements(android.widget.ViewAnimator::class)
class RealAnimator : org.robolectric.shadows.ShadowViewGroup()
