package com.chiraglabs.meru.ui.meru

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chiraglabs.meru.meru.DayCardFrame
import com.chiraglabs.meru.meru.DayRow
import com.chiraglabs.meru.meru.DotState
import com.chiraglabs.meru.meru.MalaDot
import com.chiraglabs.meru.meru.MeruAction
import com.chiraglabs.meru.meru.MeruButton
import com.chiraglabs.meru.meru.MeruStep
import com.chiraglabs.meru.meru.NowPanel
import com.chiraglabs.meru.meru.RowKind
import com.chiraglabs.meru.ui.components.habitImageVector
import com.chiraglabs.meru.ui.meru.glass.GlassKind
import com.chiraglabs.meru.ui.meru.glass.GlassLens
import com.chiraglabs.meru.ui.meru.glass.GlassPiece
import com.chiraglabs.meru.ui.meru.glass.drawSurfaceShadow
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.CompositingStrategy

/*
 * The day card over other apps (0.3 plan, DayCard03 board; Meru canvas:
 * Day04Card, CardJournal, CardEarly, Flows, UX pass). One level deep: every
 * row acts and opens its choices in place, one at a time. CSS px are dp. Its
 * words follow a large font scale up to 1.3 but never shrink below the board.
 */

/** What the card remembers between taps; the window keeps it a minute after closing (UX pass 14). */
class CardUi {
    var openRow: String? by androidx.compose.runtime.mutableStateOf(null)
    var finishedOpen: Boolean by androidx.compose.runtime.mutableStateOf(false)
    val scroll = ScrollState(0)
    /** Rows kept while the card was open, with the place they had: they stay struck through there (CardEarly). */
    val justDone = androidx.compose.runtime.mutableStateMapOf<String, Pair<Int, DayRow>>()
    /** The same for overdue tasks ticked while it was open. */
    val justDoneOverdue = androidx.compose.runtime.mutableStateMapOf<String, Pair<Int, DayRow>>()
    /** The same for rows under Still counts today (CardEarly: every row acts in place). */
    val justDoneStill = androidx.compose.runtime.mutableStateMapOf<String, Pair<Int, DayRow>>()

    fun isJustDone(key: String) = justDone.containsKey(key) || justDoneOverdue.containsKey(key) || justDoneStill.containsKey(key)

    /**
     * A row just kept from [frame]: it stays where it was, struck through. Returns false when
     * the key isn't one of the frame's rows. One place for every section, so none is missed.
     */
    fun keepInPlace(frame: DayCardFrame, key: String): Boolean {
        for ((rows, done) in listOf(frame.later to justDone, frame.overdue to justDoneOverdue, frame.stillCounts to justDoneStill)) {
            val at = rows.indexOfFirst { it.key == key }
            if (at >= 0) {
                done[key] = at to rows[at]
                return true
            }
        }
        return false
    }

    /** The row is still on the card (any section): an open row stays open across refreshes. */
    fun hasRow(frame: DayCardFrame, key: String) =
        frame.later.any { it.key == key } || frame.overdue.any { it.key == key } || frame.stillCounts.any { it.key == key }

    fun clearDone() {
        justDone.clear()
        justDoneOverdue.clear()
        justDoneStill.clear()
        justDoneTasks.clear()
    }

    // ── 5 Nov: the Tasks page beside the habits ──────────────────────────

    /** The page showing: 0 Habits, 1 Tasks. */
    var page: Int by androidx.compose.runtime.mutableIntStateOf(0)
    /** The task row open to its chips, one at a time. */
    var taskOpenRow: String? by androidx.compose.runtime.mutableStateOf(null)
    val taskScroll = ScrollState(0)
    /** Tasks ticked while the card was open: they stay where they were, struck through, by section and place. */
    val justDoneTasks = androidx.compose.runtime.mutableStateMapOf<String, Triple<String, Int, com.chiraglabs.meru.meru.TaskLine>>()

    fun keepTaskInPlace(frame: com.chiraglabs.meru.meru.TasksFrame, key: String): Boolean {
        for (g in frame.sections) {
            val at = g.rows.indexOfFirst { it.key == key }
            if (at >= 0) {
                justDoneTasks[key] = Triple(g.key, at, g.rows[at].copy(done = true))
                return true
            }
        }
        return false
    }

    // ── Quick add (slice 4) ──────────────────────────────────────────────

    /** What's typed in Add a task, and its chips. */
    var quick: com.chiraglabs.meru.meru.MeruQuick by androidx.compose.runtime.mutableStateOf(com.chiraglabs.meru.meru.MeruQuick())
    /** The field has focus: the list and footer hide, the chips show. */
    var addFocused: Boolean by androidx.compose.runtime.mutableStateOf(false)
    /** The task just added: its row flashes the wash once, for 1.6 s. */
    var freshTask: String? by androidx.compose.runtime.mutableStateOf(null)

    /** [frame]'s sections with the rows ticked here put back in place, struck through. */
    fun tasksWithJustDone(frame: com.chiraglabs.meru.meru.TasksFrame): List<com.chiraglabs.meru.meru.TaskGroup> {
        if (justDoneTasks.isEmpty()) return frame.sections
        val placed = frame.sections.map { g -> g.copy(rows = g.rows.filter { it.key !in justDoneTasks }) }.toMutableList()
        for ((section, at, line) in justDoneTasks.values.sortedBy { it.second }) {
            val i = placed.indexOfFirst { it.key == section }
            if (i >= 0) {
                val rows = placed[i].rows.toMutableList()
                rows.add(at.coerceIn(0, rows.size), line)
                placed[i] = placed[i].copy(rows = rows)
            } else {
                // Its section emptied (the last one ticked): it comes back with just that row.
                val title = when (section) { "now" -> "Due now"; "overdue" -> "Overdue"; "today" -> "Today"; "tomorrow" -> "Tomorrow"; "upcoming" -> "Upcoming"; else -> "Someday" }
                val order = listOf("now", "overdue", "today", "tomorrow", "upcoming", "someday")
                val where = placed.indexOfFirst { order.indexOf(it.key) > order.indexOf(section) }.let { if (it < 0) placed.size else it }
                placed.add(where, com.chiraglabs.meru.meru.TaskGroup(section, title, listOf(line), now = section == "now"))
            }
        }
        return placed.filter { it.rows.isNotEmpty() }
    }
}

