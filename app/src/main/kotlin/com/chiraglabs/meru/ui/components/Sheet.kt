package com.chiraglabs.meru.ui.components

import androidx.compose.foundation.background
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.chiraglabs.meru.ui.theme.MotionTokens
import com.chiraglabs.meru.ui.theme.rememberReduceMotion
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.elevation
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

val SheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

/**
 * Sheet (Build plan §3): paper, 28 radius, a grabber. Pair it with
 * [SheetScaffold] for the title row and the sticky primary button.
 *
 * Our own motion, not Material's: Material's sheet rises on a soft spring
 * that eases in and out, so it hesitates and then drifts, slow for no
 * reason. This one comes in on an ease-out (full speed at once, then it
 * settles) and leaves on an ease-in (it speeds up and is gone). The scrim
 * fades with it. Drag the grabber or pull down from the top of the content
 * to close; scrolled content scrolls first.
 *
 * [canSwipeAway] false (a sheet with unsaved edits): a drag, scrim tap or
 * back calls [onDismissRequest] straight away so the caller can ask, and the
 * sheet springs back. [handleBack] false leaves back to the content's own
 * BackHandler (sub-pages).
 */
@Composable
fun MeruSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    canSwipeAway: Boolean = true,
    handleBack: Boolean = true,
    /** Paper by default; the older Tasks/Share/Tags sheets sit on the white surface. */
    containerColor: Color = MaterialTheme.colorScheme.background,
    /** Sheets that draw their own header leave the grabber out. */
    grabber: Boolean = true,
    /**
     * Calendar's Add at a time keeps the timeline behind it in full view: no
     * dimming, and a shadow above the sheet instead (board CalendarCreate).
     */
    dims: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val reduce = rememberReduceMotion()
    val latestDismiss by rememberUpdatedState(onDismissRequest)
    val latestCanSwipe by rememberUpdatedState(canSwipeAway)
    // How much of the sheet is pushed below the screen: 1 = hidden, 0 = open.
    val hidden = remember { Animatable(1f) }
    // Reduce motion: the sheet doesn't travel, it fades in and out over 150 ms.
    val fade = remember { Animatable(if (reduce) 0f else 1f) }
    var sheetHeight by remember { mutableFloatStateOf(0f) }
    var closing by remember { mutableStateOf(false) }

    fun close() {
        if (closing) return
        if (!latestCanSwipe) {
            scope.launch { hidden.animateTo(0f, MotionTokens.sheetIn()) }
            latestDismiss()
            return
        }
        closing = true
        scope.launch {
            if (reduce) fade.animateTo(0f, MotionTokens.reduced()) else hidden.animateTo(1f, MotionTokens.sheetOut())
            latestDismiss()
        }
    }

    fun dragBy(dy: Float) {
        if (closing || sheetHeight <= 0f) return
        scope.launch { hidden.snapTo((hidden.value + dy / sheetHeight).coerceIn(0f, 1f)) }
    }

    fun release(velocity: Float) {
        if (closing) return
        if (hidden.value > 0.3f || (velocity > 1800f && hidden.value > 0.02f)) {
            close()
        } else if (hidden.value > 0f) {
            scope.launch { hidden.animateTo(0f, MotionTokens.sheetIn()) }
        }
    }

    LaunchedEffect(Unit) {
        if (reduce) {
            hidden.snapTo(0f)
            fade.animateTo(1f, MotionTokens.reduced())
        } else {
            hidden.animateTo(0f, MotionTokens.sheetIn())
        }
    }

    // Pull down at the top of scrolled content moves the sheet; pushing it back up
    // returns it before the content scrolls again.
    val nested = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0f || hidden.value <= 0f) return Offset.Zero
                dragBy(available.y)
                return Offset(0f, available.y)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                dragBy(available.y)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (hidden.value <= 0f) return Velocity.Zero
                release(available.y)
                return available
            }
        }
    }

    Dialog(
        onDismissRequest = { if (handleBack) close() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = handleBack,
            dismissOnClickOutside = false,
        ),
    ) {
        // The window itself neither dims nor animates: the scrim and the sheet do.
        val dialogView = LocalView.current
        val window = (dialogView.parent as? DialogWindowProvider)?.window
        val dark = com.chiraglabs.meru.ui.theme.isDarkScheme
        SideEffect {
            window?.setDimAmount(0f)
            window?.setWindowAnimations(0)
            // An edge-to-edge dialog window starts with light bar icons; keep the app's.
            window?.let {
                androidx.core.view.WindowCompat.getInsetsController(it, dialogView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
        val scrim = MaterialTheme.colorScheme.scrim.copy(alpha = if (dims) 0.32f else 0f)
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = (1f - hidden.value) * fade.value }
                    .background(scrim)
                    .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Close sheet") { close() }
                    .semantics { contentDescription = "Close sheet" },
            )
            Column(
                modifier
                    .align(Alignment.BottomCenter)
                    // The sheet stops below the status bar, as Material's did.
                    .statusBarsPadding()
                    .fillMaxWidth()
                    .onSizeChanged { sheetHeight = it.height.toFloat() }
                    .graphicsLayer {
                        translationY = hidden.value * size.height
                        alpha = fade.value
                    }
                    .then(if (dims) Modifier else Modifier.shadow(24.dp, SheetShape, ambientColor = Color(0xFF1A1814), spotColor = Color(0xFF1A1814)))
                    .clip(SheetShape)
                    .background(containerColor)
                    // Taps on the sheet never reach the scrim.
                    .clickable(remember { MutableInteractionSource() }, indication = null) {}
                    .draggable(
                        state = rememberDraggableState { dragBy(it) },
                        orientation = Orientation.Vertical,
                        onDragStopped = { release(it) },
                    )
                    .nestedScroll(nested)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
            ) {
                if (grabber) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Grabber() }
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                    content()
                }
            }
        }
    }
}

