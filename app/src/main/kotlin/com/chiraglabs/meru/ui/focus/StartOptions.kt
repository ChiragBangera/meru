package com.chiraglabs.meru.ui.focus

import com.chiraglabs.meru.ui.components.offerUndo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.timer.SessionTimerService
import com.chiraglabs.meru.ui.habits.HabitPlanInfo
import com.chiraglabs.meru.ui.habits.LogTimeSheet
import kotlinx.coroutines.launch

/**
 * Start options for a time habit, wherever it opens from (Today's "10 min ▾",
 * holding a dial on Habits, Again on the finish screen). Starting runs the
 * session and calls [onStarted] so the caller can open the focus screen.
 */
@Composable
fun StartOptions(
    habit: HabitEntity,
    info: HabitPlanInfo?,
    goalMinutes: Double,
    doneMinutes: Double,
    onStarted: (limitSeconds: Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as MeruApp
    val scope = rememberCoroutineScope()
    val snackbar = com.chiraglabs.meru.ui.components.LocalSnackbarHost.current
    var logging by rememberSaveable { mutableStateOf(false) }
    val planWords = remember(info) { info?.anchor?.let { (if (info.anchorBefore) "before " else "after ") + it } }
    if (logging) {
        LogTimeSheet(
            title = habit.title,
            goalMinutes = habit.target.toInt().coerceAtLeast(5),
            window = info?.start?.let { it to it + habit.windowMinutes },
            meditation = habit.icon == "meditation",
            onLog = { minutes, daysAgo, startMinute, note ->
                val day = Schedule.startOfDayMillis(System.currentTimeMillis()) - daysAgo * 86_400_000L
                scope.launch { app.repository.addEffort(habit, day, minutes.toDouble(), note, at = day + startMinute * 60_000L) }
                snackbar.offerUndo("+$minutes min · ${habit.title}", if (daysAgo > 0) "Logged for yesterday" else null) {
                    app.repository.removeEffort(habit, day, minutes.toDouble())
                }
            },
            onDismiss = {
                logging = false
                onDismiss()
            },
        )
        return
    }
    TimerStartSheet(
        habit = habit,
        goalMinutes = goalMinutes,
        doneMinutes = doneMinutes,
        planWords = planWords,
        settings = app.settings,
        onStart = { limit ->
            SessionTimerService.start(context, habitId = habit.id, title = habit.title, icon = habit.icon, limitSeconds = limit)
            onDismiss()
            onStarted(limit)
        },
        onLogByHand = { logging = true },
        onExtendGoal = { minutes ->
            val today = Schedule.startOfDayMillis(System.currentTimeMillis())
            scope.launch { app.dailyGoalStore.setTarget(habit.id, today, minutes) }
        },
        onDismiss = onDismiss,
    )
}