/** What a tap on the card asks for. */
sealed interface CardAct {
    data class Button(val button: MeruButton, val name: String, val early: Boolean = false) : CardAct
    data class ToggleRow(val key: String) : CardAct
    data object ToggleFinished : CardAct
    data object Close : CardAct
    /** 0.4: the one ask for Usage access, answered. */
    data class AskUsage(val allow: Boolean) : CardAct
    /** Open Meru, on [key] when there is one. */
    data class OpenApp(val key: String?) : CardAct
    /** 5 Nov, the Tasks page: a task's square, or one of its chips. */
    data class Task(val button: MeruButton, val name: String) : CardAct
    data class ToggleTask(val key: String) : CardAct
    /** The switch above the card, or a swipe: 0 Habits, 1 Tasks. */
    data class Page(val page: Int) : CardAct
    /** Quick add: what's typed or a chip changed. */
    data class Quick(val quick: com.chiraglabs.meru.meru.MeruQuick) : CardAct
    /** Quick add: the field took focus, or Done / Back let it go. */
    data class AddFocus(val on: Boolean) : CardAct
    /** Quick add: Enter or Add. */
    data object AddSave : CardAct
    /** "Notes, checklist and more in Meru": the full editor with what's typed. */
    data object AddMore : CardAct
}

private val SunInk = Color(0xFF2A1A10)

/**
 * The words and fills on the card (5 Nov Cards board, in the app's own theme,
 * light or dark as the app's Appearance). Saffron only marks now: the label over
 * the now panel and its first button.
 */
internal class CardInk(val kind: GlassKind) {
    val light = kind == GlassKind.SKY_LIGHT
    val colors = MeruColors.of(!light)
    val ink = Color(colors.ink)
    val ink2 = Color(colors.ink2)
    val ink3 = Color(colors.ink3)
    /** `.sh`: section heads in Ink 2. */
    val section = Color(colors.ink2)
    /** `.hl` that isn't now. */
    val label = Color(colors.ink2)
    val now = Color(colors.nowText)
    /** `.xb`, `.sec`, `.chp`: Sunken (Lifted in dark). */
    val fill = Color(colors.sunken)
    /** `.on`, `.stp`, `.it`: an open row, a step, an inset: Settled. */
    val open = Color(colors.settled)
    val line = Color(colors.line)
    val overdue = colors.overdueText
    val task = colors.ink
    /** `.pri`: an ink button, for a yes that isn't a now action. */
    val priBack = Color(colors.ink)
    val priInk = Color(colors.paper)
    /** The tick inside a filled circle or square. */
    val onFill = Color(colors.card)

    /** A habit's hue on the card, from the hue Meru keys it by. */
    fun hue(darkMain: Int?): HueInk = colors.hue(darkMain)
}

internal val LocalCardInk = androidx.compose.runtime.staticCompositionLocalOf { CardInk(GlassKind.SKY_LIGHT) }

/** The rows' time column: 38 for "13:20", wider for a 12-hour phone's "1:20 pm". */
private val LocalTimeColumn = androidx.compose.runtime.staticCompositionLocalOf { 38.dp }

/**
 * `.card.glass`: header, body (scrolls, fades at the foot) and footer.
 * [hueOf] gives each item's hue as the bead draws it; [iconOf] its icon.
 * [rev] changes whenever [ui] changes, so the card redraws.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DayCardView(
    frame: DayCardFrame,
    ui: CardUi,
    rev: Int,
    dark: Boolean,
    hueOf: (String) -> Int?,
    iconOf: (String) -> String?,
    act: (CardAct) -> Unit,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 576.dp,
    width: Dp = 358.dp,
    /** 0.4: the glass over Meru's sky (light by day, dark at dawn, dusk and night). */
    kind: GlassKind = if (dark) GlassKind.SKY_DARK else GlassKind.SKY_LIGHT,
    /** The sky the glass bends, drawn in the window's coordinates. */
    behind: (@Composable BoxScope.() -> Unit)? = null,
    /** The Undo capsule under the buttons, when something was just done. */
    snack: (@Composable () -> Unit)? = null,
    /** 0.4: ask once for Usage access (Screens04 board 4), the first time a bloom waited. */
    askUsage: Boolean = false,
    /** The item that waited ("Read came due while you were in another app"), when it was kept. */
    askUsageName: String? = null,
) {
    val k = textScale()
    @Suppress("UNUSED_EXPRESSION") rev
    val ink = remember(kind) { CardInk(kind) }
    val overdue = withJustDone(frame.overdue, ui.justDoneOverdue)
    val rows = withJustDone(frame.later, ui.justDone)
    val still = withJustDone(frame.stillCounts, ui.justDoneStill)
    val hasList = overdue.isNotEmpty() || rows.isNotEmpty() || still.isNotEmpty() || frame.finished.isNotEmpty() || frame.tomorrow != null
    val list: @Composable () -> Unit = {
        Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 12.dp)) {
            if (overdue.isNotEmpty()) {
                Section("Overdue", k)
                overdue.forEach { RowView(it, ui, hueOf, k, act) }
            }
            if (rows.isNotEmpty()) {
                Section(if (frame.evening) "Still open" else "Later today", k)
                rows.forEach { RowView(it, ui, hueOf, k, act) }
            }
            // 0.4 decision 7: past their window but not kept or skipped: they still count.
            if (still.isNotEmpty()) {
                Section("Still counts today", k)
                still.forEach { RowView(it, ui, hueOf, k, act) }
            }
            if (frame.finished.isNotEmpty()) Finished(frame, ui, k, act)
            frame.tomorrow?.let { Box(Modifier.padding(horizontal = 8.dp)) { Tomorrow(it, k, act) } }
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalCardInk provides ink, LocalTimeColumn provides (if (frame.is24) 38.dp else 58.dp) * k) {
        // Cards board: pieces sized to their content, 12 apart; the list piece takes what's left and scrolls.
        Column(
            modifier.width(width).heightIn(max = maxHeight).semantics { contentDescription = "Today, from Meru" },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val now = frame.now
            val headerHolds = now != null || frame.changes.isNotEmpty()
            GlassPiece(kind, 32.dp, GlassLens.Card, Modifier.fillMaxWidth().then(if (!headerHolds) Modifier.weight(1f, fill = false) else Modifier), behind = behind) {
                Column {
                    Header(frame, hueOf, k, act)
                    if (askUsage) AskUsage(askUsageName ?: frame.now?.takeIf { it.label.startsWith("NOW") }?.title, k, act)
                    if (frame.changes.isNotEmpty()) Changes(frame.changes, hueOf, iconOf, k, act)
                    if (now != null) Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 18.dp)) { Hero(now, hueOf, iconOf, k, act) }
                    else if (frame.changes.isEmpty() && hasList) ScrollList(ui, Modifier.weight(1f, fill = false), list)
                }
            }
            if (headerHolds && hasList) {
                GlassPiece(kind, 32.dp, GlassLens.Card, Modifier.fillMaxWidth().weight(1f, fill = false), behind = behind) {
                    ScrollList(ui, Modifier, list)
                }
            }
            // The footer: two glass capsules, no saffron (Cards board `.cpt`).
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Capsule(frame.tuck.label, k, Modifier.weight(1f), behind) { act(CardAct.Button(frame.tuck, "")) }
                Capsule("Open the app", k, Modifier.weight(1f), behind) { act(CardAct.OpenApp(frame.now?.key)) }
            }
            snack?.invoke()
        }
    }
}

