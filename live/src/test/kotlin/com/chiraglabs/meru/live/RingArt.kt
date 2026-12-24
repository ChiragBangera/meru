package com.chiraglabs.meru.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.PI

/**
 * Draws the widget's stored ring with the app's own [RingRenderer], one seamless loop for each mood.
 * On the widget's own background, because see-through pictures are three times as large.
 * Only when asked: `RING_ART=<folder> ./gradlew :live:testDebugUnitTest --tests '*RingArt*'`, then
 * `live/ring-art.sh <folder>` packs the pictures into res/drawable-nodpi.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RingArt {
    @Test fun draw() {
        val out = System.getenv("RING_ART")
        assumeTrue(out != null)
        // A calm ring is drawn smaller than a speaking one. In a widget all of them fill their place.
        val moods = listOf(Triple("rest", Phase.Ready, 1.15f), Triple("speaking", Phase.Speaking, 1f), Triple("done", Phase.Done, 1.4f), Triple("off", Phase.Muted, 1.35f))
        val half = SIDE / 2f
        // The glow ends inside the picture, so no edge shows.
        val edge = Paint().apply { shader = RadialGradient(half, half, half, intArrayOf(INK and 0xffffff, INK and 0xffffff, INK), floatArrayOf(0f, .88f, 1f), Shader.TileMode.CLAMP) }
        for ((name, phase, zoom) in moods) {
            val ring = RingRenderer()
            val dir = File(out!!, name).apply { mkdirs() }
            for (k in 0 until if (name == "off") 1 else FRAMES) {
                val b = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888).apply { eraseColor(INK) }
                val canvas = Canvas(b)
                canvas.save()
                canvas.scale(zoom, zoom, half, half)
                ring.drawLoop(canvas, SIDE.toFloat(), phase, 0f, (2 * PI * k / FRAMES).toFloat())
                canvas.restore()
                canvas.drawPaint(edge)
                File(dir, "%02d.png".format(k)).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    private companion object { const val SIDE = 280; const val FRAMES = 48; const val INK = 0xff1a1814.toInt() }
}
