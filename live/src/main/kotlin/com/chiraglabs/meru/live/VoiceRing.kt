package com.chiraglabs.meru.live

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.RectF
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.*
import kotlin.random.Random

/** The same 400-unit surface is rendered into a live Canvas and a still widget bitmap. */
internal class RingRenderer {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.PLUS }
    private val segments = FloatArray(132 * 4)
    private val random = Random(87)
    private val grain = FloatArray(3200 * 4) { random.nextFloat() }
    private val points = FloatArray(3200 * 2)
    private val size = 396
    private val tau = (2 * PI).toFloat()
    private val x = FloatArray(size) { cos(it * tau / size) }
    private val y = FloatArray(size) { sin(it * tau / size) }
    private val r = FloatArray(size)
    private val s = FloatArray(size)
    private val c = FloatArray(size)
    private val h = FloatArray(size)
    private val veil = FloatArray(size)
    private var t = .36f
    private var radius = 101f
    private var amp = 1f
    private var depth = 1f
    private var speed = .62f
    private var boost = 0f
    private var tint = 0xffff993b.toInt()
    private var glowTint = 0
    private var glow: Shader? = null

    private fun moodOf(phase: Phase) = when (phase) {
        Phase.Ready -> Mood.Idle
        Phase.Working, Phase.Connecting -> Mood.Work
        Phase.Speaking -> Mood.Speak
        Phase.Asking -> Mood.Ask
        Phase.Done -> Mood.Done
        Phase.Muted, Phase.Paused -> Mood.Muted
        else -> Mood.Listen
    }

    private fun pulseAt(phase: Phase, loop: Boolean = false) =
        if (phase == Phase.Speaking) {
            // In a loop, t runs a whole cycle in 1.6 s; slow the pulse to 2 beats per loop so it stays smooth.
            val pt = if (loop) t / 4f else t
            (.5f + .5f * sin(8*pt + 1.7f*sin(4*pt))).pow(2)
        } else 0f

    fun draw(canvas: Canvas, side: Float, phase: Phase, level: Float, dt: Float) {
        val mood = moodOf(phase)
        val ease = if (dt == 0f) 1f else 1f - exp(-dt * 5.4f)
        radius += (mood.radius - radius) * ease
        amp += (mood.amp - amp) * ease
        depth += (mood.depth - depth) * ease
        speed += (mood.speed - speed) * ease
        tint = ColorUtils.blendARGB(tint, mood.color, ease)
        t += dt * speed
        val pulse = pulseAt(phase)
        boost = if (dt == 0f) 0f else maxOf(level, pulse, boost * exp(-dt * 4))
        render(canvas, side, mood, loop = false)
    }

    /**
     * One frame of a seamless loop of the ring, [angle] running 0..2π across the loop.
     * The ring's own motion never repeats exactly (its waves have unrelated frequencies), so
     * each frequency is snapped to whole cycles per loop. Everything then returns to itself on
     * the wrap, with one ring in every frame, never a cross-fade of two rings.
     */
    fun drawLoop(canvas: Canvas, side: Float, phase: Phase, level: Float, angle: Float) {
        val mood = moodOf(phase)
        radius = mood.radius
        amp = mood.amp
        depth = mood.depth
        speed = mood.speed
        tint = mood.color
        t = angle
        boost = maxOf(level, pulseAt(phase, loop = true))
        render(canvas, side, mood, loop = true)
    }

    private fun render(canvas: Canvas, side: Float, mood: Mood, loop: Boolean) {
        // A whole number of cycles per loop is what lets the last frame run into the first.
        fun ph(f: Float) = if (loop) round(f) * t else f * t
        val rad = radius + amp * (3.6f * sin(2*t) + boost * 10)
        val wave = amp + boost * .42f
        for (i in 0 until size) {
            val a = i * tau / size
            r[i] = rad + wave * (9*sin(3*a+ph(1f)) + 6.7f*cos(2*a-ph(1.2f)) + 4*sin(5*a-ph(.8f)))
            val twist = 2*a + .84f*sin(3*a-ph(1f)) + ph(.95f)
            val w = depth*(28 + 6*sin(3*a+ph(1.15f)) + 4*cos(4*a-ph(.6f)))
            s[i] = w*sin(twist)
            c[i] = w*cos(twist)*.78f
            h[i] = wave*(7.3f*cos(4*a-ph(1.2f)) + 5.5f*sin(3*a+ph(1.75f)))
            veil[i] = depth * 6 * sin(2*a-ph(1f))
        }
        canvas.save()
        canvas.translate(side/2, side/2)
        canvas.scale(side/400, side/400)
        if (tint != glowTint) {
            glowTint = tint
            glow = RadialGradient(0f, 0f, 182f, intArrayOf(
                ColorUtils.setAlphaComponent(tint, 3), ColorUtils.setAlphaComponent(tint, 24),
                ColorUtils.setAlphaComponent(tint, 0)
            ), floatArrayOf(0f, .56f, 1f), Shader.TileMode.CLAMP)
        }
        paint.style = Paint.Style.FILL
        paint.alpha = 255
        paint.shader = glow
        canvas.drawCircle(0f, 0f, 182f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        val energy = when (mood) {
            Mood.Muted -> .42f
            Mood.Idle -> .8f
            else -> 1f
        }
        // Bent filaments share a cross-section. Only the bright crest uses a second fold.
        for (i in 0 until 90) {
            val crest = i >= 72
            val b = if (crest) ph(.6f) + (i-72)/18f - .5f else tau*i/72
            val cs = cos(b)
            val sn = sin(b)
            val fold = if (crest) sin(2*b-ph(.1f)) else sin(2*b+ph(.69f))
            var index = 0
            for (j in 0 until size step 3) {
                val d = r[j] + s[j]*cs + c[j]*sn + h[j]*fold + if (crest) veil[j] else 0f
                val px = d*x[j]
                val py = d*y[j]
                if (index > 0) {
                    segments[index-2] = px
                    segments[index-1] = py
                }
                segments[index] = px
                segments[index+1] = py
                index += 4
            }
            segments[index-2] = segments[0]
            segments[index-1] = segments[1]
            paint.color = ColorUtils.blendARGB(tint, -1, if (crest) .36f else .1f + .1f*sin(b+ph(.5f)))
            paint.alpha = (energy * (if (i%6 == 0) 89 else 44)).toInt()
            paint.strokeWidth = if (i%6 == 0) .81f else .48f
            canvas.drawLines(segments, paint)
        }
        paint.isAntiAlias = false
        for (i in 0 until 40) {
            val b = tau*i/40
            val cs = cos(b)
            val sn = sin(b)
            val fold = sin(2*b+ph(.69f))
            var count = 0
            for (j in i%2 until size step 2) {
                val d = r[j] + s[j]*cs + c[j]*sn + h[j]*fold
                points[count++] = x[j]*d
                points[count++] = y[j]*d
            }
            paint.color = ColorUtils.blendARGB(tint, -1, .34f)
            paint.alpha = ((94 + 55*sin(b*2+ph(1f)))*energy).toInt()
            paint.strokeWidth = 1f + .44f*cos(b+ph(1f))
            canvas.drawPoints(points, 0, count, paint)
        }
        for (i in 0 until 3200) {
            val g = i*4
            val q = grain[g+2]
            // In a loop the grains keep their places on the ring; they still shimmer and ride its shape.
            val j = ((grain[g] + (if (loop) 0f else t*.011f*(.6f+q)))%1 * size).toInt()
            val d = r[j] + depth*((grain[g+1]-.5f)*(46 + 85*q*q*q) + sin(grain[g+3]*tau+ph(1f))*6)
            points[2*i] = d*x[j]
            points[2*i+1] = d*y[j]
        }
        for (i in 0..3) {
            paint.alpha = ((55 + i*23) * energy).toInt()
            paint.strokeWidth = .5f + i*.31f
            canvas.drawPoints(points, i*1600, 1600, paint)
        }
        paint.isAntiAlias = true
        canvas.restore()
    }

    private enum class Mood(val radius: Float, val amp: Float, val depth: Float, val speed: Float, val color: Int) {
        /** At rest: cooler blue, smaller waves and slower — plainly not "Listening" yet. */
        Idle(101f, .78f, .92f, .3f, 0xff7da7de.toInt()),
        Listen(101f, 1f, 1f, .62f, 0xffff9021.toInt()),
        Work(72f, .5f, .86f, 2.7f, 0xffff6534.toInt()),
        Speak(96f, 1.23f, 1.28f, 1.25f, 0xffffc144.toInt()),
        Ask(88f, .58f, .84f, .46f, 0xffb866e6.toInt()),
        Done(84f, .12f, .47f, .32f, 0xff32d4a7.toInt()),
        Muted(88f, .14f, .46f, .22f, 0xff8e8b89.toInt())
    }
}