/** Day 14 on the Cards board: "Two small changes", each in an inset with its yes (ink) and no. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Changes(changes: List<com.chiraglabs.meru.meru.ChangeRow>, hueOf: (String) -> Int?, iconOf: (String) -> String?, k: Float, act: (CardAct) -> Unit) {
    val ink = LocalCardInk.current
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 2.dp), verticalAlignment = Alignment.Bottom) {
            Text(
                if (changes.size == 1) "ONE SMALL CHANGE" else "TWO SMALL CHANGES",
                style = cardText(11f, 15f, FontWeight.ExtraBold, ink.section, manrope(), k, letter = .7f),
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            Text("from the last 3 weeks", style = cardText(12f, 16f, FontWeight.Normal, ink.ink2, manrope(), k))
        }
        changes.forEach { c ->
            val hue = ink.hue(hueOf(c.key))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(ink.open).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(Color(hue.wash)), contentAlignment = Alignment.Center) {
                        // Day 14: a step back's strength rings its icon (r 19.5, 2.5 wide, from the top).
                        c.strength?.let { st ->
                            Canvas(Modifier.size(42.dp)) {
                                val r = 19.5.dp.toPx()
                                drawArc(
                                    Color(hue.main), -90f, 360f * (st.coerceIn(0, 100) / 100f), false,
                                    Offset(center.x - r, center.y - r), androidx.compose.ui.geometry.Size(2 * r, 2 * r), style = Stroke(2.5.dp.toPx()),
                                )
                            }
                        }
                        iconOf(c.key)?.let { Icon(habitImageVector(it), null, tint = Color(hue.main), modifier = Modifier.size(20.dp)) }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(c.title, style = cardText(14.5f, 19f, FontWeight.ExtraBold, ink.ink, manrope(), k))
                        Text(c.line, style = cardText(12.5f, 17f, FontWeight.Normal, ink.ink2, manrope(), k), modifier = Modifier.padding(top = 2.dp))
                    }
                }
                // One row as the board draws it; the words shrink a little rather than wrap or cut.
                Row(Modifier.padding(start = 54.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier.weight(1f, fill = false).height(44.dp).clip(RoundedCornerShape(22.dp)).background(ink.priBack)
                            .clickable(role = Role.Button) { act(CardAct.Button(c.yes, c.name)) }.padding(horizontal = 16.dp)
                            .semantics { c.yes.say?.let { contentDescription = it } },
                        contentAlignment = Alignment.Center,
                    ) { ShrinkText(c.yes.label, cardText(14f, null, FontWeight.ExtraBold, ink.priInk, manrope(), k)) }
                    GlassButton(c.no.label, k, say = c.no.say, height = 44.dp, textSize = 13.5f, modifier = Modifier.weight(1f, fill = false), shrink = true) { act(CardAct.Button(c.no, c.name)) }
                }
            }
        }
    }
}

/** Screens04 board 4: "Meru waited for you to finish", in Day 14's inset. No saffron: it isn't a now action. */
@Composable
private fun AskUsage(name: String?, k: Float, act: (CardAct) -> Unit) {
    val ink = LocalCardInk.current
    Column(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(ink.open).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            Text("Meru waited for you to finish", style = cardText(14.5f, 19f, FontWeight.ExtraBold, ink.ink, manrope(), k))
            Text(
                "${name ?: "Something"} came due while you were in another app. Let Meru see when you switch apps, so it blooms as you leave one?",
                style = cardText(12.5f, 17f, FontWeight.Normal, ink.ink2, manrope(), k),
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).background(ink.priBack).clickable(role = Role.Button) { act(CardAct.AskUsage(true)) }.padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Let it see", style = cardText(14f, null, FontWeight.ExtraBold, ink.priInk, manrope(), k), maxLines = 1) }
            GlassButton("Not now", k, height = 44.dp, textSize = 14f) { act(CardAct.AskUsage(false)) }
        }
    }
}

/** The list inside its piece: scrolls, and fades out at the foot while more is below (`.fade`). */
@Composable
internal fun ScrollList(ui: CardUi, modifier: Modifier, content: @Composable () -> Unit) = ScrollList(ui.scroll, modifier, content)

