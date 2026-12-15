package com.chiraglabs.meru.ui.social

import android.graphics.Bitmap
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.settings.AppFont
import com.chiraglabs.meru.ui.theme.fontFamilyFor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The card itself (board ShareCard), drawn in the board's own units: the card
 * is 236 wide, so one unit is width / 236 whatever the canvas. The preview and
 * the exported 1080 × 1920 image are the same drawing, only bigger.
 */
object ShareCardArt {
    const val WIDTH = 236f
    const val EXPORT_W = 1080
    const val EXPORT_H = 1920

    private val Light = Color(0xFFF5F3EE)
    private val Ink = Color(0xFF1A1814)
    private val Muted = Color(0xFFCFC8BC)
    private val SaffronLight = Color(0xFFF5B25F)
    private val Saffron = Color(0xFFE8891A)
    private val Checker = Color(0xFFE9E6E0)
    private val Glass = Color(0x9E14120F) // rgba(20,18,15,0.62)
    private val TagGlass = Color(0x7314120F) // rgba(20,18,15,0.45)
    private val TextShadow = Shadow(Color(0x59000000), Offset(0f, 2f), 10f)

    private const val SUN = "M12 3v3M5.6 7.6l2.1 2.1M18.4 7.6l-2.1 2.1M3 17h18M7 17a5 5 0 0 1 10 0"
    private const val SUN_SMALL = "M12 3v3M3 17h18M7 17a5 5 0 0 1 10 0"
    private val sunPath by lazy { PathParser().parsePathString(SUN).toPath() }
    private val sunSmallPath by lazy { PathParser().parsePathString(SUN_SMALL).toPath() }

    private val manrope: FontFamily by lazy { fontFamilyFor(AppFont.MANROPE) }
    private val mono: FontFamily by lazy { fontFamilyFor(AppFont.JETBRAINS_MONO) }

    /** "Your photo" until one is picked: the board's dusk. */
    fun drawDusk(scope: DrawScope) = with(scope) {
        drawRect(Brush.verticalGradient(0f to Color(0xFF6E7FA0), 0.55f to Color(0xFFB9907A), 1f to Color(0xFF3F3A36)))
        // radial-gradient(90% 60% at 70% 30%): an ellipse, drawn as a squashed circle.
        val c = Offset(size.width * 0.7f, size.height * 0.3f)
        val ry = size.height * 0.6f
        val rx = size.width * 0.9f
        scale(rx / ry, 1f, pivot = c) {
            drawCircle(Brush.radialGradient(0f to Color(0xFFF6C28B), 0.6f to Color(0x00F6C28B), center = c, radius = ry), radius = ry, center = c)
        }
    }

