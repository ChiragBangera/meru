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
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.sin

/** What the widget shows: the ring's mood and the words under it. */
internal enum class WidgetLook(val phase: Phase) {
    Idle(Phase.Ready), Connecting(Phase.Connecting), Listening(Phase.Listening),
    Hearing(Phase.Listening), Working(Phase.Working), Speaking(Phase.Speaking),
    Asking(Phase.Asking), Muted(Phase.Muted), Done(Phase.Done);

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
        private const val SIDE = 160
        private const val FRAMES = 12

        // Six loops and three stills together stay below 8 MB. Keep them across turns.
        private val drawn = ConcurrentHashMap<WidgetLook, List<Bitmap>>()

        fun updateCount(context: Context, count: Int, refreshNow: Boolean) {
            context.getSharedPreferences("meru_live", 0).edit().putInt("widget_count", count).apply()
            if (refreshNow) refresh(context)
        }

        fun refresh(context: Context) = show(context, WidgetLook.Idle, -1)

        // Rasterize the expensive filaments once per state. Only transform that bitmap and
        // paint the voice indicator for each frame. A whole loop costs 1.23 MB in RemoteViews.
        internal fun frames(look: WidgetLook): List<Bitmap> = drawn.computeIfAbsent(look) {
            fun bitmap() = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
            val base = bitmap()
            RingRenderer().draw(Canvas(base), SIDE.toFloat(), look.phase, 0f, 0f)
            if (look in setOf(WidgetLook.Idle, WidgetLook.Done, WidgetLook.Muted)) return@computeIfAbsent listOf(base.asShared())

            val hearing = look == WidgetLook.Hearing
            val mic = hearing || look == WidgetLook.Listening || look == WidgetLook.Asking
            val ring = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                if (hearing) colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(.22f) })
            }
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = when (look) {
                    WidgetLook.Asking -> 0xffedbcff.toInt()
                    WidgetLook.Hearing -> 0xfffff8ea.toInt()
                    else -> 0xffffc779.toInt()
                }
            }
            val mid = SIDE / 2f
            List(FRAMES) { k ->
                val t = (2 * PI * k / FRAMES).toFloat()
                val frame = bitmap()
                val c = Canvas(frame)
                c.translate(mid, mid)
                c.save()
                val scale = when (look) {
                    WidgetLook.Hearing -> 1.09f + .055f * sin(2 * t)
                    WidgetLook.Speaking -> 1f + .08f * sin(2 * t)
                    else -> 1f + .035f * sin(t)
                }
                c.scale(scale, scale)
                c.rotate(if (mic) 10f * sin(t) else k * 360f / FRAMES)
                c.drawBitmap(base, -mid, -mid, ring)
                c.restore()
                if (mic) {
                    // Offset the five bars so they never rise in unison. This is a listening
                    // cue. Only the brighter, larger Hearing state depends on detected speech.
                    for (i in -2..2) {
                        val wave = .5f + .32f * sin(2*t + i*1.7f) + .18f * sin(3*t - i*.9f)
                        val half = 3f + wave * (if (hearing) 18f else 12f)
                        val x = i * 7f
                        c.drawRoundRect(x-2.3f, -half, x+2.3f, half, 2.3f, 2.3f, ink)
                    }
                }
                // Keep immutable shared memory so repeat updates need no pixel copy over Binder.
                frame.asShared()
            }
        }

        internal fun pinned(context: Context) = AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, LiveWidget::class.java)).isNotEmpty()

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
            fun layout(resource: Int, animate: Boolean) = RemoteViews(context.packageName, resource).apply {
                removeAllViews(R.id.ring)
                (if (animate) loop else loop.take(1)).forEach { picture ->
                    addView(R.id.ring, RemoteViews(context.packageName, R.layout.widget_frame).apply { setImageViewBitmap(R.id.frame, picture) })
                }
                setOnClickPendingIntent(R.id.talk, tap)
                setContentDescription(R.id.talk, if (resting || ended) context.getString(R.string.talk) else "${look.label(count)}. Tap to end.")
                when (resource) {
                    R.layout.widget_large -> {
                        setTextViewText(R.id.label, if (resting || ended) context.getString(R.string.talk) else "Tap to end")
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
