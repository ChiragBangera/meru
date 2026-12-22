package com.chiraglabs.meru.ui.calendar

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.ui.components.LiveButton
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.isDarkScheme

private val BAR = 56.dp

/** How much of the top of a view the small bar covers. */
const val SMALL_TOP = 56f

/** A Calendar view whose [top] scrolls away with it. Once it has, the small [bar] stands in for it. */
@Composable
fun TuckingPage(scroll: ScrollState, top: @Composable () -> Unit, bar: @Composable () -> Unit, scrollable: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    var topHeight by remember { mutableIntStateOf(Int.MAX_VALUE) }
    val barHeight = with(LocalDensity.current) { BAR.roundToPx() }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll, enabled = scrollable)) {
            Box(Modifier.onSizeChanged { topHeight = it.height }) { top() }
            content()
        }
        val tucked by remember(barHeight) { derivedStateOf { scroll.value > topHeight - barHeight } }
        AnimatedVisibility(tucked, enter = fadeIn(MotionTokens.press()), exit = fadeOut(MotionTokens.press())) { bar() }
    }
}

/** "Tue 22 December" over "NEXT · CLIENT CALL AT 2", ‹ › and the mic. Tapping the date brings the whole top back. */
@Composable
fun SmallTop(title: String, words: String, previous: String, next: String, onPrevious: () -> Unit, onNext: () -> Unit, onTop: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth()) {
        // A tap between its buttons stays on the bar, not on the hour under it.
        Row(Modifier.fillMaxWidth().background(scheme.background).pointerInput(Unit) { detectTapGestures {} }.heightIn(min = BAR).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).heightIn(min = BAR).clickable(role = Role.Button, onClickLabel = "Show the top of Calendar", onClick = onTop).padding(start = 20.dp, end = 8.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                BasicText(
                    title, maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 17.sp),
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.ExtraBold, color = scheme.onSurface),
                )
                Text(words, style = MeruMono.kicker.copy(fontSize = 10.5.sp, lineHeight = 14.sp, letterSpacing = 0.sp), color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onPrevious, Modifier.size(44.dp)) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, previous, Modifier.size(20.dp), tint = scheme.onSurface) }
            IconButton(onNext, Modifier.size(44.dp)) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, next, Modifier.size(20.dp), tint = scheme.onSurface) }
            LiveButton()
        }
        Box(
            Modifier.align(Alignment.BottomStart).offset(y = 8.dp).fillMaxWidth().height(8.dp)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = if (isDarkScheme) 0.35f else 0.08f), Color.Transparent))),
        )
    }
}

/**
 * Habits · Tasks · Events: what's on the calendar, and the switch for each. Events only while calendars are on.
 * [onPlan] is the way to planning the day shown, at the end of the row.
 */
@Composable
fun LayerRow(hidden: Set<Layer>, events: Boolean, onChange: (Set<Layer>) -> Unit, modifier: Modifier = Modifier, onPlan: (() -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().padding(end = if (onPlan != null) 20.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = if (onPlan != null) 8.dp else 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Layer.entries.filter { it != Layer.EVENTS || events }.forEach { layer ->
                val shown = layer !in hidden
                val shape = RoundedCornerShape(16.dp)
                Box(
                    Modifier.heightIn(min = 44.dp)
                        .toggleable(shown, role = Role.Checkbox) { onChange(if (it) hidden - layer else hidden + layer) }
                        .semantics { stateDescription = if (shown) "shown" else "hidden" },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        Modifier.heightIn(min = 32.dp).clip(shape).background(if (shown) scheme.surface else Color.Transparent).border(1.dp, scheme.outline, shape).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        when (layer) {
                            Layer.HABITS -> Box(Modifier.size(10.dp).clip(CircleShape).background(if (isDarkScheme) Color(0xFFB0ADFB) else Color(0xFF716CBB)))
                            Layer.TASKS -> ItemMark(ItemLook.TASK, null, itemPaint(ItemLook.TASK, null), size = 10.dp)
                            Layer.EVENTS -> EventMark(scheme.onSurfaceVariant.toArgb(), 11.dp)
                        }
                        Text(
                            layer.label,
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold, textDecoration = if (shown) null else TextDecoration.LineThrough),
                            color = if (shown) scheme.onSurface else Roles.ink3,
                        )
                    }
                }
            }
        }
        if (onPlan != null) Box(Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClickLabel = "Plan this day", onClick = onPlan), contentAlignment = Alignment.Center) {
            Row(
                Modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(16.dp)).background(scheme.onSurface).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(CalIcons.Plan, null, tint = scheme.background, modifier = Modifier.size(15.dp))
                Text("Plan", style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold), color = scheme.background)
            }
        }
    }
}