/** The same, on its own [scroll]. */
@Composable
internal fun ScrollList(scroll: ScrollState, modifier: Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (scroll.maxValue > 0 && scroll.value < scroll.maxValue) {
                    val h = 44.dp.toPx()
                    drawRect(
                        Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = size.height - h, endY = size.height),
                        topLeft = Offset(0f, size.height - h), size = androidx.compose.ui.geometry.Size(size.width, h),
                        blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                    )
                }
            },
    ) {
        Column(Modifier.verticalScroll(scroll)) { content() }
    }
}

/**
 * `.cpt`: one of the footer's capsules, 56 tall. At large text sizes the words shrink to
 * fit one line ("Tuck away for 1 hour" whole on a 360 dp phone) rather than lose their end.
 */
@Composable
internal fun Capsule(words: String, k: Float, modifier: Modifier, behind: (@Composable BoxScope.() -> Unit)?, onClick: () -> Unit) {
    val ink = LocalCardInk.current
    GlassPiece(ink.kind, 28.dp, GlassLens.Pill, modifier.height(56.dp), behind = behind) {
        Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp)).clickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            val style = cardText(13.5f, null, FontWeight.ExtraBold, ink.ink, manrope(), k).copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            androidx.compose.foundation.text.BasicText(
                words, style = style, maxLines = 1,
                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = androidx.compose.ui.unit.TextUnit(10f, androidx.compose.ui.unit.TextUnitType.Sp), maxFontSize = style.fontSize),
                // Only so the shrunk words don't touch the capsule's round ends (.cpt has no padding).
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
    }
}

/** Rows kept while open stay where they were, struck through, until the card closes. */
private fun withJustDone(rows: List<DayRow>, done: Map<String, Pair<Int, DayRow>>): List<DayRow> {
    if (done.isEmpty()) return rows
    val placed = ArrayList(rows.filter { it.key !in done })
    done.values.sortedBy { it.first }.forEach { (at, row) -> placed.add(at.coerceIn(0, placed.size), row) }
    return placed
}

// ── Header ─────────────────────────────────────────────────────────────

@Composable
private fun Header(frame: DayCardFrame, hueOf: (String) -> Int?, k: Float, act: (CardAct) -> Unit) {
    val ink = LocalCardInk.current
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // The title and stamp keep their whole width ("MON 6:16 am · 11 TODAY"); the mala takes what's left.
        Column {
            Text(frame.title, style = cardText(19f, 24f, FontWeight.ExtraBold, ink.ink, manrope(), k), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.cssLine(24f * k).semantics { heading() })
            Text(frame.stamp, style = cardText(11.5f, 15f, FontWeight.SemiBold, ink.ink2, mono(), k), maxLines = 1, softWrap = false)
        }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            Mala(frame.mala, hueOf, room = minOf(126f, maxWidth.value))
        }
        CloseButton(k) { act(CardAct.Close) }
    }
}

/** The header's mala: one 10 px bead per item, 3 apart; a long day's beads shrink (to 6, 2 apart) so the title and stamp keep their room. */
@Composable
private fun Mala(dots: List<MalaDot>, hueOf: (String) -> Int?, room: Float = 126f) {
    val ink = LocalCardInk.current
    val kept = dots.count { it.state == DotState.KEPT }
    val gap = if (dots.size > 12 || room < 110f) 2f else 3f
    val bead = ((room - gap * (dots.size - 1)) / dots.size.coerceAtLeast(1)).coerceIn(5f, 10f)
    Row(
        horizontalArrangement = Arrangement.spacedBy(gap.dp),
        modifier = Modifier.clearAndSetSemantics { contentDescription = "Today: $kept of ${dots.size} kept" },
    ) {
        dots.forEach { d ->
            Canvas(Modifier.size(bead.dp)) {
                val r = size.width / 2f
                val ring = (2f * bead / 10f).dp.toPx()
                val hue = Color(ink.hue(hueOf(d.key)).main)
                when {
                    // Cards board `.ml`: now is a flat saffron bead.
                    d.state == DotState.NOW -> drawCircle(Color(ink.colors.nowFill), r)
                    d.task -> {
                        val corner = androidx.compose.ui.geometry.CornerRadius((3f * bead / 10f).dp.toPx())
                        if (d.state == DotState.KEPT) drawRoundRect(Color(ink.task), cornerRadius = corner)
                        else drawRoundRect(Color(ink.task), topLeft = Offset(ring / 2f, ring / 2f), size = androidx.compose.ui.geometry.Size(size.width - ring, size.height - ring), cornerRadius = androidx.compose.ui.geometry.CornerRadius((3f * bead / 10f).dp.toPx() - ring / 2f), style = Stroke(ring))
                    }
                    d.state == DotState.KEPT -> drawCircle(hue, r)
                    d.state == DotState.MISSED -> drawCircle(ink.ink3, r - ring / 2f, style = Stroke(ring))
                    else -> drawCircle(hue, r - ring / 2f, style = Stroke(ring))
                }
            }
        }
    }
}

/** `.x`: a 44 px close button. */
@Composable
internal fun CloseButton(k: Float, onClick: () -> Unit) {
    val ink = LocalCardInk.current
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(ink.fill)
            .clickable(onClickLabel = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Close" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(16.dp)) { drawBoardIcon(Icons.Close, 16f, stroke = 2.4f, color = ink.ink) }
    }
}

// ── The Now panel ──────────────────────────────────────────────────────