@Composable
internal fun VoiceRing(phase: Phase, volume: () -> Float, modifier: Modifier, pixels: Int = 704) {
    val renderer = remember { RingRenderer() }
    // Drawing thousands of antialiased strokes on HWUI stalled RenderThread on the A059.
    // Rasterize off the main thread. Rotate buffers so the display never reads the one being drawn.
    val buffers = remember { Array(3) { Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888) } }
    val surfaces = remember { buffers.map { Canvas(it) } }
    val filter = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    val destination = remember { RectF() }
    var front by remember { mutableIntStateOf(-1) }
    val current by rememberUpdatedState(phase)
    val animate = ValueAnimator.areAnimatorsEnabled()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(lifecycle, animate, if (animate) null else phase) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            var last = 0L
            do {
                val now = withFrameMillis { it }
                val dt = if (last == 0L) 0f else (now - last).coerceIn(0, 96) * .001f
                last = now
                val next = (front + 1) % buffers.size
                val state = current
                val amplitude = volume()
                val start = android.os.SystemClock.uptimeMillis()
                withContext(Dispatchers.Default) {
                    buffers[next].eraseColor(0)
                    renderer.draw(surfaces[next], buffers[next].width.toFloat(), state, amplitude, dt)
                }
                front = next
                val period = if (state == Phase.Ready || state == Phase.Done) 42L else 23L
                delay((period - (android.os.SystemClock.uptimeMillis() - start)).coerceAtLeast(0))
            } while (animate)
        }
    }
    Canvas(modifier) {
        if (front < 0) return@Canvas
        val half = size.minDimension/2
        destination.set(center.x-half, center.y-half, center.x+half, center.y+half)
        drawContext.canvas.nativeCanvas.drawBitmap(buffers[front], null, destination, filter)
    }
}
