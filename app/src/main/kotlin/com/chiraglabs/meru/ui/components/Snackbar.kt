package com.chiraglabs.meru.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.theme.elevation
import com.chiraglabs.meru.ui.theme.isDarkScheme

/** The app's one snackbar host, so any screen can offer Undo. */
val LocalSnackbarHost = staticCompositionLocalOf<SnackbarHostState> { error("No SnackbarHostState provided") }

/** A message with an optional second line ("Paused days don't count against strength"). */
private class MeruVisuals(
    override val message: String,
    val detail: String?,
    override val actionLabel: String?,
) : SnackbarVisuals {
    override val withDismissAction: Boolean = false
    override val duration: SnackbarDuration =
        if (actionLabel != null) SnackbarDuration.Indefinite else SnackbarDuration.Short
}

/**
 * Show [message] with Undo for 5 s (the bar drains as it goes). Returns true
 * when the person tapped Undo. Every log, move, pause and archive uses this.
 */
suspend fun SnackbarHostState.showUndo(message: String, detail: String? = null): Boolean =
    showSnackbar(MeruVisuals(message, detail, "Undo")) == SnackbarResult.ActionPerformed

/** Waits on Undo for things that close right after acting (sheets, pages), so the offer outlives them. */
private object UndoScope : kotlinx.coroutines.CoroutineScope by kotlinx.coroutines.MainScope()

/** Show [message] with Undo; [undo] runs if it's tapped, even after the caller has left the screen. */
fun SnackbarHostState.offerUndo(message: String, detail: String? = null, undo: suspend () -> Unit) {
    UndoScope.launch {
        currentSnackbarData?.dismiss()
        if (showUndo(message, detail)) undo()
    }
}

/** Show [message] with nothing to undo. */
fun SnackbarHostState.offerNote(message: String) {
    UndoScope.launch {
        currentSnackbarData?.dismiss()
        showNote(message)
    }
}

/** A plain confirmation, no action. */
suspend fun SnackbarHostState.showNote(message: String, detail: String? = null) {
    showSnackbar(MeruVisuals(message, detail, null))
}

/** Hosts [MeruSnackbar]; place it 16 dp from the sides, above the dock. */
@Composable
fun MeruSnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(hostState, modifier) { data -> MeruSnackbar(data) }
}

private val SnackShape = RoundedCornerShape(18.dp)

/**
 * Snackbar with Undo (Build plan §3): ink, 18 radius, saffron "Undo", and a
 * 3 dp bar that drains over the 5 s undo window. Inverts in dark.
 */
@Composable
fun MeruSnackbar(data: SnackbarData, modifier: Modifier = Modifier) {
    val visuals = data.visuals
    val detail = (visuals as? MeruVisuals)?.detail
    val action = visuals.actionLabel
    val dark = isDarkScheme
    val container = MaterialTheme.colorScheme.inverseSurface
    val content = MaterialTheme.colorScheme.inverseOnSurface
    val accent = if (dark) InkSaffron.SaffronText else InkSaffron.SaffronLight
    val remaining = remember(data) { Animatable(1f) }

    if (action != null) {
        LaunchedEffect(data) {
            remaining.animateTo(0f, tween(MotionTokens.UndoWindowMillis.toInt(), easing = LinearEasing))
            data.dismiss()
        }
    }

    Column(
        modifier = modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .elevation(Elevation.E3, SnackShape)
            .clip(SnackShape)
            .background(container)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp)
                .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(visuals.message, color = content, style = MaterialTheme.typography.titleSmall)
                if (detail != null) {
                    Text(detail, color = content.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (action != null) {
                Box(
                    Modifier
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { data.performAction() }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(action, color = accent, style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        if (action != null) {
            Box(Modifier.fillMaxWidth().height(3.dp).background(content.copy(alpha = 0.18f))) {
                Box(Modifier.fillMaxWidth(remaining.value).height(3.dp).background(accent))
            }
        }
    }
}