/** `.hero`: what the card leads with. */
@Composable
private fun Hero(now: NowPanel, hueOf: (String) -> Int?, iconOf: (String) -> String?, k: Float, act: (CardAct) -> Unit) {
    val ink = LocalCardInk.current
    val hue = ink.hue(hueOf(now.key))
    // Last night's question is a now action (its yes is the sunrise) but its label stays plain (Day 01).
    val isNow = now.label.startsWith("NOW") || now.label.startsWith("LAST NIGHT")
    val labelNow = now.label.startsWith("NOW")
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(42.dp).clip(CircleShape).background(Color(hue.wash)), contentAlignment = Alignment.Center) {
                // Last night's question shows its habit's own icon.
                val icon = iconOf(now.key) ?: now.key.takeIf { it.startsWith("ci:") }?.let { iconOf("h:" + it.removePrefix("ci:")) }
                if (icon != null) Icon(habitImageVector(icon), null, tint = Color(hue.main), modifier = Modifier.size(20.dp))
                else Canvas(Modifier.size(18.dp)) { drawBoardIcon(Icons.Check, 18f, stroke = 2.4f, color = Color(hue.main)) }
            }
            Column(Modifier.weight(1f)) {
                // Saffron marks now only (Migrate board): "NEXT · 8:00" is a plain label.
                Text(now.label, style = cardText(11f, null, FontWeight.ExtraBold, if (labelNow) ink.now else ink.label, manrope(), k, letter = .7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                CssText(now.title, cardText(17f, 22f, FontWeight.ExtraBold, ink.ink, manrope(), k), 22f * k, maxLines = 2)
                if (now.sub.isNotEmpty()) Text(now.sub, style = cardText(12.5f, 17f, FontWeight.Normal, ink.ink2, manrope(), k))
            }
        }
        if (now.steps.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                now.steps.forEachIndexed { i, s -> StepRow(s, hue.main, k) { act(CardAct.Button(MeruButton(s.title, MeruAction.STEP_TOGGLE, now.key, i), now.title)) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            now.buttons.forEachIndexed { i, b ->
                if (i == 0) SunButton(b, now.kind, k, Modifier.weight(1f), sun = isNow) { act(CardAct.Button(b, now.title)) }
                // Day 01's "No" is wider: 22 a side.
                else GlassButton(b.label, k, say = b.say, side = if (b.action == MeruAction.CHECKIN_NO) 22.dp else 16.dp) { act(CardAct.Button(b, now.title)) }
            }
        }
        // Day 13's evening hero has no links row.
        if (now.links.isNotEmpty() || now.steps.isNotEmpty()) Row(Modifier.margins(top = (-6).dp, bottom = (-8).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            now.links.forEachIndexed { i, b ->
                if (i > 0) Text("·", style = cardText(13f, null, FontWeight.Bold, ink.ink2, manrope(), k), modifier = Modifier.clearAndSetSemantics { })
                Link(b.label, k) { act(CardAct.Button(b, now.title)) }
            }
            if (now.steps.isNotEmpty()) {
                Spacer(Modifier.weight(1f))
                Text("Saved as you tick", style = cardText(12f, null, FontWeight.Normal, ink.ink2, manrope(), k))
            }
        }
        now.also?.let { AlsoNow(it, hueOf, iconOf, k, act) }
        now.then?.let { t ->
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Only the morning's "Next" carries the arrow; Day 04's "Then Journal" is plain words.
                if (t.lead == "Next") Canvas(Modifier.size(14.dp)) { drawBoardIcon(Icons.Arrow, 14f, stroke = 2.2f, color = Color(ink.hue(hueOf(t.key)).main)) }
                Text(
                    buildAnnotatedString {
                        append(t.lead + " ")
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = ink.ink)) { append(t.name) }
                        append(t.words)
                    },
                    style = cardText(12.5f, null, FontWeight.Normal, ink.ink2, manrope(), k),
                )
            }
        }
    }
}

/**
 * Day 07: "ALSO NOW", the second thing due, a line on the same glass under a hairline:
 * a 36 px icon at hue .22, the saffron label, the name and its words, and its one button.
 */
@Composable
private fun AlsoNow(also: com.chiraglabs.meru.meru.AlsoLine, hueOf: (String) -> Int?, iconOf: (String) -> String?, k: Float, act: (CardAct) -> Unit) {
    val ink = LocalCardInk.current
    val hue = ink.hue(hueOf(also.key))
    Row(
        Modifier.fillMaxWidth()
            .drawBehind { drawLine(ink.line, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
            .padding(start = 4.dp, end = 4.dp, top = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.weight(1f).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(Color(hue.wash)), contentAlignment = Alignment.Center) {
                iconOf(also.key)?.let { Icon(habitImageVector(it), null, tint = Color(hue.main), modifier = Modifier.size(18.dp)) }
            }
            Column(Modifier.weight(1f)) {
                Text("ALSO NOW", style = cardText(11f, null, FontWeight.ExtraBold, ink.now, manrope(), k, letter = .7f), maxLines = 1)
                Text(
                    buildAnnotatedString {
                        append(also.name)
                        if (also.sub.isNotEmpty()) withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = ink.ink2)) { append(" ${also.sub}") }
                    },
                    style = cardText(14f, 19f, FontWeight.ExtraBold, ink.ink, manrope(), k),
                )
            }
        }
        val b = also.button
        Box(
            Modifier.height(44.dp).widthIn(min = 56.dp).clip(RoundedCornerShape(22.dp)).background(Color(hue.wash))
                .clickable(role = Role.Button) { act(CardAct.Button(b, also.name)) }.padding(horizontal = 12.dp)
                .semantics { b.say?.let { contentDescription = it } },
            contentAlignment = Alignment.Center,
        ) {
            Text(b.label, style = cardText(13.5f, null, FontWeight.ExtraBold, Color(hue.text), manrope(), k), maxLines = 1)
        }
    }
}

/** `.stp`: one step, ticked in place. */
@Composable
private fun StepRow(step: MeruStep, hue: Int, k: Float, onClick: () -> Unit) {
    val ink = LocalCardInk.current
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).clip(RoundedCornerShape(14.dp)).background(ink.open)
            .clickable(role = Role.Checkbox, onClick = onClick).padding(horizontal = 10.dp)
            .semantics { stateDescription = if (step.done) "Done" else "Not done" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Canvas(Modifier.size(22.dp)) {
            val r = size.width / 2f
            if (step.done) {
                drawCircle(Color(hue), r)
                drawBoardIcon(Icons.Check, 12f, stroke = 3.4f, color = ink.onFill)
            } else {
                drawCircle(ink.ink.copy(alpha = .4f), r - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
            }
        }
        Text(step.title, style = cardText(13.5f, null, FontWeight.Bold, ink.ink, manrope(), k))
    }
}

