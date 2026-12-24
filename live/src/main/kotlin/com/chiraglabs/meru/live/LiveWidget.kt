package com.chiraglabs.meru.live

import android.Manifest
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.provider.Settings
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews

/**
 * A call with Meru on the home screen: the button calls and hangs up, without opening the app.
 * The home screen turns the button red by itself, before Meru has even started. Until setup is
 * done (key, microphone) the button opens the app instead.
 *
 * Nothing here sends a picture. The ring, the dots and the light are animations stored in the app
 * that the home screen plays; the wave is a row of bars, and a step of it is a few numbers.
 * It shows what was saved or asked, never what you said.
 */
class LiveWidget : AppWidgetProvider() {
    companion object {
        const val TALK = "com.chiraglabs.meru.live.TALK"
        const val TYPE = "com.chiraglabs.meru.live.TYPE"
        private val CREAM = 0xfffaf6f0.toInt()
        private val MINT = 0xff9ff2cf.toInt()
        private val SAFFRON = 0xfff5b25f.toInt()
        private val HINT = 0xffd8cbbb.toInt()
        private val REST = WidgetFace(WidgetLook.Idle, live = false)

        /** The smallest space each layout needs, in dp. */
        private val NEEDS = mapOf(
            R.layout.widget_compact to SizeF(40f, 40f),
            R.layout.widget_square to SizeF(105f, 112f),
            R.layout.widget_slim to SizeF(200f, 44f),
            R.layout.widget_wide to SizeF(200f, 78f),
            R.layout.widget_large to SizeF(200f, 140f),
        )

        /** Every bar a layout can have, from the left. */
        internal val BARS = intArrayOf(
            R.id.bar0, R.id.bar1, R.id.bar2, R.id.bar3, R.id.bar4, R.id.bar5, R.id.bar6, R.id.bar7, R.id.bar8, R.id.bar9, R.id.bar10,
            R.id.bar11, R.id.bar12, R.id.bar13, R.id.bar14, R.id.bar15, R.id.bar16, R.id.bar17, R.id.bar18, R.id.bar19, R.id.bar20, R.id.bar21,
            R.id.bar22, R.id.bar23, R.id.bar24, R.id.bar25, R.id.bar26, R.id.bar27, R.id.bar28, R.id.bar29, R.id.bar30, R.id.bar31, R.id.bar32,
            R.id.bar33, R.id.bar34, R.id.bar35, R.id.bar36, R.id.bar37, R.id.bar38, R.id.bar39, R.id.bar40, R.id.bar41, R.id.bar42, R.id.bar43,
        ).toList()

        private fun barsIn(size: Int) = when (size) {
            R.layout.widget_wide, R.layout.widget_slim -> 44
            R.layout.widget_large -> 40
            R.layout.widget_square -> 24
            else -> 0
        }

        /** What a call shows now, for a home screen that asks in the middle of it. Null: no call. */
        private var now: Pair<WidgetFace, List<Int>>? = null
        /** The layout each widget was last sent: a step of the wave only fits the same one. */
        private val sent = mutableMapOf<Int, Int>()

        /** The one that fits best, chosen the way the home screen chooses. */
        internal fun sizeFor(width: Float, height: Float): Int = NEEDS.entries
            .filter { (_, s) -> s.width <= width + 1 && s.height <= height + 1 }
            .minByOrNull { (_, s) -> (width - s.width).let { it * it } + (height - s.height).let { it * it } }
            ?.key ?: R.layout.widget_compact

        /** Whether the phone lets things move. */
        internal fun moving(context: Context) =
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

        /** Draws it as it is: a call if there is one, else at rest. */
        @Synchronized
        fun refresh(context: Context) = now.let { draw(context, it?.first ?: REST, it?.second.orEmpty()) }

        /** The call is over and has nothing more to show. */
        @Synchronized
        internal fun rest(context: Context) { now = null; draw(context, REST, emptyList()) }

        @Synchronized
        internal fun show(context: Context, face: WidgetFace, levels: List<Int>) { now = face to levels; draw(context, face, levels) }

        /** One step of the wave. */
        @Synchronized
        internal fun wave(context: Context, levels: List<Int>) {
            now = (now ?: return).first to levels
            val manager = AppWidgetManager.getInstance(context)
            for ((size, ids) in sent.keys.groupBy { sent.getValue(it) }) {
                if (barsIn(size) > 0) manager.partiallyUpdateAppWidget(ids.toIntArray(), step(context, size, levels))
            }
        }

        private fun draw(context: Context, face: WidgetFace, levels: List<Int>) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, LiveWidget::class.java))
            sent.clear()
            if (ids.isEmpty()) return
            val prefs = context.getSharedPreferences("meru_live", 0)
            val setup = !(LiveSettings.load(prefs).accepted && prefs.contains("sealed.key") &&
                context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            val moves = moving(context)
            fun views(size: Int) = layout(context, size, face, levels, moves, setup && !face.live)
            // At rest the home screen picks the layout itself, also while you resize it.
            if (now == null) manager.updateAppWidget(ids, RemoteViews(NEEDS.entries.associate { (size, needs) -> needs to views(size) }))
            else for (id in ids) {
                val size = sizeOf(context, manager.getAppWidgetOptions(id))
                sent[id] = size
                manager.updateAppWidget(id, views(size))
            }
        }

        private fun sizeOf(context: Context, options: Bundle): Int {
            val upright = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
            @Suppress("DEPRECATION")
            val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty()
            val size = if (upright) sizes.minByOrNull { it.width } else sizes.maxByOrNull { it.width }
            if (size != null) return sizeFor(size.width, size.height)
            fun dp(key: String) = options.getInt(key).toFloat()
            val width = dp(if (upright) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)
            val height = dp(if (upright) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
            return if (width > 0 && height > 0) sizeFor(width, height) else R.layout.widget_square
        }

        private fun tap(context: Context, action: String, code: Int) = RemoteViews.RemoteResponse.fromPendingIntent(
            PendingIntent.getForegroundService(context, code, LiveService.intent(context, action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
        )

        /**
         * The bars alone, each one place further, and the row glides there from where it stood. "Showing" the
         * flipper's only row again is what starts that glide, and the home screen draws it at its own pace.
         */
        internal fun step(context: Context, size: Int, levels: List<Int>) =
            RemoteViews(context.packageName, size).apply { bars(size, levels); setDisplayedChild(R.id.glide, 0) }

        private fun RemoteViews.bars(size: Int, levels: List<Int>) =
            levels.takeLast(barsIn(size)).forEachIndexed { i, level -> setInt(BARS[i], "setImageLevel", level) }

        private fun RemoteViews.shown(id: Int, yes: Boolean) = setViewVisibility(id, if (yes) View.VISIBLE else View.GONE)

        private fun RemoteViews.words(id: Int, text: String?, color: Int) {
            // "1 pm" stays on one line.
            setTextViewText(id, text.orEmpty().replace(Regex("(\\d) ([ap]m)\\b"), "$1\u00A0$2"))
            setTextColor(id, color)
            shown(id, !text.isNullOrEmpty())
        }

        /** One size of the widget. [setup]: there is no key or microphone yet, so the button opens Meru and can't turn red. */
        internal fun layout(context: Context, size: Int, face: WidgetFace, levels: List<Int>, moving: Boolean, setup: Boolean = false) =
            RemoteViews(context.packageName, size).apply {
                val look = face.look
                val small = size == R.layout.widget_compact
                val row = size == R.layout.widget_wide || size == R.layout.widget_slim
                // Two short lines instead of a ring, where there is no room for both.
                val boxed = size == R.layout.widget_square && (look == WidgetLook.Saved || face.told || look == WidgetLook.Failed && face.label == look.label)
                // The low row has no words beside the wave: words alone when there is news, or when nothing moves.
                val spelled = size == R.layout.widget_slim && look.yours && (face.told || !moving)
                val waves = look.yours && !boxed && !spelled

                setCompoundButtonChecked(R.id.call, face.live)
                setContentDescription(R.id.call, context.getString(if (face.live) R.string.end_call else R.string.call_meru))
                // Both taps of a fast double tap were on a button that says call, so both ask for a call.
                setOnCheckedChangeResponse(R.id.call, if (face.live) tap(context, LiveService.HANG_UP, 5) else tap(context, LiveService.CALL, 4))
                shown(R.id.call, !setup)
                shown(R.id.setup, setup)
                if (setup) {
                    setImageViewResource(R.id.setup, if (small) R.drawable.widget_call_bare else R.drawable.widget_call_start)
                    setContentDescription(R.id.setup, context.getString(R.string.call_meru))
                    setOnClickPendingIntent(R.id.setup, PendingIntent.getActivity(
                        context, 0, LiveHost.open(context, TALK).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ))
                }

                val ring = when (look) {
                    WidgetLook.Idle -> R.id.ring_rest
                    WidgetLook.Speaking -> R.id.ring_speaking
                    WidgetLook.Saved -> R.id.ring_done
                    else -> R.id.ring_still
                }.takeIf { moving } ?: R.id.ring_still
                shown(R.id.rings, !look.yours && !boxed && !(small && face.live))
                for (id in intArrayOf(R.id.ring_rest, R.id.ring_speaking, R.id.ring_done, R.id.ring_still)) shown(id, id == ring)
                if (ring == R.id.ring_still) setImageViewResource(ring, when (look) {
                    WidgetLook.Idle -> R.drawable.ring_rest_still
                    WidgetLook.Speaking -> R.drawable.ring_speaking_still
                    WidgetLook.Saved -> R.drawable.ring_done_still
                    else -> R.drawable.ring_off_still
                })
                // In the smallest one the phone is in that place.
                shown(R.id.tick, look == WidgetLook.Saved && !small)
                if (small) return@apply

                val dots = look == WidgetLook.Calling && moving
                if (row) { shown(R.id.yours, waves); shown(R.id.merus, !waves) } else shown(R.id.wave, waves)
                shown(R.id.bars, look.yours && !dots)
                shown(R.id.dots, dots)
                shown(R.id.veil, look == WidgetLook.Working && moving)
                bars(size, levels)

                val color = when (look) { WidgetLook.Saved -> MINT; WidgetLook.Asking -> SAFFRON; else -> CREAM }
                when (size) {
                    R.layout.widget_large -> { words(R.id.label, face.label, color); words(R.id.hint, face.hint, HINT) }
                    R.layout.widget_wide -> {
                        words(R.id.label, face.label, color); words(R.id.hint, face.hint, HINT)
                        words(R.id.label2, face.label, color); words(R.id.hint2, face.hint, HINT)
                    }
                    R.layout.widget_slim -> words(R.id.line, face.hint.takeIf { look == WidgetLook.Saved || face.told || look == WidgetLook.Failed && face.label == look.label } ?: face.label, CREAM)
                    R.layout.widget_square -> {
                        shown(R.id.saved, boxed)
                        words(R.id.label2, face.label, color)
                        words(R.id.hint2, face.hint, CREAM)
                        words(R.id.label, face.label.takeUnless { boxed || look == WidgetLook.Working && moving }, color)
                    }
                }
            }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = refresh(context)
}
