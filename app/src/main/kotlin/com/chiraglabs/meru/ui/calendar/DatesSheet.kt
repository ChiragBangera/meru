package com.chiraglabs.meru.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.calendar.CalendarSource
import com.chiraglabs.meru.data.Lead
import com.chiraglabs.meru.live.DateRow
import com.chiraglabs.meru.live.Dates
import com.chiraglabs.meru.live.DatesDesk
import com.chiraglabs.meru.live.EventCard
import com.chiraglabs.meru.live.openFor
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.PrimaryButton
import com.chiraglabs.meru.ui.theme.Roles
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * What the dates sheet's buttons do. While a voice session is on, it adds them and its card says so. After it,
 * Meru does it with the same code and the sheet says so. It outlasts the sheet, so a rotation loses nothing.
 * [spoken]: hands it to the session. Null: none is on. False: it's busy just now.
 */
class DatesAnswer(
    private val desk: DatesDesk, private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO, private val spoken: () -> Boolean?,
) {
    /** [dates]: what is being added, so the sheet keeps showing it meanwhile. */
    data class Now(val dates: Dates? = null, val busy: Boolean = false, val card: EventCard? = null)

    private val at = MutableStateFlow(Now())
    val now: StateFlow<Now> = at.asStateFlow()

    private fun work(act: suspend () -> EventCard?) {
        if (at.value.busy) return
        at.value = at.value.copy(busy = true)
        scope.launch { at.value = Now(card = act()) }
    }

    fun add() {
        val dates = desk.now.value?.takeIf { it.count > 0 } ?: return
        if (at.value.busy) return
        at.value = Now(dates)
        work {
            var taken = spoken()
            withTimeoutOrNull(BUSY_MS) { while (taken == false) { delay(100); taken = spoken() } }
            if (taken == true) { withTimeoutOrNull(BUSY_MS) { desk.now.first { it == null } }; null }
            // A yes that was said meanwhile has added them already.
            else if (desk.now.value == null) null
            else run("answer_event", DatesDesk.ADD)
        }
    }

    fun press(button: EventCard.Button) = work { run("answer_event", button.value) }
    fun undo() = work { run("undo", "") }
    fun close() { if (!at.value.busy) at.value = Now() }

    private suspend fun run(action: String, id: String): EventCard = withContext(io) {
        val r = runCatching { desk.act?.invoke(action, JSONObject().put("id", id)) }.getOrNull()
        val say = r?.optString("say").orEmpty()
        when {
            r != null && EventCard.of(r) != null -> EventCard.of(r)!!
            r?.optBoolean("ok") == true && say.isNotEmpty() -> EventCard(EventCard.Kind.DONE, "DONE", say)
            else -> EventCard(EventCard.Kind.FAIL, "NOT CHANGED", "That didn’t work", listOf(EventCard.Line("Look in your calendar before you try again.")))
        }
    }

    private companion object { const val BUSY_MS = 5_000L }
}

/** Dates voice found, before they are added once (canvas "Meru calendar feeds, phase B"), over whatever page is open. */
@Composable
fun DatesHost(app: MeruApp, is24: Boolean) {
    val desk = app.datesDesk
    val answer = app.datesAnswer
    val waiting by desk.now.collectAsStateWithLifecycle()
    val now by answer.now.collectAsStateWithLifecycle()
    val dates = now.dates ?: waiting?.takeIf { it.open }
    val card = now.card
    if (card == null && dates == null) return
    MeruSheet(onDismissRequest = { if (card != null) answer.close() else desk.hide() }) {
        if (card != null) AnswerSheet(card, now.busy, answer) else DatesSheet(app, dates!!, now.busy, is24)
    }
}

/** "9 dates found, 8 ticked". */
internal fun foundWords(d: Dates) = (if (d.rows.size == 1) "1 date found" else "${d.rows.size} dates found") + ", ${d.count} ticked"
internal fun sourceWords(d: Dates) = (if (d.site.isEmpty()) "Found on the web." else "From ${d.site}.") + " If they change there, they won’t change here."