/** `.sun`: the first action, a sunrise. */
@Composable
private fun SunButton(b: MeruButton, kind: RowKind, k: Float, modifier: Modifier, sun: Boolean = true, onClick: () -> Unit) {
    val ink = LocalCardInk.current
    Row(
        modifier.height(46.dp).clip(RoundedCornerShape(23.dp)).then(if (sun) Modifier.sunBack(23.dp) else Modifier.background(ink.priBack))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { b.say?.let { contentDescription = it } },
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            // Day 13's "Start now" carries no icon.
            b.label == "Start now" -> Unit
            b.action == MeruAction.START -> Canvas(Modifier.size(14.dp)) { drawBoardIcon(Icons.Play, 14f, fill = if (sun) SunInk else ink.priInk) }
            b.action == MeruAction.DONE || b.action == MeruAction.TASK_DONE -> Canvas(Modifier.size(16.dp)) { drawBoardIcon(Icons.Check, 16f, stroke = 2.8f, color = if (sun) SunInk else ink.priInk) }
            else -> Unit
        }
        Text(b.label, style = cardText(if (kind == RowKind.STEPS) 14f else 14.5f, null, FontWeight.ExtraBold, if (sun) SunInk else ink.priInk, manrope(), k), maxLines = 1)
    }
}

/** `.gl`: a quiet glass button. */
@Composable
private fun GlassButton(words: String, k: Float, say: String? = null, height: Dp = 46.dp, side: Dp = 16.dp, textSize: Float = 13.5f, modifier: Modifier = Modifier, shrink: Boolean = false, onClick: () -> Unit) {
    val ink = LocalCardInk.current
    Box(
        modifier.height(height).clip(RoundedCornerShape(height / 2)).background(ink.fill)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = side)
            .semantics { say?.let { contentDescription = it } },
        contentAlignment = Alignment.Center,
    ) {
        val style = cardText(textSize, null, FontWeight.ExtraBold, ink.ink, manrope(), k)
        if (shrink) ShrinkText(words, style) else Text(words, style = style, maxLines = 1)
    }
}

/** One line of button words that steps down (to 11 sp) instead of wrapping or being cut. */
@Composable
private fun ShrinkText(words: String, style: androidx.compose.ui.text.TextStyle) {
    androidx.compose.foundation.text.BasicText(
        words, style = style, maxLines = 1,
        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp), maxFontSize = style.fontSize),
    )
}

/** `.lk`: a link, 44 tall; the footer's have no side padding. */
@Composable
private fun Link(words: String, k: Float, modifier: Modifier = Modifier, color: Color? = null, weight: FontWeight = FontWeight.Bold, side: Dp = 6.dp, onClick: () -> Unit) {
    val ink = LocalCardInk.current
    Box(
        modifier.height(44.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = side),
        contentAlignment = Alignment.Center,
    ) {
        Text(words, style = cardText(13f, null, weight, color ?: ink.ink2, manrope(), k), maxLines = 1)
    }
}

/** Day 13: one look at tomorrow, with Shape it. */
@Composable
private fun Tomorrow(line: com.chiraglabs.meru.meru.TomorrowLine, k: Float, act: (CardAct) -> Unit) {
    val ink = LocalCardInk.current
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(18.dp)).background(ink.open)
            .padding(start = 14.dp, top = 6.dp, end = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val words = androidx.compose.ui.text.buildAnnotatedString {
            append(line.before)
            pushStyle(androidx.compose.ui.text.SpanStyle(color = ink.ink, fontWeight = FontWeight.Bold))
            append(line.bold)
            pop()
            append(line.after)
        }
        Text(words, style = cardText(13f, 18f, FontWeight.Normal, ink.ink2, manrope(), k), modifier = Modifier.weight(1f))
        Link(line.shape.label, k, color = ink.ink, weight = FontWeight.ExtraBold, side = 8.dp) { act(CardAct.Button(line.shape, "")) }
    }
}

// ── Rows ───────────────────────────────────────────────────────────────

@Composable
private fun Section(words: String, k: Float) {
    val ink = LocalCardInk.current
    Text(
        words.uppercase(),
        style = cardText(11f, null, FontWeight.ExtraBold, ink.section, manrope(), k, letter = .7f),
        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 2.dp).semantics { heading() },
    )
}

