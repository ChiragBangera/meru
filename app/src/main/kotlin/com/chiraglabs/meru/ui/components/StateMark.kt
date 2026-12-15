package com.chiraglabs.meru.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.background
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.elevation

/** What happened (or will) on one day for one practice. */
enum class MarkState { KEPT, NOW, PLANNED, MISSED, NOT_THAT_DAY }

/**
 * State mark (Build plan §3), 14 dp: kept = filled in the habit colour, now =
 * saffron, planned = raised white, missed = grey ring, not that day = a 4 dp
 * dot. Tasks pass [square] = true.
 */
@Composable
fun StateMark(
    state: MarkState,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    square: Boolean = false,
) {
    val shape = if (square) RoundedCornerShape(size * 0.28f) else CircleShape
    val ink3 = Roles.ink3
    when (state) {
        MarkState.NOT_THAT_DAY -> Box(modifier.size(size), contentAlignment = Alignment.Center) {
            Box(Modifier.size(4.dp).clip(CircleShape).background(ink3.copy(alpha = 0.7f)))
        }
        MarkState.PLANNED -> Box(
            modifier
                .size(size)
                .elevation(Elevation.E1, shape)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface),
        )
        MarkState.KEPT, MarkState.NOW -> Box(
            modifier.size(size).clip(shape).background(if (state == MarkState.NOW) Roles.now else color),
        )
        MarkState.MISSED -> Canvas(modifier.size(size)) {
            val stroke = 2.dp.toPx()
            val inset = stroke / 2f
            if (square) {
                drawRoundRect(
                    color = ink3,
                    topLeft = Offset(inset, inset),
                    size = Size(this.size.width - stroke, this.size.height - stroke),
                    cornerRadius = CornerRadius(this.size.width * 0.28f),
                    style = Stroke(stroke),
                )
            } else {
                drawCircle(color = ink3, radius = this.size.minDimension / 2f - inset, style = Stroke(stroke))
            }
        }
    }
}
