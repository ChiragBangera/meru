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
import android.widget.RemoteViews
import kotlin.math.PI

/** What the widget shows: the ring's mood and the words under it. */
internal enum class WidgetLook(val phase: Phase, val level: Float, val cream: Boolean) {
    Idle(Phase.Ready, 0f, false),
    Connecting(Phase.Connecting, 0f, false),
    Listening(Phase.Listening, 0f, false),
    /** You are talking: the ring turns cream and swells, as in the app. */
    Hearing(Phase.Listening, .8f, true),
    Working(Phase.Working, 0f, false),
    Speaking(Phase.Speaking, 0f, false),
    Asking(Phase.Asking, 0f, false),
    Muted(Phase.Muted, 0f, false),
    Done(Phase.Done, 0f, false),
    /** A change just landed in a live session: a brief green ring and Done. */
    Saved(Phase.Done, 0f, false);

    fun label(saved: Int) = when (this) {
        Idle -> "Talk to Meru"
        Connecting -> "Connecting…"
        Listening -> "Listening"
        Hearing -> "Hearing you"
        Working -> "Working…"
        Speaking -> "Meru is speaking"
        Asking -> "Your turn"
        Muted -> "Mic off"
        Saved -> "Done"
        Done -> when (saved) { 0 -> "Session ended"; 1 -> "1 change saved"; else -> "$saved changes saved" }
    }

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
    }
}

/**
 * Tap to talk, tap again to end, without opening the app: the tap starts [LiveService] directly.
 * Until setup is done (keys, microphone) the tap opens the app instead. A widget can't sense a
 * press and hold (the launcher takes long presses), so hold-to-talk is in the app only.
 * The ring moves: a flipper of frames drawn by the app's own ring, coloured by what's happening.
 * It never shows what was said.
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
        private val SUMMARY = 0xfffff9f3.toInt()
        private val MINT = 0xff9ff2cf.toInt()

        /** Two looks kept drawn (resting and the current one); each is about 4.8 MB. */
        private val drawn = object : LinkedHashMap<WidgetLook, List<Bitmap>>(8, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<WidgetLook, List<Bitmap>>) = size > 2
        }

        fun updateCount(context: Context, count: Int, refreshNow: Boolean) {
            context.getSharedPreferences("meru_live", 0).edit().putInt("widget_count", count).apply()
            if (refreshNow) refresh(context)
        }

        /** Redraw at rest (after setup changes, a finished session, or the launcher asking). */
        fun refresh(context: Context) = show(context, WidgetLook.Idle, -1)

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

        /** Idle uses its own slower, still smooth flip (50 ms instead of 33 ms): clearly at rest, not listening. */
        internal fun idleLayout(base: Int) = when (base) {
            R.layout.widget_compact -> R.layout.widget_idle_compact
            R.layout.widget_square -> R.layout.widget_idle_square
            R.layout.widget_wide -> R.layout.widget_idle_wide
            R.layout.widget_large -> R.layout.widget_idle_large
            else -> base
        }

        @Synchronized
        internal fun show(context: Context, look: WidgetLook, saved: Int) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, LiveWidget::class.java))
            if (ids.isEmpty()) return
            val prefs = context.getSharedPreferences("meru_live", 0)
            val count = if (saved >= 0) saved else prefs.getInt("widget_count", -1)
            val ready = LiveSettings.load(prefs).accepted && prefs.contains("sealed.key") &&
                context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            fun open(action: String): PendingIntent {
                val intent = Intent(action).setComponent(ComponentName(context, "com.chiraglabs.meru.live.WidgetEntry"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            }
            val tap = if (ready) PendingIntent.getForegroundService(context, 2, LiveService.intent(context, LiveService.TOGGLE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) else open(TALK)
            val loop = frames(look)
            val resting = look == WidgetLook.Idle
            val ended = look == WidgetLook.Done
            val savedNow = look == WidgetLook.Saved
            fun layout(resource: Int, animate: Boolean) = RemoteViews(
                context.packageName, if (resting) idleLayout(resource) else resource,
            ).apply {
                removeAllViews(R.id.ring)
                (if (animate) loop else loop.take(1)).forEach { picture ->
                    addView(R.id.ring, RemoteViews(context.packageName, R.layout.widget_frame).apply { setImageViewBitmap(R.id.frame, picture) })
                }
                setOnClickPendingIntent(R.id.talk, tap)
                setContentDescription(R.id.talk, when {
                    resting || ended -> context.getString(R.string.talk)
                    savedNow -> "Done. Tap to end."
                    else -> "${look.label(count)}. Tap to end."
                })
                when (resource) {
                    R.layout.widget_large -> {
                        setTextViewText(R.id.label, when {
                            resting || ended -> context.getString(R.string.talk)
                            savedNow -> ""
                            else -> "Tap to end"
                        })
                        if (!resting) {
                            setTextViewText(R.id.last, context.getString(R.string.live_name))
                            setTextViewText(R.id.summary, look.label(count))
                            setTextColor(R.id.summary, if (savedNow) MINT else SUMMARY)
                        } else if (count >= 0) {
                            setTextViewText(R.id.last, context.getString(R.string.last_session))
                            setTextViewText(R.id.summary, context.resources.getQuantityString(R.plurals.saved_changes, count, count))
                        }
                    }
                    R.layout.widget_compact -> Unit
                    else -> {
                        setTextViewText(R.id.label, if (resting) context.getString(R.string.talk) else look.label(count))
                        setTextColor(R.id.label, if (savedNow) MINT else CREAM)
                    }
                }
            }
            fun views(animate: Boolean) = RemoteViews(mapOf(
                SizeF(80f, 44f) to layout(R.layout.widget_compact, animate),
                SizeF(105f, 112f) to layout(R.layout.widget_square, animate),
                SizeF(238f, 48f) to layout(R.layout.widget_wide, animate),
                SizeF(238f, 112f) to layout(R.layout.widget_large, animate),
            ))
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
