package com.chiraglabs.meru.live

import com.chiraglabs.meru.live.FakeMeru.Companion.num
import java.time.Duration
import org.json.JSONObject

internal fun FakeState.startTimer(ref: String, minutes: Int?, said: String): JSONObject = write("timer start") {
    state.timer?.let { t -> return@write err("a timer is already running for ${t.title} (${elapsed(t)}). Ask whether to stop it first (stop_timer).") }
    val h = habit(ref, said) ?: return@write it
    if (h.kind != Kind.MINUTES) return@write wrongKind(h, "start_timer")
    val planned = minutes ?: (h.target - h.amount).toInt().coerceAtLeast(1)
    state = state.copy(timer = Timer(h.id, h.title, now(), planned))
    ok("Timer started for ${h.title}, $planned ${if (planned == 1) "minute" else "minutes"}; Meru tells them when it's up.")
}

internal fun FakeState.stopTimer(minutesSaid: Int?): JSONObject = write("timer stop") {
    val t = state.timer ?: return@write err("no timer is running")
    val elapsedMs = elapsedMs(t)
    if (minutesSaid == null && elapsedMs < 5_000L) {
        // Like Meru's timer service: an accidental tap under 5 seconds logs nothing.
        state = state.copy(timer = null)
        return@write ok("Timer stopped; under 5 seconds, nothing logged.").put("changed", false)
    }
    val m = minutesSaid?.toDouble() ?: (elapsedMs / 60_000.0).coerceAtLeast(0.1)
    state = state.copy(timer = null)
    val h = state.habits.firstOrNull { it.id == t.targetId }
    timerLogged = Triple(t.targetId, m, now())
    val said = if (h != null) {
        if (h.kind != Kind.MINUTES) return@write wrongKind(h, "stop_timer")
        val updated = h.copy(amount = h.amount + m)
        replace(updated)
        "${h.title}: ${logged(m)}, ${progress(updated)}${if (updated.complete) ", done for today" else ""}."
    } else "${t.title}: ${logged(m)}."
    ok(said)
}

/** Sub-minute logs are said in seconds, as the app's timer shows them, not rounded up to a minute. */
internal fun FakeState.logged(minutes: Double): String {
    val secs = Math.round(minutes * 60).toInt()
    return if (secs < 60) "$secs sec logged"
    else if (minutes % 1.0 == 0.0) "${minutes.toLong()} min logged"
    else "${num(minutes)} min logged"
}

internal fun FakeState.pauseTimer(): JSONObject = write("timer pause") {
    val t = state.timer ?: return@write err("no timer is running")
    if (t.pausedAt != null) return@write ok("The timer for ${t.title} is already paused.").put("changed", false)
    state = state.copy(timer = t.copy(pausedAt = now()))
    ok("Timer paused for ${t.title}.")
}

internal fun FakeState.resumeTimer(): JSONObject = write("timer resume") {
    val t = state.timer ?: return@write err("no timer is running")
    val pausedAt = t.pausedAt ?: return@write ok("The timer for ${t.title} is already running.").put("changed", false)
    val shift = java.time.Duration.between(pausedAt, now())
    state = state.copy(timer = t.copy(startedAt = t.startedAt.plus(shift), pausedAt = null))
    ok("Timer resumed for ${t.title}.")
}

internal fun FakeState.elapsedMs(t: Timer) = java.time.Duration.between(t.startedAt, t.pausedAt ?: now()).toMillis().coerceAtLeast(0L)
internal fun FakeState.elapsed(t: Timer) = when {
    elapsedMs(t) < 60_000L -> "${elapsedMs(t) / 1000} sec"
    else -> "${elapsedMs(t) / 60_000} min"
}
