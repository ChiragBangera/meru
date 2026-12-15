package com.chiraglabs.meru.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateFormatter = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())

fun formatDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .toLocalDate()
        .format(dateFormatter)

/** Plain duration like "12 h 30 m", "45 m", "1 h". No emoji, no padding. */
fun formatDuration(minutes: Double): String {
    val total = kotlin.math.round(minutes).toInt()
    val hours = total / 60
    val mins = total % 60
    return when {
        hours > 0 && mins > 0 -> "$hours h $mins m"
        hours > 0 -> "$hours h"
        else -> "$mins m"
    }
}

/**
 * Formatted "THURSDAY, SEP 10" label that recomputes itself at the next local
 * midnight — a screen left open across the boundary never shows yesterday's
 * date next to today's data.
 */
@Composable
fun rememberTodayLabel(): String {
    val label by produceState(initialValue = todayLabel()) {
        while (true) {
            val zone = ZoneId.systemDefault()
            val now = java.time.LocalDateTime.now(zone)
            val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(zone)
            val waitMs = java.time.Duration.between(now, nextMidnight)
                .toMillis()
                .coerceAtLeast(1_000L)
            delay(waitMs)
            value = todayLabel()
        }
    }
    return label
}

private fun todayLabel(): String = try {
    LocalDate.now()
        .format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))
        .uppercase(Locale.getDefault())
} catch (_: Throwable) {
    "TODAY"
}

/** Whether the phone writes times on the 24-hour clock (decision 3: follow the phone). */
@Composable
fun rememberIs24Hour(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    return androidx.compose.runtime.remember(context) { android.text.format.DateFormat.is24HourFormat(context) }
}