/** `.rh`, and `.rw.on` with its choices when open. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RowView(row: DayRow, ui: CardUi, hueOf: (String) -> Int?, k: Float, act: (CardAct) -> Unit) {
    val ink = LocalCardInk.current
    val done = ui.isJustDone(row.key)
    val open = ui.openRow == row.key && !done
    val timeColumn = LocalTimeColumn.current
    val hi = ink.hue(hueOf(row.key))
    val hue = when {
        row.kind == RowKind.OVERDUE -> ink.overdue
        hueOf(row.key) == null && row.kind == RowKind.TASK -> ink.task
        else -> hi.main
    }
    Column(
        if (open) Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ink.open)
        else Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Tick(row, hue, done, act)
            Row(
                Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    .then(if (done) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = if (open) "hide choices" else "show choices") { act(CardAct.ToggleRow(row.key)) })
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(row.time, style = cardText(11.5f, null, FontWeight.SemiBold, if (done) ink.ink3 else ink.ink2, mono(), k), maxLines = 1, softWrap = false, modifier = Modifier.width(timeColumn))
                // Cards board `.done .nm`: struck through in Ink 3.
                Text(
                    buildAnnotatedString {
                        append(row.name)
                        val sub = if (done) "done" + if (row.note != null) ", early" else "" else row.sub
                        if (sub.isNotEmpty()) withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = if (done) ink.ink3 else ink.ink2)) { append(" $sub") }
                    },
                    style = cardText(13.5f, null, FontWeight.Bold, if (done) ink.ink3 else ink.ink, manrope(), k).let { if (done) it.copy(textDecoration = TextDecoration.LineThrough) else it },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!done) Canvas(Modifier.size(14.dp).graphicsLayer { rotationZ = if (open) 180f else 0f }) { drawBoardIcon(Icons.Chevron, 14f, stroke = 2.4f, color = ink.ink2) }
            }
            row.plus?.takeIf { !done }?.let { p ->
                Box(
                    Modifier.padding(end = 4.dp).height(44.dp).widthIn(min = 56.dp).clip(RoundedCornerShape(22.dp)).background(Color(hi.wash))
                        .clickable(role = Role.Button) { act(CardAct.Button(p, row.name)) }.padding(horizontal = 12.dp)
                        .semantics { p.say?.let { contentDescription = it } },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(p.label, style = cardText(13.5f, null, FontWeight.ExtraBold, Color(hi.text), manrope(), k))
                }
            }
        }
        if (open) {
            Column(Modifier.padding(start = 44.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (row.steps.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.steps.forEachIndexed { i, s -> StepRow(s, hue, k) { act(CardAct.Button(MeruButton(s.title, MeruAction.STEP_TOGGLE, row.key, i), row.name)) } }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.choices.forEach { c ->
                        // Day 01 and CardEarly draw every chip in glass (their .chp wins over .sun).
                        Chip(c, sun = false, k) {
                            if (c.action == MeruAction.OPEN_ITEM) act(CardAct.OpenApp(row.key)) else act(CardAct.Button(c, row.name, early = row.note != null))
                        }
                    }
                }
                row.note?.let { Text(it, style = cardText(12f, 17f, FontWeight.Normal, ink.ink2, manrope(), k)) }
            }
        }
    }
}

/** The row's circle or square (a count's ring): one tap keeps it. */
@Composable
private fun Tick(row: DayRow, hue: Int, done: Boolean, act: (CardAct) -> Unit) {
    val ink = LocalCardInk.current
    val t = row.tick
    val tap = if (t != null && !done) Modifier.clip(CircleShape).clickable(role = Role.Button) { act(CardAct.Button(t, row.name, early = row.note != null)) }.semantics { contentDescription = row.tickSay } else Modifier.clearAndSetSemantics { }
    Box(Modifier.size(44.dp).then(tap), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(22.dp)) {
            val ring = 2.dp.toPx()
            val square = row.kind == RowKind.TASK || row.kind == RowKind.OVERDUE
            when {
                row.progress != null || (row.kind == RowKind.COUNT) -> {
                    // A count's ring: r 9, 2.5 wide, its hue at 35% (40% on dark glass) under its progress.
                    val r = 9.dp.toPx()
                    val w = 2.5.dp.toPx()
                    drawCircle(Color(alpha(hue, if (ink.light) .35f else .40f)), r, style = Stroke(w))
                    val p = row.progress ?: 0f
                    if (p > 0f) drawArc(Color(hue), -90f, 360f * p, false, Offset(center.x - r, center.y - r), androidx.compose.ui.geometry.Size(2 * r, 2 * r), style = Stroke(w, cap = StrokeCap.Round))
                }
                square && done -> {
                    val s = 18.dp.toPx()
                    drawRoundRect(Color(ink.task), Offset(center.x - s / 2, center.y - s / 2), androidx.compose.ui.geometry.Size(s, s), androidx.compose.ui.geometry.CornerRadius(5.dp.toPx()))
                    drawBoardIcon(Icons.Check, 11f, stroke = 3.6f, color = ink.onFill)
                }
                square -> {
                    val s = 18.dp.toPx()
                    drawRoundRect(Color(hue), Offset(center.x - s / 2 + ring / 2, center.y - s / 2 + ring / 2), androidx.compose.ui.geometry.Size(s - ring, s - ring), androidx.compose.ui.geometry.CornerRadius(5.dp.toPx() - ring / 2), style = Stroke(ring))
                }
                row.kind == RowKind.RUNNING -> {
                    drawCircle(Color(hue), 9.dp.toPx(), style = Stroke(2.5.dp.toPx()))
                    drawBoardIcon(Icons.Play, 9f, fill = Color(hue))
                }
                done -> {
                    drawCircle(Color(hue), 10.dp.toPx())
                    drawBoardIcon(Icons.Check, 11f, stroke = 3.6f, color = ink.onFill)
                }
                else -> drawCircle(Color(hue), 10.dp.toPx() - ring / 2, style = Stroke(ring))
            }
        }
    }
}

/** `.chp`: one choice, 44 tall; the first a sunrise. */
@Composable
private fun Chip(b: MeruButton, sun: Boolean, k: Float, onClick: () -> Unit) {
    val ink = LocalCardInk.current
    Box(
        Modifier.height(44.dp).then(if (sun) Modifier.sunBack(22.dp) else Modifier.background(ink.fill, RoundedCornerShape(22.dp)))
            .clip(RoundedCornerShape(22.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp)
            .semantics { b.say?.let { contentDescription = it } },
        contentAlignment = Alignment.Center,
    ) {
        Text(b.label, style = cardText(13f, null, FontWeight.ExtraBold, if (sun) SunInk else ink.ink, manrope(), k), maxLines = 1)
    }
}

/** Finished today: one line, opening to each with Undo. */
@Composable
private fun Finished(frame: DayCardFrame, ui: CardUi, k: Float, act: (CardAct) -> Unit) {
    val ink = LocalCardInk.current
    Column(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp)
            .drawBehind { drawLine(ink.line, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
            .padding(top = 2.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClickLabel = if (ui.finishedOpen) "hide" else "show") { act(CardAct.ToggleFinished) }
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("FINISHED TODAY", style = cardText(11f, null, FontWeight.ExtraBold, ink.section, manrope(), k, letter = .7f))
            Text(frame.finishedWords, style = cardText(12.5f, null, FontWeight.Normal, ink.ink2, manrope(), k), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            // Day 13 draws no chevron; the line still opens, so Undo stays in reach in the evening.
            if (!frame.evening) Canvas(Modifier.size(14.dp).graphicsLayer { rotationZ = if (ui.finishedOpen) 180f else 0f }) { drawBoardIcon(Icons.Chevron, 14f, stroke = 2.4f, color = ink.ink2) }
        }
        if (ui.finishedOpen) {
            val timeColumn = LocalTimeColumn.current
            frame.finished.forEach { r ->
                Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(r.time, style = cardText(11.5f, null, FontWeight.SemiBold, ink.ink2, mono(), k), maxLines = 1, softWrap = false, modifier = Modifier.width(timeColumn))
                    Text(
                        buildAnnotatedString {
                            append(r.name)
                            withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = ink.ink2)) { append(" ${r.sub}") }
                        },
                        style = cardText(13.5f, null, FontWeight.Bold, ink.ink, manrope(), k), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    r.choices.firstOrNull()?.let { u ->
                        Box(
                            Modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).clickable(role = Role.Button) { act(CardAct.Button(u, r.name)) }.padding(horizontal = 14.dp)
                                .semantics { contentDescription = "Undo ${r.name}" },
                            contentAlignment = Alignment.Center,
                        ) { Text(u.label, style = cardText(13.5f, null, FontWeight.ExtraBold, ink.ink, manrope(), k)) }
                    }
                }
            }
        }
    }
}