    /**
     * Draws the whole card into this scope. [preview] adds the checkerboard
     * behind a sticker; the export leaves it transparent. Returns the sticker
     * card's bounds in pixels (null for the other layouts), for cropping.
     */
    fun draw(
        scope: DrawScope,
        moment: ShareMoment,
        layout: ShareLayout,
        back: ShareBack,
        photo: ImageBitmap?,
        hue: Color,
        measurer: TextMeasurer,
        preview: Boolean,
    ): Rect? = with(scope) {
        val u = size.width / WIDTH
        val h = size.height / u
        val d = Density(u, 1f)
        val sticker = layout == ShareLayout.STICKER
        val onPaper = !sticker && back == ShareBack.PAPER
        val fg = if (onPaper) Ink else Light
        val shadow = if (onPaper) null else TextShadow.scaled(u)

        fun text(s: String, size: Float, weight: FontWeight, color: Color, family: FontFamily = manrope, line: Float = size * 1.3f, tracking: Float = 0f, width: Float = WIDTH, lines: Int = 1, align: TextAlign = TextAlign.Start, shade: Shadow? = null): TextLayoutResult =
            measurer.measure(
                text = s,
                style = TextStyle(fontFamily = family, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = tracking.sp, color = color, textAlign = align, shadow = shade),
                overflow = TextOverflow.Ellipsis,
                maxLines = lines,
                constraints = max(1, (width * u).roundToInt()).let { w -> if (align == TextAlign.Center) Constraints.fixedWidth(w) else Constraints(maxWidth = w) },
                density = d,
            )
        fun put(t: TextLayoutResult, x: Float, y: Float) = drawText(t, topLeft = Offset(x * u, y * u))

        // Background
        when {
            sticker -> if (preview) {
                drawRect(Color.White)
                val cell = 8f * u
                var row = 0
                var y = 0f
                while (y < size.height) {
                    var x = if (row % 2 == 0) 0f else cell
                    while (x < size.width) {
                        drawRect(Checker, Offset(x, y), Size(cell, cell))
                        x += cell * 2
                    }
                    y += cell
                    row++
                }
            }
            back == ShareBack.PAPER -> drawRect(Light)
            back == ShareBack.INK -> drawRect(Ink)
            photo != null -> drawCover(photo)
            else -> drawDusk(this)
        }

        var stickerRect: Rect? = null
        when (layout) {
            ShareLayout.STATS -> {
                val inner = WIDTH - 28f - 28f
                val kicker = text(moment.kicker, 11f, FontWeight.ExtraBold, SaffronLight, line = 15f, tracking = 0.6f, width = inner)
                val big = text(moment.big, 26f, FontWeight.Bold, Light, family = mono, line = 32f, width = inner)
                val line = text(moment.line, 11.5f, FontWeight.Normal, Muted, line = 16f, width = inner, lines = 2)
                val k = kicker.size.height / u
                val b = big.size.height / u
                val l = line.size.height / u
                val panelH = 14f + k + 4f + b + l + 10f + 10f + 14f
                val top = h - 14f - panelH
                drawRoundRect(Glass, Offset(14f * u, top * u), Size((WIDTH - 28f) * u, panelH * u), CornerRadius(18f * u))
                var y = top + 14f
                put(kicker, 28f, y); y += k + 4f
                put(big, 28f, y); y += b
                put(line, 28f, y); y += l + 10f
                val ramp = listOf(Color.White.copy(alpha = 0.18f), lerp(hue, Color.White, 0.1f), lerp(hue, Color.White, 0.35f), SaffronLight)
                val gap = 2f
                val cellW = (inner - gap * (ShareMoment.STRIP_DAYS - 1)) / ShareMoment.STRIP_DAYS
                moment.strip.forEachIndexed { i, lv ->
                    drawRoundRect(ramp[lv.coerceIn(0, 3)], Offset((28f + i * (cellW + gap)) * u, y * u), Size(cellW * u, 10f * u), CornerRadius(2f * u))
                }
            }
            ShareLayout.RING -> {
                val ringTop = (h - 142f) / 2f
                val c = Offset(WIDTH / 2f * u, (ringTop + 65f) * u)
                val r = 26f / 64f * 130f * u
                val stroke = 6f / 64f * 130f * u
                val track = if (onPaper) Ink.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.25f)
                drawCircle(track, r, c, style = Stroke(stroke))
                drawArc(SaffronLight, -90f, 360f * moment.strength / 100f, false, Offset(c.x - r, c.y - r), Size(r * 2, r * 2), style = Stroke(stroke, cap = StrokeCap.Round))
                val n = text(moment.strength.toString(), 26f, FontWeight.Bold, fg, family = mono, line = 32f, align = TextAlign.Center, shade = shadow)
                put(n, 0f, ringTop + 65f - n.size.height / u / 2f)
                val label = text("${moment.title} · strength", 13f, FontWeight.ExtraBold, fg, line = 18f, width = WIDTH - 28f, align = TextAlign.Center, shade = shadow)
                put(label, 14f, ringTop + 125f)
            }
            ShareLayout.MINIMAL -> {
                val sub = text(ShareMoment.TAGLINE, 12f, FontWeight.Bold, fg.copy(alpha = 0.85f), line = 16f, width = WIDTH - 36f, shade = shadow)
                val head = text(moment.headline, 30f, FontWeight.ExtraBold, fg, line = 34f, tracking = -0.6f, width = WIDTH - 36f, lines = 3, shade = shadow)
                val subTop = h - 22f - sub.size.height / u
                put(sub, 18f, subTop)
                put(head, 18f, subTop - 6f - head.size.height / u)
            }
            ShareLayout.STICKER -> {
                val inner = 180f - 28f
                val title = text(moment.title, 12f, FontWeight.ExtraBold, Light, line = 16f, width = inner - 26f)
                val big = text(moment.stickerBig, 24f, FontWeight.Bold, Light, family = mono, line = 30f, width = inner)
                val line = text(moment.stickerLine, 11f, FontWeight.Normal, Muted, line = 15f, width = inner)
                val cardH = 14f + 18f + 6f + big.size.height / u + line.size.height / u + 14f
                val x = (WIDTH - 180f) / 2f
                val top = h / 2f - 60f
                val rect = Rect(x * u, top * u, (x + 180f) * u, (top + cardH) * u)
                drawIntoCanvas { canvas ->
                    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = Ink.toArgb()
                        setShadowLayer(24f * u / 2f, 0f, 10f * u, Color.Black.copy(alpha = 0.25f).toArgb())
                    }
                    canvas.nativeCanvas.drawRoundRect(rect.left, rect.top, rect.right, rect.bottom, 20f * u, 20f * u, p)
                }
                glyph(sunPath, Offset((x + 14f) * u, (top + 14f) * u), 18f * u, Saffron, 2.4f)
                put(title, x + 14f + 26f, top + 14f + (18f - title.size.height / u) / 2f)
                var y = top + 14f + 18f + 6f
                put(big, x + 14f, y); y += big.size.height / u
                put(line, x + 14f, y)
                // Room for the shadow when the sticker is cut out.
                stickerRect = Rect(rect.left - 24f * u, rect.top - 16f * u, rect.right + 24f * u, rect.bottom + 36f * u)
            }
        }

        // The Meru tag, top right.
        val tagText = text("Meru", 10f, FontWeight.ExtraBold, Light, line = 14f)
        val tagW = 8f + 11f + 4f + tagText.size.width / u + 8f
        val tagX = WIDTH - 12f - tagW
        if (!(sticker && !preview)) {
            drawRoundRect(TagGlass, Offset(tagX * u, 12f * u), Size(tagW * u, 22f * u), CornerRadius(11f * u))
            glyph(sunSmallPath, Offset((tagX + 8f) * u, (12f + 5.5f) * u), 11f * u, Saffron, 2.6f)
            put(tagText, tagX + 8f + 11f + 4f, 12f + (22f - tagText.size.height / u) / 2f)
        }
        stickerRect
    }

    /** The image to share or save: 1080 × 1920, or just the sticker, cut out on transparent. */
    fun export(
        moment: ShareMoment,
        layout: ShareLayout,
        back: ShareBack,
        photo: ImageBitmap?,
        hue: Color,
        measurer: TextMeasurer,
    ): Bitmap {
        val image = ImageBitmap(EXPORT_W, EXPORT_H, ImageBitmapConfig.Argb8888)
        var cut: Rect? = null
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(image), Size(EXPORT_W.toFloat(), EXPORT_H.toFloat())) {
            cut = draw(this, moment, layout, back, photo, hue, measurer, preview = false)
        }
        val full = image.asAndroidBitmap()
        val r = cut ?: return full
        val left = r.left.roundToInt().coerceIn(0, EXPORT_W - 1)
        val top = r.top.roundToInt().coerceIn(0, EXPORT_H - 1)
        val right = r.right.roundToInt().coerceIn(left + 1, EXPORT_W)
        val bottom = r.bottom.roundToInt().coerceIn(top + 1, EXPORT_H)
        return Bitmap.createBitmap(full, left, top, right - left, bottom - top)
    }

    private fun DrawScope.drawCover(photo: ImageBitmap) {
        val scale = max(size.width / photo.width, size.height / photo.height)
        val srcW = (size.width / scale).roundToInt().coerceAtMost(photo.width)
        val srcH = (size.height / scale).roundToInt().coerceAtMost(photo.height)
        drawImage(
            photo,
            srcOffset = androidx.compose.ui.unit.IntOffset((photo.width - srcW) / 2, (photo.height - srcH) / 2),
            srcSize = androidx.compose.ui.unit.IntSize(srcW, srcH),
            dstSize = androidx.compose.ui.unit.IntSize(size.width.roundToInt(), size.height.roundToInt()),
        )
    }

    /** A 24-unit stroke icon at [at], [px] square. */
    private fun DrawScope.glyph(path: androidx.compose.ui.graphics.Path, at: Offset, px: Float, color: Color, width: Float) {
        translate(at.x, at.y) {
            scale(px / 24f, px / 24f, pivot = Offset.Zero) {
                drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }

    private fun Shadow.scaled(u: Float) = Shadow(color, Offset(offset.x * u, offset.y * u), blurRadius * u)
}
