package com.chiraglabs.meru.ui.today

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.theme.isDarkScheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val ActionWidth = 84.dp
private val TrackShape = RoundedCornerShape(20.dp)

/**
 * Undo board: drag a habit's card right to show Pause and Archive behind it.
 * TalkBack gets both as custom actions on the card.
 */
@Composable
internal fun SwipeActions(
    enabled: Boolean,
    onPause: () -> Unit,
    onArchive: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        Box(modifier) { content() }
        return
    }
    val max = with(LocalDensity.current) { (ActionWidth * 2).toPx() }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val reduce = com.chiraglabs.meru.ui.theme.rememberReduceMotion()
    fun close(then: () -> Unit = {}) {
        scope.launch { if (reduce) offset.snapTo(0f) else offset.animateTo(0f, MotionTokens.sheetOut()) }
        then()
    }
    val dark = isDarkScheme
    Box(modifier) {
        val open = offset.value / max
        Row(
            Modifier
                .matchParentSize()
                .alpha(if (open > 0f) 1f else 0f)
                .clip(TrackShape)
                .background(if (dark) MaterialTheme.colorScheme.surfaceContainerHighest else InkSaffron.Sunken),
        ) {
            ActionButton("Pause", Icons.Rounded.Pause, if (dark) Color(0xFFF5F3EE) else InkSaffron.Ink, if (dark) InkSaffron.Ink else Color(0xFFF5F3EE)) { close(onPause) }
            ActionButton("Archive", Icons.Rounded.Archive, if (dark) Color(0xFFB5AFA4) else Color(0xFF5F5B53), if (dark) InkSaffron.Ink else Color(0xFFF5F3EE)) { close(onArchive) }
        }
        Box(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { d -> scope.launch { offset.snapTo((offset.value + d).coerceIn(0f, max)) } },
                    onDragStopped = { v ->
                        val target = if (offset.value > max / 2 || v > 1200f) max else 0f
                        if (reduce) offset.snapTo(target) else offset.animateTo(target, if (target > 0f) MotionTokens.sheetIn() else MotionTokens.sheetOut())
                    },
                )
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction("Pause") { onPause(); true },
                        CustomAccessibilityAction("Archive") { onArchive(); true },
                    )
                },
        ) { content() }
    }
}

@Composable
private fun ActionButton(label: String, icon: ImageVector, bg: Color, fg: Color, onClick: () -> Unit) {
    Column(
        Modifier
            .width(ActionWidth)
            .fillMaxHeight()
            .background(bg)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(18.dp))
        Text(
            label,
            color = fg,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.sp),
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** Where a paused or archived row was, held while its Undo is offered: "Read was here". */
@Composable
internal fun WasHere(title: String) {
    val line = if (isDarkScheme) Color(0xFF3A3631) else Color(0xFFDAD5CA)
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(12.dp)
                .border(1.5.dp, line, TrackShape),
        )
        Text(
            "$title was here",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

