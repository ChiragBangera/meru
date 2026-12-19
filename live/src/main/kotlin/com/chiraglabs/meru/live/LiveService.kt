package com.chiraglabs.meru.live

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import kotlinx.coroutines.*

/**
 * Holds a session while it runs: started by the widget (tap to talk, tap to end, no app) or by
 * the app. A widget tap may start a microphone service directly; Android lets that one use the
 * mic with the app closed. Shows what's happening in a quiet notification and on the widget.
 */
class LiveService : Service() {
    companion object {
        const val TOGGLE = "com.chiraglabs.meru.live.service.TOGGLE"
        const val END = "com.chiraglabs.meru.live.service.END"
        const val SHOW = "com.chiraglabs.meru.live.service.SHOW"
        private const val CHANNEL = "session"
        private const val ID = 7

        fun intent(context: Context, action: String): Intent = Intent(context, LiveService::class.java).setAction(action)
    }

    private val scope = MainScope()
    private var watching: Job? = null
    private var watched: Conversation? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val call = Live.call(this)
        // Android needs the notification at once, whatever the action.
        val initial = if (intent?.action == TOGGLE && !call.active) WidgetLook.Connecting else WidgetLook.of(call)
        if (!foreground(notification(call, initial))) { stopSelf(); return START_NOT_STICKY }
        when (intent?.action) {
            TOGGLE -> if (call.active) call.end() else {
                if (call.demo) call.reset()
                if (call.configured && micAllowed()) {
                    call.showVoice()
                    call.start(widget = true)
                } else {
                    // Setup isn't done: open the app if Android allows it, and the widget opens it from now on.
                    runCatching { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    LiveWidget.refresh(this)
                }
            }
            END -> call.end()
        }
        watch(call)
        return START_NOT_STICKY
    }

    private fun micAllowed() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun foreground(n: Notification): Boolean = runCatching {
        val type = if (micAllowed()) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
        startForeground(ID, n, type)
        true
    }.getOrElse { TestLog.d("foreground refused: ${it.message}"); false }

    /** Follows the session: widget look and notification change with it; ends with it. */
    private fun watch(call: LiveCall) {
        if (call.active && watched === call.chat && watching?.isActive == true) return
        watching?.cancel()
        watched = call.chat
        watching = scope.launch {
            // Prepare the next frames while the socket connects, without delaying Connecting
            // or holding the lock that publishes the current widget.
            if (call.active && call.phase == Phase.Connecting) launch(Dispatchers.Default) {
                if (LiveWidget.pinned(this@LiveService)) {
                    // Listening is needed next, then Hearing, so leave those two in the two-look cache.
                    for (next in listOf(WidgetLook.Asking, WidgetLook.Hearing, WidgetLook.Listening)) {
                        ensureActive()
                        LiveWidget.frames(next)
                    }
                }
            }
            var shown: WidgetLook? = null
            var shownCompleted = call.chat.completed
            var savedUntil = 0L
            while (isActive && call.active) {
                val now = SystemClock.elapsedRealtime()
                val completed = call.chat.completed
                if (completed != shownCompleted) {
                    shownCompleted = completed
                    savedUntil = now + 2400
                    shown = null
                }
                val base = WidgetLook.of(call)
                val look = if (now < savedUntil && base != WidgetLook.Hearing && base != WidgetLook.Asking) WidgetLook.Saved else base
                if (look != shown) {
                    shown = look
                    val saved = call.chat.saved.size
                    TestLog.d("widget ${look.name} saved=$saved")
                    getSystemService(NotificationManager::class.java).notify(ID, notification(call, look))
                    withContext(Dispatchers.Default) { LiveWidget.show(this@LiveService, look, saved) }
                }
                delay(50)
            }
            // One job owns the final frame and reset. A new session cancels both.
            val saved = call.chat.saved.size
            if (call.phase == Phase.Done) {
                getSystemService(NotificationManager::class.java).notify(ID, notification(call, WidgetLook.Done))
                withContext(Dispatchers.Default) { LiveWidget.show(this@LiveService, WidgetLook.Done, saved) }
                delay(if (saved > 0) 1050 else 550)
            }
            if (!call.active) {
                withContext(Dispatchers.Default) { LiveWidget.refresh(this@LiveService) }
                if (!call.active) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    private fun notification(call: LiveCall, look: WidgetLook): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Meru Live session", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while Meru Live is listening"
                setShowBadge(false)
            })
        }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val end = PendingIntent.getService(this, 1, intent(this, END), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.live_icon)
            .setContentTitle("Meru Live")
            .setContentText(look.label(call.chat.saved.size))
            .setContentIntent(open)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(null, "End", end).build())
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
