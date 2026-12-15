package com.chiraglabs.meru.ui.meru

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.chiraglabs.meru.meru.BeadEdge
import com.chiraglabs.meru.meru.BeadPose
import com.chiraglabs.meru.meru.DayCardFrame
import com.chiraglabs.meru.meru.MeruAction
import com.chiraglabs.meru.meru.MeruButton
import com.chiraglabs.meru.meru.TasksFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The day card over the app you're in (0.3 plan, decision 6; DayCard03 board,
 * Flows and Motion boards). One full-screen window: a 30% scrim, the bead
 * risen to the top, the card scaling out of it, and the snackbar. Focusable
 * while open, so Back closes it. The bead's own windows hide meanwhile: this
 * window draws the bead, so it sits above the card without being re-added.
 *
 * Five ways out, none needing anything finished: Close, a tap outside, the
 * bead, Back, or 20 s untouched (never while TalkBack explores by touch: its
 * swipes and double taps aren't touches, and it closed mid-read); Start and
 * Open Meru close it too. Within a minute it reopens on the same row (UX
 * pass 14). Main thread only.
 */
object CardWindow {

    /** What a card action does beyond the card: run it, open Meru, and so on. */
    interface Host {
        /** Runs [b]; returns its Undo for the snackbar. */
        suspend fun act(b: MeruButton): Intent?
        fun undo(undo: Intent)
        fun openApp(key: String?)

        /** Opens the app for [action]: tomorrow's plan, or last night to go through. */
        fun openFor(action: MeruAction)
        /** The card has closed: the bead's own windows come back. */
        fun closed()

        /** Quick add: saves [task] the way the app's Quick add does; returns its id, or null. */
        suspend fun addTask(task: com.chiraglabs.meru.data.TaskEntity): Long? = null
        /** Quick add's Undo: the task just added goes. */
        fun removeTask(id: Long) = Unit
        /** "Notes, checklist and more in Meru": the app's task editor, starting from [quick]. */
        fun openNewTask(quick: com.chiraglabs.meru.meru.MeruQuick) = Unit
    }

    private val main = Handler(Looper.getMainLooper())
    private val ui = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main)

    private var root: FrameLayout? = null
    private var host: Host? = null
    private var owner: CardOwner? = null
    private var backCallback: Any? = null

    private val frame = mutableStateOf<DayCardFrame?>(null)
    /** 5 Nov: the Tasks page beside the habits. */
    private val tasks = mutableStateOf<TasksFrame?>(null)
    private val screen = mutableStateOf<BeadScreen?>(null)
    /** Where the bead rests on screen, px: it rises from here and settles back. */
    private var restAt = Offset.Zero
    private val rev = mutableIntStateOf(0)
    private val closing = mutableStateOf(false)
    private val snack = mutableStateOf<Snack?>(null)
    /** 0.4: the one ask for Usage access shows on the card until answered. */
    private val askUsage = mutableStateOf(false)
    private val askUsageName = mutableStateOf<String?>(null)

    private var cardUi = CardUi()
    private var closedAt = 0L
    private var leadKeys: List<String> = emptyList()

    /** Leave it this long untouched and it closes. */
    private const val IDLE_MS = 20_000L
    /** Within this long it reopens on the same row. */
    private const val REMEMBER_MS = 60_000L
    private const val SNACK_MS = 5_000L
    /** Prototype board: the pages start this far down, under the switch at 110. */
    private val PAGES_TOP = 166.dp

    private data class Snack(
        val words: String,
        val undo: Intent?,
        val undoButton: MeruButton? = null,
        /** Quick add's Undo: run here, not through an action. */
        val undoRun: (() -> Unit)? = null,
        val id: Long = SystemClock.uptimeMillis(),
    )

    val showing: Boolean get() = root != null

    /** The keys the card was opened on: a refresh keeps them on top. */
    val keys: List<String> get() = leadKeys

    /**
     * Opens the card over the app in front. [restCenter]: the bead's centre on
     * screen as it rests, where the card grows from.
     */
    @SuppressLint("ClickableViewAccessibility")
    fun open(context: Context, card: DayCardFrame, taskPage: TasksFrame, bead: BeadScreen, restCenter: Offset, keys: List<String>, opensOnTasks: Boolean, host: Host): Boolean {
        val app = context.applicationContext
        if (root != null) {
            update(card, taskPage, bead)
            return true
        }
        this.host = host
        leadKeys = keys
        restAt = restCenter
        val recent = SystemClock.uptimeMillis() - closedAt <= REMEMBER_MS
        if (!recent || keys.isNotEmpty() || card.morning) cardUi = CardUi()
        // Day 01: the morning card opens on the overdue task, its choices showing.
        if (card.morning) card.overdue.firstOrNull()?.let { cardUi.openRow = it.key }
        cardUi.page = com.chiraglabs.meru.meru.MeruEngine.cardPage(keys, card.morning, recent, cardUi.page, opensOnTasks)
        // A task coming due opens Tasks with it under Due now, its row open.
        keys.firstOrNull()?.takeIf { it.startsWith("t:") }?.let { cardUi.taskOpenRow = it }
        frame.value = card
        tasks.value = taskPage
        screen.value = bead
        closing.value = false
        askUsage.value = false
        ui.launch {
            val p = com.chiraglabs.meru.meru.MeruPrefs(app)
            askUsageName.value = p.usageAskName.first()
            askUsage.value = p.usageAskDue.first() && !com.chiraglabs.meru.meru.MeruPauses.granted(app)
        }
        snack.value = null
        val o = CardOwner().also { it.start(); owner = it }
        val compose = ComposeView(app).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setContent { CardScene() }
        }
        val r = object : FrameLayout(app) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP) back()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }

            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                touched()
                return super.dispatchTouchEvent(ev)
            }

            // TalkBack's explore by touch arrives as hover, not touch.
            override fun dispatchHoverEvent(ev: MotionEvent): Boolean {
                touched()
                return super.dispatchHoverEvent(ev)
            }

            // Other accessibility services (Switch Access, a keyboard) move focus or click without touching.
            override fun requestSendAccessibilityEvent(child: View, event: android.view.accessibility.AccessibilityEvent): Boolean {
                if (event.eventType in personal) touched()
                return super.requestSendAccessibilityEvent(child, event)
            }
        }
        // Compose looks for the lifecycle from the window's root view.
        r.setViewTreeLifecycleOwner(o)
        r.setViewTreeSavedStateRegistryOwner(o)
        r.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            windowAnimations = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
            // Android 14+ only: the call does not exist on 13.
            if (Build.VERSION.SDK_INT >= 34) setCanPlayMoveAnimation(false)
            // Quick add types here: the keyboard comes only when the field is tapped, and the
            // card reads its height (WindowInsets.ime) to lift above it.
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            title = "Meru card"
        }
        try {
            app.getSystemService(WindowManager::class.java).addView(r, p)
        } catch (e: RuntimeException) {
            com.chiraglabs.meru.meru.MeruTrace.log(app, "card window refused: ${e.javaClass.simpleName} ${e.message}")
            owner?.stop(); owner = null
            return false
        }
        root = r
        // Android 13 and up send Back to a callback, not a key (slice 0).
        if (Build.VERSION.SDK_INT >= 33) {
            r.post {
                val d = r.findOnBackInvokedDispatcher() ?: return@post
                val cb = OnBackInvokedCallback { back() }
                d.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
                backCallback = cb
            }
        }
        touched()
        return true
    }

    /** Dev app: the card's accessibility tree as TalkBack gets it (words, clickable, actions). Main thread. */
    fun describeAccessibility(): List<String> {
        val r = root ?: return emptyList()
        val out = ArrayList<String>()
        fun walk(v: View) {
            val provider = v.accessibilityNodeProvider
            if (provider != null) {
                fun node(id: Int, depth: Int) {
                    val n = provider.createAccessibilityNodeInfo(id) ?: return
                    val words = listOfNotNull(n.text?.toString(), n.contentDescription?.toString()).joinToString(" / ")
                    val acts = n.actionList.mapNotNull { a -> a.label?.toString() ?: when (a.id) { android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK -> "click"; else -> null } }
                    if (words.isNotEmpty() || n.isClickable) out += "  ".repeat(depth) + "'$words' ${n.className?.toString()?.substringAfterLast('.')} clickable=${n.isClickable} ${acts}"
                    for (i in 0 until n.childCount) {
                        val childId = runCatching { n.javaClass.getMethod("getChildId", Int::class.javaPrimitiveType).invoke(n, i) as Long }.getOrNull() ?: continue
                        node((childId and 0xFFFFFFFFL).toInt(), depth + 1)
                    }
                }
                node(android.view.accessibility.AccessibilityNodeProvider.HOST_VIEW_ID, 0)
                return
            }
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(r)
        return out
    }

    /** A new frame while open: the card follows the day, keeping what's open. */
    fun update(card: DayCardFrame, taskPage: TasksFrame, bead: BeadScreen) {
        if (root == null) return
        // A row kept elsewhere that left the list closes; one kept here stays struck through.
        cardUi.openRow?.let { if (!cardUi.hasRow(card, it)) cardUi.openRow = null }
        cardUi.taskOpenRow?.let { k -> if (taskPage.sections.none { g -> g.rows.any { it.key == k } } && k !in cardUi.justDoneTasks) cardUi.taskOpenRow = null }
        frame.value = card
        tasks.value = taskPage
        screen.value = bead
        rev.intValue++
    }

    /** Closes it: the card goes back into the bead and the bead back to its height (ease-in, 180 ms). */
    fun close(why: String) {
        val r = root ?: return
        if (closing.value) return
        closing.value = true
        main.removeCallbacks(idle)
        val still = screen.value?.still == true
        // A frame past the exit, so its last frame (the card gone) is on screen first.
        main.postDelayed({ remove(r) }, if (still) MeruMotion.REDUCED_MS.toLong() else MeruMotion.EXIT_MS + 20L)
        com.chiraglabs.meru.meru.MeruTrace.log(r.context, "card closed: $why")
    }

    private fun remove(r: View) {
        if (root !== r) return
        val app = r.context
        if (Build.VERSION.SDK_INT >= 33) {
            (backCallback as? OnBackInvokedCallback)?.let { cb -> runCatching { r.findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(cb) } }
        }
        backCallback = null
        runCatching { app.getSystemService(WindowManager::class.java).removeViewImmediate(r) }
        root = null
        owner?.stop()
        owner = null
        ui.coroutineContext.cancelChildren()
        closedAt = SystemClock.uptimeMillis()
        cardUi.clearDone()
        cardUi.addFocused = false
        cardUi.freshTask = null
        snack.value = null
        val h = host
        host = null
        h?.closed()
    }

    /** Back: typing a task, the first one closes the keyboard and the chips; then the card. */
    private fun back() {
        if (cardUi.addFocused) {
            act(CardAct.AddFocus(false))
            return
        }
        close("back")
    }

    private val idle = Runnable { close("20 s untouched") }

    private fun touched() {
        main.removeCallbacks(idle)
        val r = root ?: return
        // Typing goes to the keyboard, not this window: never close on someone mid-task.
        if (cardUi.addFocused) return
        // Someone moving through the card with TalkBack is still using it, untouched or not.
        if (exploringByTouch(r.context)) return
        main.postDelayed(idle, IDLE_MS)
    }

    /** Accessibility events that only a person moving through the card makes. */
    private val personal = setOf(
        android.view.accessibility.AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED,
        android.view.accessibility.AccessibilityEvent.TYPE_VIEW_CLICKED,
        android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED,
        android.view.accessibility.AccessibilityEvent.TYPE_VIEW_HOVER_ENTER,
    )

    private fun exploringByTouch(context: Context): Boolean =
        context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.isTouchExplorationEnabled == true

    /** [ms], or longer if the person asked Android for more time to act (Accessibility, Time to take action). */
    private fun timeoutFor(context: Context?, ms: Long): Long {
        if (context == null) return ms
        val am = context.getSystemService(android.view.accessibility.AccessibilityManager::class.java) ?: return ms
        return am.getRecommendedTimeoutMillis(
            ms.toInt(),
            android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS or android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT,
        ).toLong()
    }

    // ── Acting ──────────────────────────────────────────────────────────

    private fun act(a: CardAct) {
        val h = host ?: return
        // A TalkBack double tap acts without a touch.
        touched()
        when (a) {
            CardAct.Close -> close("close")
            is CardAct.OpenApp -> {
                h.openApp(a.key)
                close("open Meru")
            }
            CardAct.ToggleFinished -> {
                cardUi.finishedOpen = !cardUi.finishedOpen
                rev.intValue++
            }
            is CardAct.ToggleRow -> {
                // One row open at a time.
                cardUi.openRow = if (cardUi.openRow == a.key) null else a.key
                rev.intValue++
            }
            is CardAct.Button -> press(a, h)
            is CardAct.Page -> {
                cardUi.page = a.page.coerceIn(0, 1)
                // Off the Tasks page, the field lets go (and the keyboard goes).
                if (cardUi.page != 1) cardUi.addFocused = false
                rev.intValue++
            }
            is CardAct.Quick -> {
                cardUi.quick = a.quick
                rev.intValue++
            }
            is CardAct.AddFocus -> {
                cardUi.addFocused = a.on
                if (a.on) cardUi.taskOpenRow = null
                rev.intValue++
                if (!a.on) touched()
            }
            CardAct.AddSave -> addTask(h)
            CardAct.AddMore -> {
                val q = cardUi.quick
                cardUi.quick = com.chiraglabs.meru.meru.MeruQuick()
                cardUi.addFocused = false
                h.openNewTask(q)
                close("more in Meru")
            }
            is CardAct.ToggleTask -> {
                cardUi.taskOpenRow = if (cardUi.taskOpenRow == a.key) null else a.key
                rev.intValue++
            }
            is CardAct.Task -> pressTask(a, h)
            is CardAct.AskUsage -> {
                val app = root?.context?.applicationContext ?: return
                askUsage.value = false
                if (a.allow) {
                    // The app's own page explains what Meru sees, then opens Android's.
                    runCatching {
                        app.startActivity(
                            android.content.Intent(app, com.chiraglabs.meru.MainActivity::class.java)
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                .putExtra(com.chiraglabs.meru.MainActivity.EXTRA_OPEN_TAB, "settings/meru/usage"),
                        )
                    }
                    close("usage access")
                } else {
                    ui.launch { com.chiraglabs.meru.meru.MeruPrefs(app).setUsageAskDone() }
                }
            }
        }
    }

    private fun press(a: CardAct.Button, h: Host) {
        val b = a.button
        val f = frame.value ?: return
        when (b.action) {
            // Start closes the card: the timer lives on the bead (UX pass 10). Tuck hides it.
            MeruAction.START, MeruAction.TUCK, MeruAction.TUCK_TOMORROW, MeruAction.WAKE -> {
                ui.launch { h.act(b) }
                close(b.action.name.lowercase())
                return
            }
            // Day 13's Shape it and Day 01's Go through open Meru where they belong.
            MeruAction.SHAPE_TOMORROW, MeruAction.CHECKIN_GO_THROUGH -> {
                close(b.action.name.lowercase())
                h.openFor(b.action)
                return
            }
            else -> Unit
        }
        val keeps = b.action == MeruAction.DONE || b.action == MeruAction.TASK_DONE || b.action == MeruAction.ALL_STEPS
        if (keeps) {
            // Kept from a row: it stays where it was, struck through (CardEarly).
            b.key?.let { cardUi.keepInPlace(f, it) }
            if (cardUi.openRow == b.key) cardUi.openRow = null
            root?.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        }
        rev.intValue++
        val words = snackWords(a)
        val name = a.name
        ui.launch {
            val undo = h.act(b)
            when {
                b.action == MeruAction.NOT_TODAY -> showSnack(Snack(words, null, MeruButton("Undo", MeruAction.UNDO_ITEM, b.key)))
                b.action == MeruAction.UNDO_ITEM -> showSnack(Snack("$name is back", null))
                undo != null || words.isNotEmpty() -> showSnack(Snack(words, undo))
            }
        }
    }

    /** 5 Nov, the Tasks page: tick (or untick) a task, or send it to tomorrow; each with its snack and Undo. */
    private fun pressTask(a: CardAct.Task, h: Host) {
        val b = a.button
        val t = tasks.value ?: return
        val key = b.key ?: return
        when (b.action) {
            MeruAction.TASK_DONE -> {
                // Ticked here: it stays where it was, struck through, until the card closes.
                cardUi.keepTaskInPlace(t, key)
                root?.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            }
            MeruAction.TASK_NOT_DONE -> cardUi.justDoneTasks.remove(key)
            else -> Unit
        }
        cardUi.taskOpenRow = null
        rev.intValue++
        ui.launch {
            val undo = h.act(b)
            when (b.action) {
                MeruAction.TASK_DONE -> showSnack(Snack("${a.name} done", undo))
                MeruAction.TASK_TOMORROW -> showSnack(Snack("${a.name}: tomorrow", undo))
                else -> Unit
            }
        }
    }

    /**
     * Quick add's Add: saves it, empties the field for the next one (it stays open),
     * "Added to Tomorrow, 10:00 am" with Undo, and the new row flashes once.
     */
    private fun addTask(h: Host) {
        val q = cardUi.quick
        if (!q.hasText) return
        val now = java.time.LocalDateTime.now()
        val draft = q.draft(now)
        if (draft.title.isBlank()) return
        val task = q.toTask(now)
        val is24 = root?.context?.let { android.text.format.DateFormat.is24HourFormat(it) } ?: false
        val words = "Added to " + com.chiraglabs.meru.meru.MeruQuick.whenWords(draft, now.toLocalDate(), is24)
        cardUi.quick = q.cleared()
        rev.intValue++
        root?.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        ui.launch {
            val id = h.addTask(task) ?: return@launch
            cardUi.freshTask = "t:$id"
            showSnack(Snack(words, null, undoRun = {
                if (cardUi.freshTask == "t:$id") cardUi.freshTask = null
                h.removeTask(id)
            }))
        }
    }

    private fun snackWords(a: CardAct.Button): String {
        val b = a.button
        return when (b.action) {
            MeruAction.DONE, MeruAction.TASK_DONE, MeruAction.ALL_STEPS -> "${a.name} done" + if (a.early) ", early" else ""
            MeruAction.PLUS -> "+${b.amount} ${a.name}"
            MeruAction.MINUS -> "−${b.amount} ${a.name}"
            MeruAction.STEP_TOGGLE -> "Ticked: ${b.label}"
            MeruAction.NOT_TODAY -> "${a.name}: not today"
            MeruAction.LATER -> "${a.name}: " + if (b.amount >= 60) "an hour later" else "in ${if (b.amount > 0) b.amount else 15} min"
            MeruAction.TASK_TOMORROW -> "${a.name}: tomorrow"
            MeruAction.TASK_TODAY -> "${a.name}: ${b.label.lowercase()}"
            MeruAction.TIMER_PAUSE -> "Paused"
            MeruAction.TIMER_RESUME -> "Going again"
            MeruAction.TIMER_FINISH -> "${a.name} finished and logged"
            MeruAction.TIMER_CANCEL -> "${a.name} stopped, not logged"
            MeruAction.COACH_STEP_BACK -> "Meru stops blooming for ${a.name}"
            MeruAction.COACH_KEEP -> "Meru keeps blooming for ${a.name}"
            MeruAction.COACH_MOVE -> "${a.name} moves to ${b.label.removePrefix("Move to ")}"
            MeruAction.COACH_LEAVE -> "${a.name} stays where it is"
            else -> ""
        }
    }

    private fun showSnack(s: Snack) {
        snack.value = s
        main.postDelayed({ if (snack.value?.id == s.id) snack.value = null }, timeoutFor(root?.context, SNACK_MS))
    }

    private fun undoSnack() {
        val s = snack.value ?: return
        val h = host ?: return
        snack.value = null
        cardUi.clearDone()
        when {
            s.undo != null -> h.undo(s.undo)
            s.undoButton != null -> ui.launch { h.act(s.undoButton) }
            s.undoRun != null -> s.undoRun.invoke()
        }
        rev.intValue++
    }

    // ── Drawing ─────────────────────────────────────────────────────────

    @Composable
    private fun CardScene() {
        val f = frame.value ?: return
        val s = screen.value ?: return
        val still = s.still
        val density = LocalDensity.current
        val left = s.edge == BeadEdge.LEFT
        val scrim = remember { Animatable(0f) }
        val grow = remember { Animatable(.2f) }
        val shown = remember { Animatable(0f) }
        val rise = remember { Animatable(0f) }
        val isClosing = closing.value
        LaunchedEffect(isClosing) {
            if (!isClosing) {
                // Card opens: the scrim, the bead rising and the card growing out of it, all one
                // ease-out of 260 ms (full speed at once, then settle; no spring, no bounce).
                if (still) {
                    scrim.snapTo(1f); grow.snapTo(1f); shown.snapTo(1f); rise.snapTo(1f)
                } else {
                    launch { scrim.animateTo(1f, MeruMotion.open()) }
                    launch { rise.animateTo(1f, MeruMotion.open()) }
                    launch { shown.animateTo(1f, MeruMotion.open()) }
                    grow.animateTo(1f, MeruMotion.open())
                }
            } else {
                // Card closes: back into the bead and the bead back to its height, ease-in, 180 ms.
                if (still) {
                    shown.snapTo(0f); scrim.snapTo(0f)
                } else {
                    launch { scrim.animateTo(0f, MeruMotion.exit()) }
                    launch { grow.animateTo(.2f, MeruMotion.exit()) }
                    launch { shown.animateTo(0f, MeruMotion.exit()) }
                    rise.animateTo(0f, MeruMotion.exit())
                }
            }
        }
        val dark = s.dark
        val kind = if (dark) com.chiraglabs.meru.ui.meru.glass.GlassKind.SKY_DARK else com.chiraglabs.meru.ui.meru.glass.GlassKind.SKY_LIGHT
        androidx.compose.runtime.CompositionLocalProvider(LocalMeruColors provides MeruColors.of(dark)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = maxWidth
            val h = maxHeight
            // 5 Nov: no sky, no blur. The app's 40% scrim over the app you're in; a tap on it closes the card.
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer { alpha = scrim.value }
                    .background(com.chiraglabs.meru.ui.theme.SystemScrim)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { act(CardAct.Close) }
                    .semantics { contentDescription = "Close the card" },
            )
            // The bead, risen to its corner: Cards board left 336, top 54, so its centre 32 in and 76 down.
            val topY = with(density) { 76.dp.toPx() }
            val inX = with(density) { 32.dp.toPx() * s.size.scale }
            val topX = with(density) { if (left) inX else w.toPx() - inX }
            val box = with(density) { (148f * s.size.scale).dp.roundToPx() }
            Box(
                Modifier.offset {
                    val p = rise.value
                    val x = restAt.x + (topX - restAt.x) * p
                    val y = restAt.y + (topY - restAt.y) * p
                    IntOffset((x - box / 2f).roundToInt(), (y - box / 2f).roundToInt())
                }.size(with(density) { box.toDp() }),
                contentAlignment = Alignment.Center,
            ) {
                val clock = remember { mutableFloatStateOf(0f) }
                BeadOrb(
                    s.frame.copy(pose = BeadPose.OUT), s.look, dark, s.size.scale, still = true, clock,
                    Modifier.size((148f * s.size.scale).dp),
                    left = left,
                )
                Box(
                    Modifier.size((ORB_TOUCH * s.size.scale).dp)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { act(CardAct.Close) }
                        .semantics { contentDescription = "Close the card" },
                )
            }
            val nav = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
            // Prototype board: the switch at 110, the pages from 166 down, 16 in from each side,
            // the buttons (and Undo) under them.
            val cardMax = h - PAGES_TOP - nav - 16.dp
            val cardW = (w - 32.dp).coerceIn(300.dp, 420.dp)
            val wPx = with(density) { w.toPx() }
            val t = tasks.value
            val page = cardUi.page
            // The pages' place, px: 0 shows Habits, -width Tasks. A drag moves it; letting go settles it.
            val x = remember { mutableFloatStateOf(-page * wPx) }
            val settle = remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
            val dragging = remember { mutableStateOf(false) }
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            fun settleTo(p: Int) {
                settle.value?.cancel()
                val to = -p * wPx
                settle.value = scope.launch {
                    if (still) x.floatValue = to
                    else androidx.compose.animation.core.animate(x.floatValue, to, animationSpec = MeruMotion.page()) { v, _ -> x.floatValue = v }
                }
            }
            LaunchedEffect(page, wPx) { if (!dragging.value) settleTo(page) }
            val slack = with(density) { 40.dp.toPx() }
            val far = with(density) { 60.dp.toPx() }
            val fling = with(density) { 600.dp.toPx() }
            val drag = androidx.compose.foundation.gestures.rememberDraggableState { d ->
                x.floatValue = (x.floatValue + d).coerceIn(-wPx - slack, slack)
            }
            val snackView: (@Composable () -> Unit)? = snack.value?.let { sn ->
                {
                    CardSnack(sn.words, undo = sn.undo != null || sn.undoButton != null || sn.undoRun != null, dark = dark, onUndo = ::undoSnack)
                }
            }
            // Quick add: the card lifts so the field and its chips sit above the keyboard
            // (the IME's height follows the keyboard as it slides, so the lift does too).
            val ime = WindowInsets.ime.getBottom(density).toFloat()
            val tasksTall = remember { androidx.compose.runtime.mutableIntStateOf(0) }
            val lift = if (cardUi.addFocused && page == 1 && ime > 0f) {
                val pagesTop = with(density) { PAGES_TOP.toPx() }
                val gap = with(density) { 12.dp.toPx() }
                val most = pagesTop - with(density) { 40.dp.toPx() }
                (pagesTop + tasksTall.intValue + gap - (with(density) { h.toPx() } - ime)).coerceIn(0f, most)
            } else 0f
            // On a short screen the lift can carry the switch under the status bar: it fades out
            // over its last 24 dp before reaching it (the field and chips are what matter while typing).
            val barTop = WindowInsets.statusBars.getTop(density).toFloat()
            val switchRoom = with(density) { 110.dp.toPx() - 8.dp.toPx() } - barTop
            val switchAlpha = (1f - (lift - switchRoom + with(density) { 24.dp.toPx() }) / with(density) { 24.dp.toPx() }).coerceIn(0f, 1f)
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer {
                        translationY = -lift
                        // The card grows out of the bead's corner (260 ms ease-out) and goes back into it (180 ms ease-in).
                        val k = grow.value
                        scaleX = k; scaleY = k
                        if (still) alpha = shown.value
                        // The card's top corner on the bead's side: 16 in, at the switch's top.
                        val side = 16.dp.toPx() / size.width
                        transformOrigin = TransformOrigin(if (left) side else 1f - side, 110.dp.toPx() / size.height)
                        // Drawn once into one layer while it grows, which the grow only scales.
                        compositingStrategy = if (k < 1f || isClosing) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                    },
            ) {
                PageSwitch(
                    habitsLeft = f.left, tasksLeft = t?.left ?: 0, page = page, k = textScale(),
                    at = { (-x.floatValue / wPx).coerceIn(0f, 1f) },
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 110.dp).graphicsLayer { alpha = switchAlpha },
                ) { p -> act(CardAct.Page(p)) }
                Box(
                    Modifier.fillMaxSize().padding(top = PAGES_TOP)
                        .draggable(
                            drag, androidx.compose.foundation.gestures.Orientation.Horizontal,
                            onDragStarted = { settle.value?.cancel(); dragging.value = true },
                            onDragStopped = { v ->
                                dragging.value = false
                                val moved = x.floatValue + page * wPx
                                val to = when {
                                    moved < -far || v < -fling -> 1
                                    moved > far || v > fling -> 0
                                    else -> page
                                }
                                if (to != page) act(CardAct.Page(to))
                                settleTo(to)
                            },
                        ),
                ) {
                    // Habits.
                    Box(
                        Modifier.width(w).offset { IntOffset(x.floatValue.roundToInt(), 0) }
                            .then(if (page != 0) Modifier.clearAndSetSemantics { } else Modifier),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        DayCardView(
                            f, cardUi, rev.intValue, dark,
                            hueOf = { k -> s.look.hues[k] },
                            iconOf = { k -> s.look.icons[k] },
                            act = ::act,
                            maxHeight = cardMax,
                            width = cardW,
                            kind = kind,
                            askUsage = askUsage.value,
                            askUsageName = askUsageName.value,
                            snack = snackView.takeIf { page == 0 },
                        )
                    }
                    // Tasks.
                    if (t != null) Box(
                        Modifier.width(w).offset { IntOffset((x.floatValue + wPx).roundToInt(), 0) }
                            .then(if (page != 1) Modifier.clearAndSetSemantics { } else Modifier),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        TasksPageView(
                            t, cardUi, rev.intValue, dark, f.tuck, ::act,
                            maxHeight = cardMax,
                            width = cardW,
                            snack = snackView.takeIf { page == 1 },
                            modifier = Modifier.onSizeChanged { tasksTall.intValue = it.height },
                        )
                    }
                }
            }
        }
        }
    }

    /**
     * 5 Nov, the switch above the card (Prototype board `.segw`): 200 by 44, a Card
     * surface; a Sunken indicator follows the pages, under "Habits N" and "Tasks N".
     */
    @Composable
    private fun PageSwitch(habitsLeft: Int, tasksLeft: Int, page: Int, k: Float, at: () -> Float, modifier: Modifier, onPick: (Int) -> Unit) {
        val c = LocalMeruColors.current
        com.chiraglabs.meru.ui.meru.glass.GlassPiece(
            com.chiraglabs.meru.ui.meru.glass.GlassKind.OVER_APP, 22.dp, com.chiraglabs.meru.ui.meru.glass.GlassLens.Pill,
            modifier.size(200.dp, 44.dp).semantics { contentDescription = "Card pages" },
        ) {
            Box(
                Modifier.offset { IntOffset(((4f + 96f * at()) * density).roundToInt(), (4f * density).roundToInt()) }
                    .size(96.dp, 36.dp).background(Color(c.sunken), androidx.compose.foundation.shape.RoundedCornerShape(18.dp)),
            )
            androidx.compose.foundation.layout.Row {
                listOf("Habits" to habitsLeft, "Tasks" to tasksLeft).forEachIndexed { i, (name, n) ->
                    val on = page == i
                    androidx.compose.foundation.layout.Row(
                        Modifier.size(100.dp, 44.dp)
                            // One node for TalkBack: the tab, its words and whether it's the page showing.
                            .selectable(selected = on, role = androidx.compose.ui.semantics.Role.Tab, interactionSource = remember { MutableInteractionSource() }, indication = null) { onPick(i) }
                            .clearAndSetSemantics { contentDescription = "$name, $n left" },
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.Text(name, style = cssText(13.5f * k, null, androidx.compose.ui.text.font.FontWeight.ExtraBold, Color(if (on) c.ink else c.ink2), manrope()), maxLines = 1)
                        androidx.compose.material3.Text("$n", style = cssText(11f * k, null, androidx.compose.ui.text.font.FontWeight.Bold, Color(c.ink3), mono()), maxLines = 1)
                    }
                }
            }
        }
    }

    // ── Warming the glass ───────────────────────────────────────────────

    private var warmed = false

    /**
     * The first card after install was slow to its first frame while its drawing
     * programs compiled. Once per run, while the bead rests, this draws one piece
     * of each kind the card uses (the surface and its blurred shadow), in a small window
     * that is fully transparent and takes no touch (an untouchable window at
     * opacity 0 never blocks the app below), then removes it after that one frame.
     * Android keeps the compiled programs in its shader cache, so the real open
     * finds them. Nothing is measured here; it only moves the cost off the open.
     */
    fun prewarm(context: Context) {
        if (warmed || root != null) return
        warmed = true
        val app = context.applicationContext
        val wm = app.getSystemService(WindowManager::class.java) ?: return
        val o = CardOwner().also { it.start() }
        val compose = ComposeView(app).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setContent { WarmScene() }
        }
        val r = FrameLayout(app)
        r.setViewTreeLifecycleOwner(o)
        r.setViewTreeSavedStateRegistryOwner(o)
        r.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        r.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val side = (WARM_DP * app.resources.displayMetrics.density).roundToInt()
        val p = WindowManager.LayoutParams(
            side, side,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            // Invisible: the window still draws (Android renders it), the screen shows nothing.
            alpha = 0f
            windowAnimations = 0
            title = "Meru warm"
        }
        try {
            wm.addView(r, p)
        } catch (_: RuntimeException) {
            o.stop()
            return
        }
        var gone = false
        val done = Runnable {
            if (gone) return@Runnable
            gone = true
            runCatching { wm.removeViewImmediate(r) }
            o.stop()
        }
        // Whatever happens, it's gone within a few seconds.
        main.postDelayed(done, 3_000L)
        r.viewTreeObserver.addOnDrawListener(object : android.view.ViewTreeObserver.OnDrawListener {
            private var seen = false
            override fun onDraw() {
                if (seen) return
                seen = true
                // The frame after the first one: the shaders have compiled on the GPU by then.
                val after = { r.postOnAnimation { r.postOnAnimation(done) } }
                r.viewTreeObserver.registerFrameCommitCallback(after)
                r.post { r.viewTreeObserver.takeIf { it.isAlive }?.removeOnDrawListener(this) }
            }
        })
    }

    private const val WARM_DP = 160f

    /** The card's pieces in both appearances and a bead, as CardScene draws them. */
    @Composable
    private fun WarmScene() {
        Box(Modifier.fillMaxSize()) {
            listOf(false, true).forEachIndexed { i, dark ->
                androidx.compose.runtime.CompositionLocalProvider(LocalMeruColors provides MeruColors.of(dark)) {
                    com.chiraglabs.meru.ui.meru.glass.GlassPiece(
                        com.chiraglabs.meru.ui.meru.glass.GlassKind.OVER_APP, 32.dp, com.chiraglabs.meru.ui.meru.glass.GlassLens.Card,
                        Modifier.align(Alignment.Center).offset(x = (i * 4).dp).size(120.dp, 72.dp),
                    )
                }
            }
        }
    }
}

/** A lifecycle for the card's window, which has no activity behind it. */
private class CardOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    fun start() {
        saved.performRestore(null as Bundle?)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun stop() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}
