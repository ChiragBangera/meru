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
import android.util.SizeF
import android.widget.RemoteViews

/** What the widget shows: the ring's mood and the words under it. */
internal enum class WidgetLook(val phase: Phase, val level: Float, val cream: Boolean, val pace: Float, val rank: Int) {
    Idle(Phase.Listening, 0f, false, 1f, 0),
    Connecting(Phase.Connecting, 0f, false, 1f, 1),
    Listening(Phase.Listening, 0f, false, 1f, 1),
    /** You are talking: the ring turns cream and swells, as in the app. */
    Hearing(Phase.Listening, .8f, true, 1.3f, 3),
    Working(Phase.Working, 0f, false, 1f, 2),
    Speaking(Phase.Speaking, 0f, false, 1f, 2),
    Asking(Phase.Asking, 0f, false, 1f, 2),
    Muted(Phase.Muted, 0f, false, 1f, 1),
    Done(Phase.Done, 0f, false, 1f, 2);

    fun label(saved: Int) = when (this) {
        Idle -> "Talk to Meru"
        Connecting -> "Connecting…"
        Listening -> "Listening"
        Hearing -> "Hearing you"
        Working -> "Working…"
        Speaking -> "Meru is speaking"
        Asking -> "Your turn"
        Muted -> "Mic off"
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
        /** Frames are drawn this many pixels square: sharp at the size a 3×2 widget gives the ring. */
        private const val SIDE = 224
        private const val FRAMES = 24
        /** Seconds of the ring's own time between frames: enough that the swirl is seen moving (17 Dec 2026). */
        private const val STEP = .08f

        /** Two looks kept drawn (resting and the current one); each is about 4.8 MB. */
        private val drawn = object : LinkedHashMap<WidgetLook, List<Bitmap>>(8, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<WidgetLook, List<Bitmap>>) = size > 2
        }

        fun updateCount(context: Context, count: Int) {
            context.getSharedPreferences("meru_live", 0).edit().putInt("widget_count", count).apply()
            refresh(context)
        }

        /** Redraw at rest (after setup changes, a finished session, or the launcher asking). */
        fun refresh(context: Context) = show(context, WidgetLook.Idle, -1)

        /**
         * One seamless loop of the ring. The ring's motion never repeats exactly, so each frame
         * mixes the ring at two moments one loop apart: frame k is (1 − k/N) of the later one
         * plus k/N of the earlier one. Frame N would be exactly frame 0 again, so the flip-book
         * runs straight on from its last frame to its first, never rewinding (17 Dec 2026).
         */
        private fun frames(look: WidgetLook): List<Bitmap> = drawn.getOrPut(look) {
            val step = STEP * look.pace
            val later = RingRenderer()
            val earlier = RingRenderer()
            val a = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
            val b = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
            // Settle both into the mood, then put one a whole loop ahead.
            repeat(3) {
                a.eraseColor(0); later.draw(Canvas(a), SIDE.toFloat(), look.phase, look.level, 1f)
                b.eraseColor(0); earlier.draw(Canvas(b), SIDE.toFloat(), look.phase, look.level, 1f)
            }
            a.eraseColor(0); later.draw(Canvas(a), SIDE.toFloat(), look.phase, look.level, step * FRAMES)
            val add = Paint(Paint.FILTER_BITMAP_FLAG).apply { blendMode = android.graphics.BlendMode.PLUS }
            val cream = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(.22f) })
            List(FRAMES) { k ->
                a.eraseColor(0); later.draw(Canvas(a), SIDE.toFloat(), look.phase, look.level, step)
                b.eraseColor(0); earlier.draw(Canvas(b), SIDE.toFloat(), look.phase, look.level, step)
                val w = k.toFloat() / FRAMES
                val frame = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
                val c = Canvas(frame)
                add.colorFilter = if (look.cream) cream else null
                add.alpha = Math.round(255 * (1 - w)); c.drawBitmap(a, 0f, 0f, add)
                add.alpha = Math.round(255 * w); c.drawBitmap(b, 0f, 0f, add)
                frame
            }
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
            fun layout(resource: Int, animate: Boolean) = RemoteViews(context.packageName, resource).apply {
                removeAllViews(R.id.ring)
                (if (animate) loop else loop.take(1)).forEach { picture ->
                    addView(R.id.ring, RemoteViews(context.packageName, R.layout.widget_frame).apply { setImageViewBitmap(R.id.frame, picture) })
                }
                setOnClickPendingIntent(R.id.talk, tap)
                setContentDescription(R.id.talk, if (resting) context.getString(R.string.talk) else "${look.label(count)}. Tap to end.")
                when (resource) {
                    R.layout.widget_large -> {
                        setTextViewText(R.id.label, if (resting) context.getString(R.string.talk) else "Tap to end")
                        if (!resting) {
                            setTextViewText(R.id.last, context.getString(R.string.live_name))
                            setTextViewText(R.id.summary, look.label(count))
                        } else if (count >= 0) {
                            setTextViewText(R.id.last, context.getString(R.string.last_session))
                            setTextViewText(R.id.summary, context.resources.getQuantityString(R.plurals.saved_changes, count, count))
                        }
                    }
                    R.layout.widget_compact -> Unit
                    else -> setTextViewText(R.id.label, if (resting) context.getString(R.string.talk) else look.label(count))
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