/** 36 × 4 grabber, 10 dp from the top edge. */
@Composable
fun Grabber(modifier: Modifier = Modifier) {
    Box(
        modifier
            // The sheet makes its handle tappable (expand, collapse); TalkBack needs a name for it.
            .semantics { contentDescription = "Drag handle" }
            .padding(top = 10.dp, bottom = 2.dp)
            .size(width = 36.dp, height = 4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Roles.grabber),
    )
}

/**
 * Inside a sheet: an 18 sp title with a close button, scrolling content, and a
 * sticky primary button over a paper fade so the last field never hides
 * behind it.
 */
@Composable
fun SheetScaffold(
    title: String,
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null,
    /** A sub-sheet: a back chevron on the left and the title in the middle (Schedule board). */
    onBack: (() -> Unit)? = null,
    primaryLabel: String? = null,
    primaryIcon: ImageVector? = null,
    primaryEnabled: Boolean = true,
    onPrimary: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val paper = MaterialTheme.colorScheme.background
    Box(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().height(48.dp).padding(start = if (onBack != null) 8.dp else 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface)
                    }
                }
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = if (onBack != null) TextAlign.Center else null,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                // Balances the back button so the title sits in the middle.
                if (onBack != null && onClose == null) Spacer(Modifier.width(44.dp))
                if (onClose != null) {
                    IconButton(onClick = onClose, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = if (primaryLabel != null) 100.dp else 24.dp),
                content = content,
            )
        }
        if (primaryLabel != null) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(0f to paper.copy(alpha = 0f), 0.3f to paper))
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
            ) {
                PrimaryButton(primaryLabel, onPrimary, enabled = primaryEnabled, icon = primaryIcon)
            }
        }
    }
}

private val ButtonShape = RoundedCornerShape(18.dp)

/** The primary action: ink, 56 dp, 18 radius, e2. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val container = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest
    val content = if (enabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .then(if (enabled) Modifier.elevation(Elevation.E2, ButtonShape) else Modifier)
            .clip(ButtonShape)
            .background(container)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = content, style = MaterialTheme.typography.titleMedium, maxLines = 1)
    }
}
