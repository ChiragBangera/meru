package com.chiraglabs.meru.ui.navigation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Dock icons on a 24dp grid, drawn inside the same 4..20 live area so the four
 * tabs read at equal weight. Outlined = idle (1.8dp strokes, round caps),
 * filled = selected. Today: sunrise. Calendar: page with days. Habits: flame.
 * Effort: rising trend. Tasks: checkbox. Settings: gear.
 */
object MeruNavIcons {

    // -------------------------------------------------------------------------
    // Today and Calendar (redesign dock). Selected draws a heavier stroke.
    // -------------------------------------------------------------------------

    private const val TODAY_PATH =
        "M12 3v3M5.6 7.6l2.1 2.1M18.4 7.6l-2.1 2.1M3 17h18M7 17a5 5 0 0 1 10 0M8 21h8"
    private const val CALENDAR_PATH =
        "M6.5 5h11a3 3 0 0 1 3 3v9.5a3 3 0 0 1-3 3h-11a3 3 0 0 1-3-3V8a3 3 0 0 1 3-3z" +
            "M3.5 10h17M8 3v4M16 3v4M8 14h2M14 14h2M8 17h2"

    private fun strokeIcon(name: String, pathData: String, width: Float): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addPath(
            pathData = addPathNodes(pathData),
            fill = null,
            stroke = SolidColor(Color.White),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()

    val TodayOutlined: ImageVector by lazy { strokeIcon("TodayOutlined", TODAY_PATH, 1.8f) }
    val TodayFilled: ImageVector by lazy { strokeIcon("TodayFilled", TODAY_PATH, 2.3f) }
    val CalendarOutlined: ImageVector by lazy { strokeIcon("CalendarOutlined", CALENDAR_PATH, 1.8f) }
    val CalendarFilled: ImageVector by lazy { strokeIcon("CalendarFilled", CALENDAR_PATH, 2.3f) }

    // -------------------------------------------------------------------------
    // Habits: flame with an inner tongue
    // -------------------------------------------------------------------------

    val HabitsOutlined: ImageVector by lazy {
        ImageVector.Builder(
            name = "HabitsOutlined",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12.00f, 2.60f)
                curveTo(12.90f, 5.20f, 18.60f, 8.60f, 18.60f, 14.20f)
                curveTo(18.60f, 18.30f, 15.70f, 21.40f, 12.00f, 21.40f)
                curveTo(8.30f, 21.40f, 5.40f, 18.30f, 5.40f, 14.40f)
                curveTo(5.40f, 11.80f, 6.60f, 9.90f, 8.00f, 8.50f)
                curveTo(8.20f, 10.30f, 9.00f, 11.60f, 10.20f, 12.20f)
                curveTo(10.00f, 8.60f, 11.00f, 5.20f, 12.00f, 2.60f)
                close()
            }
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.6f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12.00f, 13.20f)
                curveTo(13.30f, 14.60f, 14.60f, 15.90f, 14.60f, 17.50f)
                curveTo(14.60f, 18.90f, 13.40f, 19.90f, 12.00f, 19.90f)
                curveTo(10.60f, 19.90f, 9.40f, 18.90f, 9.40f, 17.50f)
                curveTo(9.40f, 15.90f, 10.70f, 14.60f, 12.00f, 13.20f)
                close()
            }
        }.build()
    }

    val HabitsFilled: ImageVector by lazy {
        ImageVector.Builder(
            name = "HabitsFilled",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = SolidColor(Color.White),
                pathFillType = PathFillType.EvenOdd,
            ) {
                moveTo(12.00f, 2.60f)
                curveTo(12.90f, 5.20f, 18.60f, 8.60f, 18.60f, 14.20f)
                curveTo(18.60f, 18.30f, 15.70f, 21.40f, 12.00f, 21.40f)
                curveTo(8.30f, 21.40f, 5.40f, 18.30f, 5.40f, 14.40f)
                curveTo(5.40f, 11.80f, 6.60f, 9.90f, 8.00f, 8.50f)
                curveTo(8.20f, 10.30f, 9.00f, 11.60f, 10.20f, 12.20f)
                curveTo(10.00f, 8.60f, 11.00f, 5.20f, 12.00f, 2.60f)
                close()
                moveTo(12.00f, 13.20f)
                curveTo(13.30f, 14.60f, 14.60f, 15.90f, 14.60f, 17.50f)
                curveTo(14.60f, 18.90f, 13.40f, 19.90f, 12.00f, 19.90f)
                curveTo(10.60f, 19.90f, 9.40f, 18.90f, 9.40f, 17.50f)
                curveTo(9.40f, 15.90f, 10.70f, 14.60f, 12.00f, 13.20f)
                close()
            }
        }.build()
    }

    // -------------------------------------------------------------------------
    // Effort: rising trend line; selected fills the area under it
    // -------------------------------------------------------------------------

    val EffortOutlined: ImageVector by lazy {
        ImageVector.Builder(
            name = "EffortOutlined",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(3.60f, 17.40f)
                lineTo(8.60f, 11.80f)
                lineTo(12.60f, 14.80f)
                lineTo(20.40f, 6.00f)
            }
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(3.60f, 20.40f)
                lineTo(20.40f, 20.40f)
            }
        }.build()
    }

    val EffortFilled: ImageVector by lazy {
        ImageVector.Builder(
            name = "EffortFilled",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(3.60f, 17.40f)
                lineTo(8.60f, 11.80f)
                lineTo(12.60f, 14.80f)
                lineTo(20.40f, 6.00f)
                lineTo(20.40f, 19.20f)
                curveTo(20.40f, 19.90f, 19.90f, 20.40f, 19.20f, 20.40f)
                lineTo(4.80f, 20.40f)
                curveTo(4.10f, 20.40f, 3.60f, 19.90f, 3.60f, 19.20f)
                close()
            }
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(3.60f, 17.40f)
                lineTo(8.60f, 11.80f)
                lineTo(12.60f, 14.80f)
                lineTo(20.40f, 6.00f)
            }
        }.build()
    }

    // -------------------------------------------------------------------------
    // Tasks: checkbox; selected knocks the check out of a solid box
    // -------------------------------------------------------------------------

    val TasksOutlined: ImageVector by lazy {
        ImageVector.Builder(
            name = "TasksOutlined",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.85f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(8.20f, 4.00f)
                lineTo(15.80f, 4.00f)
                curveTo(18.12f, 4.00f, 20.00f, 5.88f, 20.00f, 8.20f)
                lineTo(20.00f, 15.80f)
                curveTo(20.00f, 18.12f, 18.12f, 20.00f, 15.80f, 20.00f)
                lineTo(8.20f, 20.00f)
                curveTo(5.88f, 20.00f, 4.00f, 18.12f, 4.00f, 15.80f)
                lineTo(4.00f, 8.20f)
                curveTo(4.00f, 5.88f, 5.88f, 4.00f, 8.20f, 4.00f)
                close()
            }
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(8.40f, 12.20f)
                lineTo(11.00f, 14.80f)
                lineTo(15.80f, 9.60f)
            }
        }.build()
    }

    val TasksFilled: ImageVector by lazy {
        ImageVector.Builder(
            name = "TasksFilled",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = SolidColor(Color.White),
                pathFillType = PathFillType.EvenOdd,
            ) {
                moveTo(8.20f, 4.00f)
                lineTo(15.80f, 4.00f)
                curveTo(18.12f, 4.00f, 20.00f, 5.88f, 20.00f, 8.20f)
                lineTo(20.00f, 15.80f)
                curveTo(20.00f, 18.12f, 18.12f, 20.00f, 15.80f, 20.00f)
                lineTo(8.20f, 20.00f)
                curveTo(5.88f, 20.00f, 4.00f, 18.12f, 4.00f, 15.80f)
                lineTo(4.00f, 8.20f)
                curveTo(4.00f, 5.88f, 5.88f, 4.00f, 8.20f, 4.00f)
                close()
                moveTo(6.57f, 12.33f)
                lineTo(11.06f, 16.66f)
                lineTo(17.52f, 9.41f)
                lineTo(15.81f, 7.88f)
                lineTo(10.94f, 13.34f)
                lineTo(8.17f, 10.67f)
                close()
            }
        }.build()
    }

    // -------------------------------------------------------------------------
    // Settings: eight-tooth gear
    // -------------------------------------------------------------------------

    val SettingsOutlined: ImageVector by lazy {
        ImageVector.Builder(
            name = "SettingsOutlined",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(10.73f, 5.62f)
                lineTo(10.87f, 3.58f)
                lineTo(13.13f, 3.58f)
                lineTo(13.27f, 5.62f)
                lineTo(15.61f, 6.60f)
                lineTo(17.16f, 5.24f)
                lineTo(18.76f, 6.84f)
                lineTo(17.40f, 8.39f)
                lineTo(18.38f, 10.73f)
                lineTo(20.42f, 10.87f)
                lineTo(20.42f, 13.13f)
                lineTo(18.38f, 13.27f)
                lineTo(17.40f, 15.61f)
                lineTo(18.76f, 17.16f)
                lineTo(17.16f, 18.76f)
                lineTo(15.61f, 17.40f)
                lineTo(13.27f, 18.38f)
                lineTo(13.13f, 20.42f)
                lineTo(10.87f, 20.42f)
                lineTo(10.73f, 18.38f)
                lineTo(8.39f, 17.40f)
                lineTo(6.84f, 18.76f)
                lineTo(5.24f, 17.16f)
                lineTo(6.60f, 15.61f)
                lineTo(5.62f, 13.27f)
                lineTo(3.58f, 13.13f)
                lineTo(3.58f, 10.87f)
                lineTo(5.62f, 10.73f)
                lineTo(6.60f, 8.39f)
                lineTo(5.24f, 6.84f)
                lineTo(6.84f, 5.24f)
                lineTo(8.39f, 6.60f)
                close()
            }
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12.00f, 9.10f)
                curveTo(13.60f, 9.10f, 14.90f, 10.40f, 14.90f, 12.00f)
                curveTo(14.90f, 13.60f, 13.60f, 14.90f, 12.00f, 14.90f)
                curveTo(10.40f, 14.90f, 9.10f, 13.60f, 9.10f, 12.00f)
                curveTo(9.10f, 10.40f, 10.40f, 9.10f, 12.00f, 9.10f)
                close()
            }
        }.build()
    }

    val SettingsFilled: ImageVector by lazy {
        ImageVector.Builder(
            name = "SettingsFilled",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = SolidColor(Color.White),
                pathFillType = PathFillType.EvenOdd,
            ) {
                moveTo(10.73f, 5.62f)
                lineTo(10.87f, 3.58f)
                lineTo(13.13f, 3.58f)
                lineTo(13.27f, 5.62f)
                lineTo(15.61f, 6.60f)
                lineTo(17.16f, 5.24f)
                lineTo(18.76f, 6.84f)
                lineTo(17.40f, 8.39f)
                lineTo(18.38f, 10.73f)
                lineTo(20.42f, 10.87f)
                lineTo(20.42f, 13.13f)
                lineTo(18.38f, 13.27f)
                lineTo(17.40f, 15.61f)
                lineTo(18.76f, 17.16f)
                lineTo(17.16f, 18.76f)
                lineTo(15.61f, 17.40f)
                lineTo(13.27f, 18.38f)
                lineTo(13.13f, 20.42f)
                lineTo(10.87f, 20.42f)
                lineTo(10.73f, 18.38f)
                lineTo(8.39f, 17.40f)
                lineTo(6.84f, 18.76f)
                lineTo(5.24f, 17.16f)
                lineTo(6.60f, 15.61f)
                lineTo(5.62f, 13.27f)
                lineTo(3.58f, 13.13f)
                lineTo(3.58f, 10.87f)
                lineTo(5.62f, 10.73f)
                lineTo(6.60f, 8.39f)
                lineTo(5.24f, 6.84f)
                lineTo(6.84f, 5.24f)
                lineTo(8.39f, 6.60f)
                close()
                moveTo(12.00f, 9.30f)
                curveTo(13.49f, 9.30f, 14.70f, 10.51f, 14.70f, 12.00f)
                curveTo(14.70f, 13.49f, 13.49f, 14.70f, 12.00f, 14.70f)
                curveTo(10.51f, 14.70f, 9.30f, 13.49f, 9.30f, 12.00f)
                curveTo(9.30f, 10.51f, 10.51f, 9.30f, 12.00f, 9.30f)
                close()
            }
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(10.73f, 5.62f)
                lineTo(10.87f, 3.58f)
                lineTo(13.13f, 3.58f)
                lineTo(13.27f, 5.62f)
                lineTo(15.61f, 6.60f)
                lineTo(17.16f, 5.24f)
                lineTo(18.76f, 6.84f)
                lineTo(17.40f, 8.39f)
                lineTo(18.38f, 10.73f)
                lineTo(20.42f, 10.87f)
                lineTo(20.42f, 13.13f)
                lineTo(18.38f, 13.27f)
                lineTo(17.40f, 15.61f)
                lineTo(18.76f, 17.16f)
                lineTo(17.16f, 18.76f)
                lineTo(15.61f, 17.40f)
                lineTo(13.27f, 18.38f)
                lineTo(13.13f, 20.42f)
                lineTo(10.87f, 20.42f)
                lineTo(10.73f, 18.38f)
                lineTo(8.39f, 17.40f)
                lineTo(6.84f, 18.76f)
                lineTo(5.24f, 17.16f)
                lineTo(6.60f, 15.61f)
                lineTo(5.62f, 13.27f)
                lineTo(3.58f, 13.13f)
                lineTo(3.58f, 10.87f)
                lineTo(5.62f, 10.73f)
                lineTo(6.60f, 8.39f)
                lineTo(5.24f, 6.84f)
                lineTo(6.84f, 5.24f)
                lineTo(8.39f, 6.60f)
                close()
            }
        }.build()
    }
}