@Composable
private fun ColumnScope.DatesSheet(app: MeruApp, d: Dates, busy: Boolean, is24: Boolean) {
    val desk = app.datesDesk
    val scope = rememberCoroutineScope()
    // A spoken yes counts from the moment these are on the screen, not before.
    LifecycleResumeEffect(d.open) { desk.seen(); onPauseOrDispose { } }
    var picking by remember { mutableStateOf<List<CalendarSource>?>(null) }
    var leads by remember { mutableStateOf(false) }
    val now = remember { System.currentTimeMillis() }
    val last = d.rows.filter { !it.draft.allDay }.maxOfOrNull { it.draft.begin }
    SheetBody(buttons = {
        PrimaryButton(when { busy -> "Adding"; d.count == 1 -> "Add 1 date"; else -> "Add ${d.count} dates" }, app.datesAnswer::add, enabled = d.count > 0 && !busy)
        QuietButton("Not now") { if (!busy) desk.hide() }
    }) {
        SheetTitle(if (d.rows.size == 1) "Add this date once?" else "Add these dates once?", Modifier.padding(top = 14.dp))
        SheetWords(sourceWords(d), Modifier.padding(top = 4.dp, bottom = 12.dp))
        Card {
            PartRow("Calendar", "", divider = false, lead = { EventMark(d.place.color, 16.dp) }, wraps = true) {
                ValueButton(d.place.name, "Calendar, ${d.place.name}. Tap to change") {
                    if (!busy) scope.launch { picking = withContext(Dispatchers.IO) { app.calendarEditor.places().filter { s -> d.places.any { it.key == s.key } } } }
                }
            }
            if (last != null) {
                val words = Lead.words(Lead.fit(d.lead, last, now))
                PartRow("Remind me", "With a time only", divider = true, onClick = { if (!busy) leads = true }, clickLabel = "Pick from a list", lead = { BellIcon() }, wraps = true) {
                    ValueButton(words, "$words. Tap to change", CalIcons.Cycle) { if (!busy) desk.lead(Lead.step(d.lead, last, now)) }
                }
            }
        }
        Text(
            foundWords(d), style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 12.dp, bottom = 8.dp),
        )
        Card { d.rows.forEachIndexed { i, r -> DateTick(r, d.place.name, divider = i > 0) { if (!busy) desk.tick(i) } } }
        Spacer(Modifier.height(2.dp))
    }
    picking?.let { places ->
        PickCalendarSheet(
            places, d.place.key, "Add them to", "Only for these. The usual calendar is in Settings.",
            onPick = { s -> picking = null; d.places.firstOrNull { it.key == s.key }?.let { scope.launch(Dispatchers.IO) { desk.aim(it) } } }, onDismiss = { picking = null },
        )
    }
    if (leads && last != null) ReminderSheet(
        "For the ones with a time", d.lead, last, is24,
        onDone = { lead, usual -> leads = false; desk.lead(lead); if (usual) app.appScope.launch { app.settings.setRemindBefore(lead) } }, onDismiss = { leads = false },
    )
}

@Composable
private fun DateTick(row: DateRow, calendar: String, divider: Boolean, onTick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    if (divider) HorizontalDivider(color = scheme.outlineVariant)
    Row(
        Modifier.fillMaxWidth().toggleable(row.ticked, role = Role.Checkbox) { onTick() }.heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val shape = RoundedCornerShape(7.dp)
        Box(Modifier.size(22.dp).clip(shape).then(if (row.ticked) Modifier.background(scheme.onSurface) else Modifier.border(2.dp, Roles.ink3, shape)), contentAlignment = Alignment.Center) {
            if (row.ticked) Icon(Icons.Rounded.Check, null, tint = scheme.surface, modifier = Modifier.size(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(row.draft.title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold), color = if (row.ticked) scheme.onSurface else scheme.onSurfaceVariant)
            Text(row.line + if (row.already) " · already in $calendar" else "", style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp), color = scheme.onSurfaceVariant)
        }
    }
}

/** What came of it, when no voice card is there to say it. */
@Composable
private fun ColumnScope.AnswerSheet(card: EventCard, busy: Boolean, answer: DatesAnswer) {
    val context = LocalContext.current
    SheetBody(buttons = {
        card.buttons.forEach { b -> PrimaryButton(b.label, { if (b.act == EventCard.Act.ANSWER) answer.press(b) else context.openFor(b) }, enabled = !busy) }
        if (card.buttons.isEmpty()) PrimaryButton("Done", answer::close, enabled = !busy)
        if (card.undo) LineButton("Undo") { answer.undo() }
        if (card.buttons.isNotEmpty()) QuietButton("Close", answer::close)
    }) {
        SheetTitle(card.line, Modifier.padding(top = 14.dp))
        card.subs.forEach { SheetWords(it.text, Modifier.padding(top = 4.dp)) }
        Spacer(Modifier.height(2.dp))
    }
}
