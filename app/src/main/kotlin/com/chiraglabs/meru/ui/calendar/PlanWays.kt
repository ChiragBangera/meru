package com.chiraglabs.meru.ui.calendar

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.plan.Another
import com.chiraglabs.meru.plan.DaySeen
import com.chiraglabs.meru.plan.PlanClash
import com.chiraglabs.meru.plan.PlanWords
import com.chiraglabs.meru.ui.components.rememberIs24Hour
import com.chiraglabs.meru.ui.components.showNote
import com.chiraglabs.meru.ui.components.showUndo
import com.chiraglabs.meru.ui.habits.HabitsViewModel
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** A day as planning sees it, kept fresh while it's on screen. Null until it has been read, or without a [date]. */
@Composable
internal fun rememberDaySeen(date: LocalDate?, habitsVm: HabitsViewModel): DaySeen? {
    val desk = (LocalContext.current.applicationContext as MeruApp).planDesk
    val owner = LocalLifecycleOwner.current
    var seen by remember(date) { mutableStateOf<DaySeen?>(null) }
    LaunchedEffect(date, owner) {
        if (date != null) owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            desk.watch({ date }, emptyFlow(), habitsVm.plans.map { all -> all.mapValues { it.value.score } }).collect { seen = it }
        }
    }
    return seen
}

/** A meeting landed on something planned: on Today, and in Calendar's Day. */
@Composable
internal fun ClashCard(clash: PlanClash, date: LocalDate, snackbar: SnackbarHostState, scope: CoroutineScope, modifier: Modifier = Modifier) {
    val app = LocalContext.current.applicationContext as MeruApp
    val is24 = rememberIs24Hour()
    var busy by remember(clash.key, date) { mutableStateOf(false) }
    fun find() {
        if (busy) return
        busy = true
        // In the screen's own scope: this card is gone as soon as it has moved.
        scope.launch {
            val desk = app.planDesk
            val end = runCatching { desk.another(date, clash.key) }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            busy = false
            snackbar.currentSnackbarData?.dismiss()
            val words = end?.let { PlanWords.another(it, date, desk.now().toLocalDate(), is24) } ?: "Your phone couldn’t save it, so nothing moved."
            if (end !is Another.At) { snackbar.showNote(words); return@launch }
            if (!snackbar.showUndo(words)) return@launch
            val back = runCatching { desk.undo(end.set) }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            if (back == null) snackbar.showNote("It’s still at the new time", "Your phone couldn’t undo it.") else PlanWords.undone(back)?.let { (title, why) -> snackbar.showNote(title, why) }
        }
    }
    NoticeCard(clash.title, clash.sub, clash.color, primary = "Find another time" to ::find, secondary = "Keep it" to { app.planHours.keep(date, clash.key) }, modifier = modifier)
}
