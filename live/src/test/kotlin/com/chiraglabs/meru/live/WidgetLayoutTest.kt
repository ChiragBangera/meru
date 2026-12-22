package com.chiraglabs.meru.live

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.ViewFlipper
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

/** Tap it, say it, see the tick: what each size of the widget says, as the home screen draws it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetLayoutTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val withWords = listOf(R.layout.widget_square, R.layout.widget_wide, R.layout.widget_large)

    private fun draw(size: Int, look: WidgetLook, line: String? = null): View =
        LiveWidget.layout(context, size, look, line, animate = false).apply(context, FrameLayout(context))

    private fun View.text(id: Int) = findViewById<TextView>(id).takeIf { it.visibility == View.VISIBLE }?.text?.toString()

    @Test fun aSaveShowsDoneAndWhatWasSaved() {
        for (size in withWords) {
            val widget = draw(size, WidgetLook.Saved, "Lunch checked off at 13:00")
            assertEquals("Done", widget.text(R.id.label))
            assertEquals("Lunch checked off at 13:00", widget.text(R.id.hint))
            assertEquals("Done. Lunch checked off at 13:00. Tap to end.", widget.findViewById<View>(R.id.talk).contentDescription)
        }
    }

    @Test fun aTimeIsNeverSplitOverTwoLines() {
        val hint = draw(R.layout.widget_square, WidgetLook.Saved, "Lunch checked off at 1 pm").text(R.id.hint)
        assertEquals("Lunch checked off at 1\u00A0pm", hint)
    }

    @Test fun atRestItOnlyInvitesYouToTalk() {
        for (size in withWords) {
            val widget = draw(size, WidgetLook.Idle)
            assertEquals("Talk to Meru", widget.text(R.id.label))
            assertNull(widget.text(R.id.hint))
            assertEquals("Talk to Meru", widget.findViewById<View>(R.id.talk).contentDescription)
        }
    }

    @Test fun whileItListensItSaysHowToEnd() {
        for (size in withWords) {
            val widget = draw(size, WidgetLook.Listening)
            assertEquals("Listening", widget.text(R.id.label))
            assertEquals("Tap to end", widget.text(R.id.hint))
        }
    }

    @Test fun aSessionThatFailedSaysWhy() {
        val widget = draw(R.layout.widget_square, WidgetLook.Failed, "No internet.")
        assertEquals("Stopped", widget.text(R.id.label))
        assertEquals("No internet.", widget.text(R.id.hint))
        assertEquals("a tap starts again", "Stopped. No internet. Talk to Meru", widget.findViewById<View>(R.id.talk).contentDescription)
    }

    @Test fun theSmallestIsTheRingAloneAndStillSpeaksToAScreenReader() {
        val widget = draw(R.layout.widget_compact, WidgetLook.Listening)
        assertNull(widget.findViewById<View>(R.id.label))
        assertEquals("Listening. Tap to end.", widget.findViewById<View>(R.id.talk).contentDescription)
    }

    @Test fun atRestTheRingTurnsSlower() {
        fun pace(look: WidgetLook) = draw(R.layout.widget_square, look).findViewById<ViewFlipper>(R.id.ring).flipInterval
        assertEquals(50, pace(WidgetLook.Idle))
        assertEquals(33, pace(WidgetLook.Listening))
    }

    /** A train is loud: noise alone must not take the tick off the widget. */
    @Test fun theTickStaysUntilYouSaySomethingNew() {
        assertEquals(WidgetLook.Saved, WidgetLook.shown(WidgetLook.Listening, Phase.Listening, done = true, sinceSave = 4_000))
        assertEquals(WidgetLook.Saved, WidgetLook.shown(WidgetLook.Hearing, Phase.Listening, done = true, sinceSave = 4_000))
        assertEquals(WidgetLook.Hearing, WidgetLook.shown(WidgetLook.Hearing, Phase.Listening, done = false, sinceSave = 4_000))
    }

    @Test fun aQuestionComesBeforeTheTick() {
        assertEquals(WidgetLook.Asking, WidgetLook.shown(WidgetLook.Asking, Phase.Asking, done = true, sinceSave = 100))
        assertEquals(WidgetLook.Hearing, WidgetLook.shown(WidgetLook.Hearing, Phase.Asking, done = true, sinceSave = 100))
    }

    @Test fun withTalkBackOnTheTickShowsThenMeruSpeaks() {
        assertEquals(WidgetLook.Saved, WidgetLook.shown(WidgetLook.Speaking, Phase.Speaking, done = true, sinceSave = 2_000))
        assertEquals(WidgetLook.Speaking, WidgetLook.shown(WidgetLook.Speaking, Phase.Speaking, done = true, sinceSave = 2_500))
    }

    @Test fun onlyWhatIsStillRunningCanBeEnded() {
        assertTrue(WidgetLook.Saved.live)
        assertFalse(WidgetLook.Idle.live)
        assertFalse(WidgetLook.Done.live)
        assertFalse(WidgetLook.Failed.live)
    }
}