// ── The snackbar ───────────────────────────────────────────────────────

/** `.snack`: what you just did, and Undo: the app's ink snackbar, as wide as the card. */
@Composable
fun CardSnack(words: String, undo: Boolean, @Suppress("UNUSED_PARAMETER") dark: Boolean, onUndo: () -> Unit, modifier: Modifier = Modifier, @Suppress("UNUSED_PARAMETER") behind: (@Composable BoxScope.() -> Unit)? = null) {
    val ink = LocalCardInk.current
    val c = ink.colors
    val k = textScale()
    Row(
        modifier.fillMaxWidth().height(52.dp)
            .drawBehind {
                drawSurfaceShadow(c.e3, 26.dp.toPx())
                drawRoundRect(Color(c.snack), cornerRadius = androidx.compose.ui.geometry.CornerRadius(26.dp.toPx()))
            }
            .padding(start = 20.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(words, style = cardText(13.5f, null, FontWeight.Bold, Color(c.onSnack), manrope(), k), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (undo) {
            Box(Modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).clickable(role = Role.Button, onClick = onUndo).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                Text("Undo", style = cardText(13.5f, null, FontWeight.ExtraBold, Color(c.snackAction), manrope(), k))
            }
        }
    }
}

// ── Painting ───────────────────────────────────────────────────────────

/** Large font scales grow the card's words (to 1.3); smaller ones keep the board's size. */
@Composable
/** The card's words follow the phone's text size, as the rest of the app does. */
internal fun textScale(): Float = LocalConfiguration.current.fontScale.coerceIn(.85f, 1.3f)

@Composable
internal fun cardText(sizePx: Float, linePx: Float?, weight: FontWeight, color: Color, family: FontFamily, k: Float, letter: Float = 0f): TextStyle {
    val ink = LocalCardInk.current
    // CSS `line-height: normal` is the font's own height: Manrope 1.366 em, JetBrains Mono 1.32 em.
    val normal = if (family == mono()) 1.32f else 1.366f
    val base = cssText(sizePx * k, (linePx ?: sizePx * normal) * k, weight, color, family)
    if (letter == 0f) return base
    return base.copy(letterSpacing = base.fontSize * (letter / sizePx))
}

/** `.go`: the one now action, flat SaffronLight (5 Nov Cards board). */
private fun Modifier.sunBack(radius: Dp): Modifier = drawBehind {
    drawRoundRect(Color(hex(0xF5B25F)), cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius.toPx()))
}

/** Text whose every line is exactly [linePx] tall, as CSS lays out a line-height smaller than the font. */
@Composable
private fun CssText(words: String, style: TextStyle, linePx: Float, maxLines: Int) {
    val ink = LocalCardInk.current
    val lines = remember(words) { androidx.compose.runtime.mutableIntStateOf(1) }
    Text(
        words, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        onTextLayout = { lines.intValue = it.lineCount.coerceAtLeast(1) },
        modifier = Modifier.cssLine(linePx * lines.intValue),
    )
}

/**
 * A box exactly [px] tall with its text centred, as CSS lays out a
 * line-height smaller than the font: Compose would keep the font's own height.
 */
private fun Modifier.cssLine(px: Float): Modifier = layout { m, c ->
    val p = m.measure(c.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
    val h = px.dp.roundToPx()
    layout(p.width, h) { p.place(0, (h - p.height) / 2) }
}

/** CSS margins, negative ones too: the box takes that much more (or less) room above and below. */
private fun Modifier.margins(top: Dp, bottom: Dp): Modifier = layout { m, c ->
    val p = m.measure(c)
    val t = top.roundToPx()
    val h = (p.height + t + bottom.roundToPx()).coerceAtLeast(0)
    layout(p.width, h) { p.place(0, t) }
}

/** The boards' own icons, on a 24 viewBox. */
internal object Icons {
    private fun p(d: String) = PathParser().parsePathString(d).toPath()
    val Close by lazy { p("M6 6l12 12M18 6 6 18") }
    val Chevron by lazy { p("M6 9l6 6 6-6") }
    val Check by lazy { p("M20 6 9 17l-5-5") }
    val Play by lazy { p("M8 4.5v15l12-7.5z") }
    val Arrow by lazy { p("M4 12h12M12 6l6 6-6 6") }
    val Plus by lazy { p("M12 5v14M5 12h14") }
    /** Prototype `.read`: a calendar, 24 box. */
    val Calendar by lazy { p("M7 5h10a3 3 0 0 1 3 3v9a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3V8a3 3 0 0 1 3-3zM4 10h16M9 3v4M15 3v4") }
    val Bell by lazy { p("M6 16V11a6 6 0 0 1 12 0v5l1.5 2h-15zM10 21h4") }
    val Flag by lazy { p("M6 21V4h11l-2 4 2 4H6") }
}

internal fun DrawScope.drawBoardIcon(path: androidx.compose.ui.graphics.Path, sizeDp: Float, fill: Color? = null, stroke: Float? = null, color: Color = Color.Unspecified) {
    val side = sizeDp * density
    val k = side / 24f
    withTransform({
        translate(center.x - side / 2f, center.y - side / 2f)
        scale(k, k, Offset.Zero)
    }) {
        if (fill != null) drawPath(path, fill)
        if (stroke != null) drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

