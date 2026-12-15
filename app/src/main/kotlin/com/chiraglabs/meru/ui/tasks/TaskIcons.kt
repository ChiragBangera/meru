package com.chiraglabs.meru.ui.tasks

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The Tasks boards' icons, on a 24 grid, path for path. Tint them where drawn. */
object TaskIcons {
    private fun stroke(name: String, path: String, width: Float): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(path),
            fill = null,
            stroke = SolidColor(Color.White),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()

    private fun fill(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(path),
            fill = SolidColor(Color.White),
        ).build()

    private fun rect(x: Float, y: Float, w: Float, h: Float, r: Float) =
        "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 -$r ${r}h-${w - 2 * r}a$r $r 0 0 1 -$r -${r}v-${h - 2 * r}a$r $r 0 0 1 $r -${r}z"

    private fun circle(cx: Float, cy: Float, r: Float) =
        "M${cx + r} ${cy}a$r $r 0 1 1 -${2 * r} 0a$r $r 0 1 1 ${2 * r} 0z"

    val List by lazy { stroke("TaskList", "M8 6h12M8 12h12M8 18h12M4 6h.01M4 12h.01M4 18h.01", 2.4f) }
    val Board by lazy { stroke("TaskBoard", rect(3f, 4f, 5f, 16f, 1.5f) + rect(10f, 4f, 5f, 10f, 1.5f) + rect(17f, 4f, 4f, 13f, 1.5f), 2.2f) }
    val Matrix by lazy { stroke("TaskMatrix", rect(3f, 3f, 8f, 8f, 2f) + rect(13f, 3f, 8f, 8f, 2f) + rect(3f, 13f, 8f, 8f, 2f) + rect(13f, 13f, 8f, 8f, 2f), 2.2f) }
    val Sliders by lazy { stroke("TaskSliders", "M4 7h10M18 7h2M4 17h4M12 17h8" + circle(16f, 7f, 2f) + circle(10f, 17f, 2f), 2f) }
    val Search by lazy { stroke("TaskSearch", circle(11f, 11f, 7f) + "M20 20l-3.5-3.5", 2.2f) }
    val Repeat by lazy { stroke("TaskRepeat", "M17 2l4 4-4 4M3 11V9a3 3 0 0 1 3-3h15M7 22l-4-4 4-4M21 13v2a3 3 0 0 1-3 3H3", 2.4f) }
    val Bell by lazy { stroke("TaskBell", "M6 8a6 6 0 0 1 12 0c0 7 3 9 3 9H3s3-2 3-9", 2.4f) }
    val Check by lazy { stroke("TaskCheck", "M20 6L9 17l-5-5", 3.2f) }
    val ChevronDown by lazy { stroke("TaskChevronDown", "M6 9l6 6 6-6", 2.6f) }
    val ChevronRight by lazy { stroke("TaskChevronRight", "M9 6l6 6-6 6", 2.6f) }
    val Logbook by lazy { stroke("TaskLogbook", "M4 4h12a3 3 0 0 1 3 3v13H7a3 3 0 0 1-3-3zM8 9h7M8 13h5", 2f) }
    val Plus by lazy { stroke("TaskPlus", "M12 5v14M5 12h14", 2.4f) }
    /** Add to home screen: a wide widget over two small ones (widgets canvas, board 4). */
    val HomeScreen by lazy { stroke("TaskHomeScreen", rect(3f, 3f, 18f, 8f, 3f) + rect(3f, 14f, 7.5f, 7f, 2.5f) + rect(13.5f, 14f, 7.5f, 7f, 2.5f), 1.8f) }
    val Flag by lazy { fill("TaskFlag", "M5 3h2v18H5zM7 4h11l-2 4 2 4H7z") }
    val Trash by lazy { stroke("TaskTrash", "M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3", 2.2f) }
    val Link by lazy { stroke("TaskLink", "M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1", 2.2f) }
    val Calendar by lazy { stroke("TaskCalendar", rect(3.5f, 5f, 17f, 15.5f, 3f) + "M3.5 10h17M8 3v4M16 3v4", 2.2f) }
    val ArrowUp by lazy { stroke("TaskArrowUp", "M12 19V5M5 12l7-7 7 7", 2.6f) }
    val Grip by lazy { fill("TaskGrip", circle(9f, 6f, 1.6f) + circle(15f, 6f, 1.6f) + circle(9f, 12f, 1.6f) + circle(15f, 12f, 1.6f) + circle(9f, 18f, 1.6f) + circle(15f, 18f, 1.6f)) }
    val FlagOutline by lazy { stroke("TaskFlagOutline", "M5 21V4M5 4h11l-2 4 2 4H5", 2.2f) }
    val Back by lazy { stroke("TaskBack", "M19 12H5M12 19l-7-7 7-7", 2.2f) }
    val Close by lazy { stroke("TaskClose", "M6 6l12 12M18 6L6 18", 2.2f) }
    val More by lazy { fill("TaskMore", circle(12f, 5f, 2f) + circle(12f, 12f, 2f) + circle(12f, 19f, 2f)) }
    val Tag by lazy { stroke("TaskTag", "M4 9h16M4 15h16M10 3L8 21M16 3l-2 18", 2.2f) }
    val Pin by lazy { fill("TaskPin", "M15 3l6 6-3 1-4 4 1 5-2 2-4-4-5 5-1-1 5-5-4-4 2-2 5 1 4-4z") }
}
