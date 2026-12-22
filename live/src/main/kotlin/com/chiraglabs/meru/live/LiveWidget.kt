package com.chiraglabs.meru.live

import android.Manifest
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import kotlin.math.PI

/** What the widget shows: the ring's mood and the words with it. */
internal enum class WidgetLook(val phase: Phase, val label: String, val live: Boolean = true, val level: Float = 0f, val cream: Boolean = false) {
    Idle(Phase.Ready, "Talk to Meru", live = false),
    Connecting(Phase.Connecting, "Connecting…"),
    Listening(Phase.Listening, "Listening"),
    /** You are talking: the ring turns cream and swells, as in the app. */
    Hearing(Phase.Listening, "Hearing you", level = .8f, cream = true),
    Working(Phase.Working, "Working…"),
    Speaking(Phase.Speaking, "Meru is speaking"),
    Asking(Phase.Asking, "Your turn"),
    Muted(Phase.Muted, "Mic off"),
    /** Over, with nothing changed. */
    Done(Phase.Done, "Session ended", live = false),
    /** What you said is done: a green ring, a tick and what was saved. */
    Saved(Phase.Done, "Done"),
    /** It ended because something went wrong; the line says what. */
    Failed(Phase.Muted, "Stopped", live = false);

    companion object {
        fun of(call: LiveCall): WidgetLook = when (call.phase) {
            Phase.Ready -> Idle
            Phase.Connecting -> Connecting
            Phase.Listening, Phase.Asking -> if (call.hearingYou()) Hearing else if (call.phase == Phase.Asking) Asking else Listening
            Phase.Working -> Working
            Phase.Speaking -> Speaking
            Phase.Muted -> Muted
            Phase.Done -> Done
        }

        /**
         * A save stays on the widget until you say the next thing: a loud place alone doesn't
         * take the tick away. A question comes first, and with Talk back on the tick gives way
         * to Meru speaking.
         */
        fun shown(base: WidgetLook, phase: Phase, done: Boolean, sinceSave: Long): WidgetLook = when {
            !done || phase == Phase.Asking -> base
            base == Listening || base == Hearing -> Saved
            (base == Working || base == Speaking) && sinceSave < TICK -> Saved
            else -> base
        }

        private const val TICK = 2_400L
    }
}

/**
 * Tap to talk, tap again to end, without opening the app: the tap starts [LiveService] directly.
 * Until setup is done (keys, microphone) the tap opens the app instead. A widget can't sense a
 * press and hold (the launcher takes long presses), so hold-to-talk is in the app only.
 * The ring moves: a flipper of frames drawn by the app's own ring, coloured by what's happening.
 * It shows what was saved, never what was said.
 */
class LiveWidget : AppWidgetProvider() {
    companion object {
        const val TALK = "com.chiraglabs.meru.live.TALK"
        const val TYPE = "com.chiraglabs.meru.live.TYPE"
        /**
         * 48 frames at 30 fps keep the ring's motion smooth without a visible step between
         * frames. 158 px frames stay inside the ~4.9 MB launcher budget for one look, and stay
         * soft like the ring's glow; the ring has no small text to lose.
         */
        private const val SIDE = 158
        private const val FRAMES = 48
        private val CREAM = 0xfffaf6f0.toInt()
        private val MINT = 0xff9ff2cf.toInt()

        /** Two looks kept drawn (resting and the current one); each is about 4.8 MB. */
        private val drawn = object : LinkedHashMap<WidgetLook, List<Bitmap>>(8, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<WidgetLook, List<Bitmap>>) = size > 2
        }

        /** Redraw at rest (after setup changes, a finished session, or the launcher asking). */
        fun refresh(context: Context) = show(context, WidgetLook.Idle)

        /**
         * One seamless loop of the ring, one ring in every frame. The renderer snaps its
         * time-dependent waves to whole cycles per loop, so the last frame runs straight into
         * the first, never rewinding or cross-fading two rings (18 Dec 2026).
         */
        internal fun frames(look: WidgetLook): List<Bitmap> {
            synchronized(drawn) { drawn[look] }?.let { return it }
            val loop = drawLoop(look)
            return synchronized(drawn) { drawn.getOrPut(look) { loop } }
        }

