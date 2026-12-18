package com.chiraglabs.meru.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.theme.MeruMono

/**
 * Screen header (Build plan §3): a mono kicker with the period and progress
 * ("TUE, OCT 6 · 2 KEPT"), ‹ › or tools on the right, the 32 sp title, then an
 * optional line and an optional control beneath (usually [MeruSegmented]).
 *
 * Depth instead of lines: once content scrolls under it ([scrolled]) a soft
 * shade fades in below, never a hairline.
 */
@Composable
fun MeruScreenHeader(
    kicker: String,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    scrolled: Boolean = false,
    tools: (@Composable RowScope.() -> Unit)? = null,
    titleAction: (@Composable () -> Unit)? = null,
    below: (@Composable () -> Unit)? = null,
) {
    val shade by animateFloatAsState(
        targetValue = if (scrolled) 1f else 0f,
        animationSpec = MotionTokens.standard(),
        label = "header.shade",
    )
    val ink = MaterialTheme.colorScheme.onSurface

    // zIndex so the shade can fall over the content below the header.
    Box(modifier.fillMaxWidth().zIndex(1f)) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().height(44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // At large font sizes a long kicker shrinks to fit instead of being cut off.
                val kickerColor = MaterialTheme.colorScheme.onSurfaceVariant
                androidx.compose.foundation.text.BasicText(
                    text = kicker.uppercase(),
                    style = MeruMono.kicker.copy(color = kickerColor),
                    maxLines = 1,
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = MeruMono.kicker.fontSize),
                    modifier = Modifier.weight(1f),
                )
                if (tools != null) {
                    // Tools are 44 dp targets; pull the last one onto the gutter.
                    Row(Modifier.offset(x = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        LiveButton()
                        tools()
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.displayLarge,
                    color = ink,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                titleAction?.invoke()
            }
            if (subtitle != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (below != null) {
                Spacer(Modifier.height(14.dp))
                below()
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .offset(y = 8.dp)
                .fillMaxWidth()
                .height(8.dp)
                .graphicsLayer { alpha = shade }
                .background(Brush.verticalGradient(listOf(ink.copy(alpha = 0.06f), ink.copy(alpha = 0f)))),
        )
    }
}

/** A 44 dp header tool (share, settings, ‹ ›), drawn in secondary ink. */
@Composable
fun HeaderTool(icon: ImageVector, contentDescription: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(44.dp)) {
        Icon(icon, contentDescription, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(21.dp))
    }
}
