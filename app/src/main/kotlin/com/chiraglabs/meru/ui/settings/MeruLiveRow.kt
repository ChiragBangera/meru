package com.chiraglabs.meru.ui.settings

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.live.LiveWidget
import com.chiraglabs.meru.ui.components.AppRow
import com.chiraglabs.meru.ui.components.openMeruLive
import kotlinx.coroutines.launch

@Composable
internal fun MeruLiveRow(onDayLog: () -> Unit) {
    val context = LocalContext.current
    val repo = (context.applicationContext as MeruApp).repository
    val scope = rememberCoroutineScope()
    val habits by repo.allHabits.collectAsStateWithLifecycle(initialValue = emptyList())
    AppRow(
        title = "Talk to Meru",
        subtitle = "Uses your key and goes online during a call",
        value = "Open",
        divider = false,
        onClick = { context.openMeruLive() },
    )
    AppRow(
        title = "Add widget",
        subtitle = "Talk to Meru Live from your home screen",
        chevron = true,
        onClick = {
            val pinned = runCatching {
                val manager = AppWidgetManager.getInstance(context)
                manager.isRequestPinAppWidgetSupported &&
                    manager.requestPinAppWidget(ComponentName(context, LiveWidget::class.java), null, null)
            }.getOrDefault(false)
            if (!pinned) Toast.makeText(context, "Hold an empty spot on your home screen, then choose Widgets › Meru Live.", Toast.LENGTH_LONG).show()
        },
    )
    AppRow("Day log", subtitle = "See entries and correct times", chevron = true, onClick = onDayLog)
    habits.filter { !it.deleted && it.liveAction != null }.forEach { habit ->
        AppRow(
            title = habit.title,
            subtitle = if (habit.liveAction == "check") "Log and check off automatically" else "Only save in Day log",
            value = "Ask again",
            onClick = { scope.launch { repo.forgetLiveAction(habit.id) } },
        )
    }
}