        private fun drawLoop(look: WidgetLook): List<Bitmap> {
            val ring = RingRenderer()
            val cream = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(.22f) })
            }
            val scratch = if (look.cream) Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888) else null
            val check = if (look == WidgetLook.Saved) {
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    strokeWidth = SIDE * .055f
                    color = 0xffeafff4.toInt()
                }
            } else null
            val checkPath = if (check == null) null else Path().apply {
                moveTo(SIDE * .35f, SIDE * .52f)
                lineTo(SIDE * .46f, SIDE * .63f)
                lineTo(SIDE * .66f, SIDE * .38f)
            }
            return List(FRAMES) { k ->
                val angle = (2 * PI * k / FRAMES).toFloat()
                val frame = if (scratch == null) {
                    Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888).also {
                        val c = Canvas(it)
                        ring.drawLoop(c, SIDE.toFloat(), look.phase, look.level, angle)
                        if (check != null && checkPath != null) c.drawPath(checkPath, check)
                    }
                } else {
                    scratch.eraseColor(0)
                    ring.drawLoop(Canvas(scratch), SIDE.toFloat(), look.phase, look.level, angle)
                    Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888).also {
                        Canvas(it).drawBitmap(scratch, 0f, 0f, cream)
                    }
                }
                frame.asShared()
            }
        }

        internal fun pinned(context: Context) = AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, LiveWidget::class.java)).isNotEmpty()

        /** One size of the widget, as the home screen will draw it. [line]: what was saved, or what went wrong. */
        internal fun layout(context: Context, size: Int, look: WidgetLook, line: String?, animate: Boolean, tap: PendingIntent? = null) =
            RemoteViews(context.packageName, size).apply {
                val loop = frames(look)
                removeAllViews(R.id.ring)
                // At rest it turns slower, so it's clearly not listening.
                setInt(R.id.ring, "setFlipInterval", if (look == WidgetLook.Idle) 50 else 33)
                (if (animate) loop else loop.take(1)).forEach { picture ->
                    addView(R.id.ring, RemoteViews(context.packageName, R.layout.widget_frame).apply { setImageViewBitmap(R.id.frame, picture) })
                }
                if (tap != null) setOnClickPendingIntent(R.id.talk, tap)
                val said = listOfNotNull(look.label, line?.trimEnd('.')).joinToString(". ")
                setContentDescription(R.id.talk, when {
                    look.live -> "$said. ${context.getString(R.string.tap_to_end)}."
                    look == WidgetLook.Idle -> context.getString(R.string.talk)
                    else -> "$said. ${context.getString(R.string.talk)}"
                })
                if (size == R.layout.widget_compact) return@apply
                val hint = line ?: if (look.live) context.getString(R.string.tap_to_end) else null
                setTextViewText(R.id.label, look.label)
                setTextColor(R.id.label, if (look == WidgetLook.Saved) MINT else CREAM)
                // "1 pm" stays on one line.
                setTextViewText(R.id.hint, hint.orEmpty().replace(Regex("(\\d) ([ap]m)\\b"), "$1\u00A0$2"))
                setViewVisibility(R.id.hint, if (hint == null) View.GONE else View.VISIBLE)
                if (size != R.layout.widget_square) setImageViewResource(R.id.act, if (look.live) R.drawable.widget_stop else R.drawable.widget_mic)
            }

        @Synchronized
        internal fun show(context: Context, look: WidgetLook, line: String? = null) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, LiveWidget::class.java))
            if (ids.isEmpty()) return
            val prefs = context.getSharedPreferences("meru_live", 0)
            val ready = LiveSettings.load(prefs).accepted && prefs.contains("sealed.key") &&
                context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val tap = if (ready) PendingIntent.getForegroundService(context, 2, LiveService.intent(context, LiveService.TOGGLE), flags)
            else PendingIntent.getActivity(
                context, 0, LiveHost.open(context, TALK).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), flags,
            )
            fun views(animate: Boolean) = RemoteViews(mapOf(
                SizeF(80f, 44f) to R.layout.widget_compact,
                SizeF(105f, 112f) to R.layout.widget_square,
                SizeF(200f, 48f) to R.layout.widget_wide,
                SizeF(210f, 112f) to R.layout.widget_large,
            ).mapValues { (_, size) -> layout(context, size, look, line, animate, tap) })
            // If a launcher refuses that many pictures, show a still ring rather than nothing.
            runCatching { manager.updateAppWidget(ids, views(true)) }
                .onFailure { TestLog.d("widget frames refused: ${it.message}"); runCatching { manager.updateAppWidget(ids, views(false)) } }
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val call = Live.call(context)
        if (!call.active) refresh(context)
    }
}
