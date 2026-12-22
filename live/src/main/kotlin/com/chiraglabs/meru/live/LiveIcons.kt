package com.chiraglabs.meru.live

import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.*
import androidx.compose.ui.unit.dp

/** The small, round-ended line icons from the voice prototype. */
internal object LiveIcons {
    private fun icon(path: String, width: Float = 1.8f, solid: Boolean = false) =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = PathParser().parsePathString(path).toNodes(),
                stroke = if (solid) null else SolidColor(Color.White),
                fill = if (solid) SolidColor(Color.White) else null,
                strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            ).build()

    val GraphicEq = icon("M3 10v4m4.5-8v12M12 3v18m4.5-14v10M21 10v4", 2.1f)
    val VolumeUp = icon("M3 9h4l5-4v14l-5-4H3zM16 8q4 4 0 8M19 5q7 7 0 14")
    val Hearing = icon("M5 10a7 7 0 1 1 12 5c-2.2 2.1-1.6 6-5.5 6A3.5 3.5 0 0 1 8 18m1-8a3 3 0 1 1 5.3 2c-1.5 1.8-2.3 1.6-2.3 3.2")
    val Headphones = icon("M3 15v-3a9 9 0 0 1 18 0v3M3 14q0-2 2-2h1q2 0 2 2v4q0 2-2 2H5q-2 0-2-2ZM21 14q0-2-2-2h-1q-2 0-2 2v4q0 2 2 2h1q2 0 2-2Z")
    val ExpandMore = icon("M6 9l6 6 6-6", 2.3f)
    val ClosedCaption = icon("M5 5h14q3 0 3 3v8q0 3-3 3H5q-3 0-3-3V8q0-3 3-3ZM10.2 10a2.6 2.6 0 1 0 0 4m7-4a2.6 2.6 0 1 0 0 4")
    val MoreVert = icon("M12 5h.01M12 12h.01M12 19h.01", 3.4f)
    val Keyboard = icon("M5 5h14q3 0 3 3v8q0 3-3 3H5q-3 0-3-3V8q0-3 3-3ZM6 9h.01M10 9h.01M14 9h.01M18 9h.01M6 12h.01M10 12h.01M14 12h.01M18 12h.01M9 15h6")
    val Mic = icon("M9 5a3 3 0 0 1 6 0v6a3 3 0 1 1-6 0ZM5 11a7 7 0 0 0 14 0M12 18v4", 2f)
    val MicOff = icon("M3 3l18 18M9 9v2a3 3 0 0 0 5.4 1.8M9 5a3 3 0 1 1 6 0v4M5 11a7 7 0 0 0 11.9 5M19 11v1M12 18v4")
    val CallEnd = icon("M1.1 13.3c4.3-6.4 17.6-6.4 21.8 0 .9 1.4-1.4 3.6-2.4 3.7l-4.2-2q-.6-.3-.5-1.1l.1-1.7a14 14 0 0 0-7.8 0l.1 1.7q.1.8-.5 1.1l-4.2 2c-1-.1-3.3-2.3-2.4-3.7Z", solid = true)
    val Check = icon("M5 12l5 5L20 7")
    val CheckCircleOutline = icon("M12 3a9 9 0 1 1-.01 0ZM8 12l2.7 2.8 5.6-6")
    val ArrowBack = icon("M20 12H4m7-7-7 7 7 7")
    val ArrowUpward = icon("M12 20V4m-7 7 7-7 7 7", 2.3f)
    val Close = icon("M6 6l12 12M18 6 6 18")
    val ChatBubbleOutline = icon("M20.7 11.5a8.7 8.7 0 0 1-12.3 8L3 21l1.4-5.3A8.8 8.8 0 1 1 20.7 11.5Z")
    val Forum = icon("M4 5h16M4 10h13M4 15h16M4 20h9")
    val Replay = icon("M3 10a9 9 0 1 1 2 8M3 4v6h6")
    val PlayCircle = icon("M12 3a9 9 0 1 1-.01 0ZM10 8l6 4-6 4Z")
    val Science = icon("M9 3h6M10 3v6L4 19q-1 2 1 2h14q2 0 1-2L14 9V3M8 14h8")
    val HourglassTop = icon("M5 3h14M5 21h14M7 3v4l10 10v4M17 3v4L7 17v4")
    val Settings = icon("M4 6h5m4 0h7M4 12h10m4 0h2M4 18h2m4 0h10M11 4a2 2 0 1 1-.01 0ZM16 10a2 2 0 1 1-.01 0ZM8 16a2 2 0 1 1-.01 0Z")
    val OpenOutside = icon("M14 4h6v6M20 4l-9 9M18 14v4a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h4", 2f)
}
