package com.chiraglabs.meru.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Every kind of notification the app sends. Each is one Android channel and
 * one switch in Settings › Notifications (NotifSettings board). [channel] ids
 * are new in the redesign; the old ones are deleted on first post.
 */
enum class NotifKind(
    val channel: String,
    val title: String,
    val summary: String,
    val importance: Int,
) {
    HABIT("nudge_habit", "Habit reminders", "At each habit’s moment · heads-up with Done or Start", NotificationManager.IMPORTANCE_HIGH),
    PACING("nudge_pacing", "Pacing nudges", "Count and time habits spread across the day · quiet", NotificationManager.IMPORTANCE_DEFAULT),
    STEP("nudge_step", "Step alerts", "Steps that carry their own time", NotificationManager.IMPORTANCE_DEFAULT),
    MORNING("checkin_morning", "Morning check-in", "8:00 · one question about last night’s unanswered habits", NotificationManager.IMPORTANCE_DEFAULT),
    TASK_DUE("task_due", "Tasks and events", "Tasks when due, all-day ones at 9:00 · events you asked about", NotificationManager.IMPORTANCE_HIGH),
    OVERDUE("task_overdue", "Overdue digest", "Once at 7:00 when anything is late", NotificationManager.IMPORTANCE_DEFAULT),
    TIMER("focus_timer", "Focus timer", "The live card while a session runs · silent", NotificationManager.IMPORTANCE_LOW),
    TIMES_UP("focus_completion", "Time’s up", "Chime and a short buzz · set under Timer sound", NotificationManager.IMPORTANCE_HIGH),
    EVENING_PLAN("plan_evening", "Evening plan", "Shape tomorrow in a minute", NotificationManager.IMPORTANCE_DEFAULT),
    LOOK_BACK("plan_lookback", "Sunday look-back", "Sunday 6 pm · drift and next week’s focus, on Effort", NotificationManager.IMPORTANCE_DEFAULT),
    BACKUP("data_backup", "Backup problems", "Only after two failed nights in a row", NotificationManager.IMPORTANCE_DEFAULT),
}

/** The Sunday look-back: 6 pm (NotifCatalog). */
const val LOOK_BACK_MINUTE = 18 * 60

/** The evening plan's default time: 9 pm (Settings › Your day). */
const val EVENING_PLAN_MINUTE = 21 * 60

private val Context.notifPrefs by preferencesDataStore(name = "notif_prefs")

/** The Settings switches, plus Quiet at night. All on by default. */
class NotifPrefs(private val context: Context) {
    private fun key(kind: NotifKind) = booleanPreferencesKey("on_${kind.name}")
    private val quietKey = booleanPreferencesKey("quiet_night")
    private val masterKey = booleanPreferencesKey("master_on")
    private val eveningKey = androidx.datastore.preferences.core.intPreferencesKey("evening_minute")

    /** When the evening plan arrives, minute of the day. */
    val eveningMinute: Flow<Int> = context.notifPrefs.data.map { it[eveningKey] ?: EVENING_PLAN_MINUTE }

    suspend fun setEveningMinute(minute: Int) {
        context.notifPrefs.edit { it[eveningKey] = minute.coerceIn(0, 24 * 60 - 1) }
    }

    /** The page's master switch: off silences every kind (a running timer's card stays, as Android requires). */
    val master: Flow<Boolean> = context.notifPrefs.data.map { it[masterKey] ?: true }

    suspend fun setMaster(on: Boolean) {
        context.notifPrefs.edit { it[masterKey] = on }
    }

    val all: Flow<Map<NotifKind, Boolean>> = context.notifPrefs.data.map { p ->
        NotifKind.entries.associateWith { p[key(it)] ?: true }
    }
    val quiet: Flow<Boolean> = context.notifPrefs.data.map { it[quietKey] ?: true }

    suspend fun isOn(kind: NotifKind): Boolean {
        val p = context.notifPrefs.data.first()
        return (p[masterKey] ?: true) && (p[key(kind)] ?: true)
    }
    suspend fun isQuiet(): Boolean = quiet.first()

    suspend fun set(kind: NotifKind, on: Boolean) {
        context.notifPrefs.edit { it[key(kind)] = on }
    }

    suspend fun setQuiet(on: Boolean) {
        context.notifPrefs.edit { it[quietKey] = on }
    }
}

object NotifChannels {
    private val legacy = listOf(
        "habit_reminders", "habit_reminders_v2", "habit_alerts_v3",
        "task_reminders", "task_reminders_v2", "task_alerts_v3",
        "focus_timer_complete",
        // Meru's card and peeks; the bead and card were removed on 17 Dec 2026.
        "meru_card", "meru_peek",
    )

    /**
     * Runs on every process start, receivers included, so it costs one binder
     * call when nothing has changed: one read of our channels, then a single
     * batched create only for the ones missing (and deletes only for legacy
     * channels still present). Creating never overrides what the user changed.
     */
    fun ensure(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val existing = runCatching { manager.notificationChannels.associate { it.id to it.name?.toString() } }.getOrDefault(emptyMap())
        for (id in legacy) if (id in existing) runCatching { manager.deleteNotificationChannel(id) }
        // Creating one that's there under an older name only renames it.
        val missing = NotifKind.entries.filter { existing[it.channel] != it.title }
        if (missing.isEmpty()) return
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audio = AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .build()
        manager.createNotificationChannels(
            missing.map { kind ->
                NotificationChannel(kind.channel, kind.title, kind.importance).apply {
                    description = kind.summary
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                    setShowBadge(kind != NotifKind.TIMER)
                    if (kind.importance >= NotificationManager.IMPORTANCE_DEFAULT) {
                        setSound(sound, audio)
                        enableVibration(true)
                        vibrationPattern = longArrayOf(0, 250, 200, 250)
                    } else {
                        setSound(null, null)
                        enableVibration(false)
                    }
                }
            },
        )
    }

    /** Whether Android itself lets this kind through (app allowed and channel not muted). */
    fun allowedBySystem(context: Context, kind: NotifKind): Boolean {
        if (!androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        val ch = context.getSystemService(NotificationManager::class.java)?.getNotificationChannel(kind.channel) ?: return true
        return ch.importance != NotificationManager.IMPORTANCE_NONE
    }
}
