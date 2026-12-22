package com.chiraglabs.meru.ui.calendar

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
import com.chiraglabs.meru.plan.DaySeen
import com.chiraglabs.meru.plan.PlanClash
import com.chiraglabs.meru.ui.habits.HabitsViewModel
import java.time.LocalDate
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map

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
internal fun ClashCard(clash: PlanClash, modifier: Modifier = Modifier, onAgain: () -> Unit, onKeep: () -> Unit) =
    NoticeCard(clash.title, clash.sub, clash.color, primary = "Plan the rest again" to onAgain, secondary = "Keep it" to onKeep, modifier = modifier)
