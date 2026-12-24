package com.chiraglabs.meru.live

import android.Manifest
import android.app.KeyguardManager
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
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.*

/**
 * Holds a session while it runs: started by the widget (tap to call, tap to hang up, no app) or by
 * the app. A widget tap may start a microphone service directly; Android lets that one use the
 * mic with the app closed. Shows what's happening in a quiet notification and on the widget.
 */
class LiveService : Service() {
    companion object {
        /** The widget's button, when it showed a call. */
        const val CALL = "com.chiraglabs.meru.live.service.CALL"
        /** The widget's red button. */
        const val HANG_UP = "com.chiraglabs.meru.live.service.HANG_UP"
        /** "End call" in the notification. */
        const val END = "com.chiraglabs.meru.live.service.END"
        const val SHOW = "com.chiraglabs.meru.live.service.SHOW"
        private const val CHANNEL = "session"
        private const val ID = 7
        /** One step of the wave, in ms: the home screen glides for just as long (anim/widget_glide_*). */
        internal const val STEP = 100L
        /** How long a save may still take after hanging up. */
        private const val SAVING = 8_000L
        private val CALLING = WidgetFace.of(Seen(active = true, phase = Phase.Connecting))

        /** A paused call was closed: its notification and its place on the widget go. */
        internal fun clear(context: Context) {
            context.getSystemService(NotificationManager::class.java).cancel(ID)
            Thread { runCatching { LiveWidget.rest(context) } }.start()
        }

        fun intent(context: Context, action: String): Intent = Intent(context, LiveService::class.java).setAction(action)
    }

    private val scope = MainScope()
    private var watching: Job? = null
    private var watched = 0
    private var startedAt = -Tap.TOO_SOON
    private var lastStart = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val call = Live.call(this)
        val now = SystemClock.elapsedRealtime()
        val tap = when (intent?.action) {
            CALL -> Tap.of(wantsCall = true, call.active, now - startedAt)
            HANG_UP -> Tap.of(wantsCall = false, call.active, now - startedAt)
            END -> Tap.End
            else -> null
        }
        // Android needs the notification at once, whatever the action.
        if (!foreground(notification(if (tap == Tap.Start) CALLING else face(call, Long.MAX_VALUE)))) { stopSelf(startId); return START_NOT_STICKY }
        when (tap) {
            Tap.Start -> {
                startedAt = now
                LiveHaptics.tap(this, strong = true)
                if (call.demo) call.reset()
                if (call.configured && micAllowed()) {
                    call.showVoice()
                    call.start()
                } else {
                    // Setup isn't done: open the app if Android allows it, and the widget opens it from now on.
                    runCatching { startActivity(LiveHost.open(this, LiveWidget.TALK).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    scope.launch(Dispatchers.Default) { LiveWidget.refresh(this@LiveService) }
                }
            }
            Tap.End -> call.end()
            // The home screen has already flipped the button: put it back.
            Tap.Redraw -> scope.launch(Dispatchers.Default) { LiveWidget.refresh(this@LiveService) }
            null -> Unit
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

    /** What the call looks like now. [sinceSave]: milliseconds since the last thing was saved. */
    private fun face(call: LiveCall, sinceSave: Long) = WidgetFace.of(Seen(
        active = call.active, phase = call.phase, paused = call.paused, heard = call.heard, lost = call.lost, again = call.again, overflow = call.overflow,
        doing = call.doing, question = call.chat.caption, done = call.doneLine, sinceSave = sinceSave, error = call.chat.error, locked = locked,
    ))

    private var locked = false

    /** Follows the call: the widget and the notification change with it, and end with it. */
    private fun watch(call: LiveCall) {
        // The same one also shows how the call ended: what was saved just before a hang-up stays its moment.
        if (watched == call.run && watching?.isActive == true) return
        watching?.cancel()
        val chat = call.chat
        watched = call.run
        watching = scope.launch {
            val screen = getSystemService(PowerManager::class.java)
            val guard = getSystemService(KeyguardManager::class.java)
            val wave = Wave()
            val moving = LiveWidget.moving(this@LiveService)
            var awake = true
            var shown: WidgetFace? = null
            var completed = chat.completed
            var savedAt: Long? = null
            fun sinceSave() = savedAt?.let { SystemClock.elapsedRealtime() - it } ?: Long.MAX_VALUE
            fun current(): WidgetFace {
                if (chat.completed != completed) { completed = chat.completed; savedAt = SystemClock.elapsedRealtime() }
                return face(call, sinceSave())
            }
            suspend fun follow() {
                val face = current()
                if (face == shown) return
                shown = face
                publish(face, wave.levels(Wave.BARS))
            }
            var tick = 0
            var next = SystemClock.elapsedRealtime()
            var loudness = 0f
            while (isActive && call.active) {
                if (tick % 10 == 0) { awake = screen.isInteractive; locked = guard.isKeyguardLocked }
                follow()
                // Ten steps a second, only while somebody can see it and it is their turn.
                // The mean of the two looks a step has.
                loudness += call.loudness() / 2
                if (tick % 2 == 0) {
                    if (moving && awake && (shown?.look == WidgetLook.Hearing || shown?.look == WidgetLook.Asking) && wave.push(loudness)) {
                        val levels = wave.levels(Wave.BARS)
                        withContext(Dispatchers.Default) { LiveWidget.wave(this@LiveService, levels) }
                    }
                    loudness = 0f
                }
                tick++
                // By the clock and not "50 ms after the last one": an uneven beat shows as shaking.
                val now = SystemClock.elapsedRealtime()
                next = maxOf(next + STEP / 2, now)
                delay(next - now)
            }
            // One job owns what is left to show, and the way back to rest. A new call cancels both.
            if (call.phase == Phase.Done || call.paused) {
                follow()
                // Hung up in the middle of a save: it finishes, and is shown.
                withTimeoutOrNull(SAVING) { while (call.saving) delay(50) }
                follow()
                if (shown?.look == WidgetLook.Saved) { delay((WidgetFace.TICK - sinceSave()).coerceAtLeast(0)); follow() }
                if (shown?.look == WidgetLook.Failed && !call.paused) delay(5_000)
                follow()
            }
            if (call.paused) {
                // The widget keeps its "Tap to go on". Nothing listens, so nothing has to be held open.
                if (stopSelfResult(lastStart)) {
                    stopForeground(STOP_FOREGROUND_DETACH)
                    shown?.let { getSystemService(NotificationManager::class.java).notify(ID, notification(it, paused = true)) }
                }
            } else if (!call.active) {
                withContext(Dispatchers.Default) { LiveWidget.rest(this@LiveService) }
                // Not if a tap is already on its way: its start is still to come.
                if (!call.active && stopSelfResult(lastStart)) stopForeground(STOP_FOREGROUND_REMOVE)
            }
        }
    }

    private suspend fun publish(face: WidgetFace, levels: List<Int>) {
        TestLog.d("widget ${face.look.name}${if (face.hint == null) "" else ": ${face.hint}"}")
        getSystemService(NotificationManager::class.java).notify(ID, notification(face))
        withContext(Dispatchers.Default) { LiveWidget.show(this@LiveService, face, levels) }
    }

    /** Typing without the microphone: Android lets that run for about three minutes. */
    override fun onTimeout(startId: Int) {
        val call = Live.call(this)
        call.pause()
        // Said here and not by the job that follows the call: that one ends with this service.
        watching?.cancel()
        val face = face(call, Long.MAX_VALUE)
        stopForeground(STOP_FOREGROUND_DETACH)
        getSystemService(NotificationManager::class.java).notify(ID, notification(face, paused = true))
        val app = applicationContext
        Thread { runCatching { LiveWidget.show(app, face, emptyList()) } }.start()
        stopSelf()
    }

    private fun notification(face: WidgetFace, paused: Boolean = false): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "${getString(R.string.live_name)} session", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while Meru is listening"
                setShowBadge(false)
            })
        }
        val open = PendingIntent.getActivity(this, 3, LiveHost.open(this, null).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val end = PendingIntent.getService(this, 1, intent(this, END), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val goOn = PendingIntent.getForegroundService(this, 2, intent(this, CALL), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun says(text: String) = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.live_icon)
            .setContentTitle(getString(R.string.live_name))
            .setContentText(text)
        val label = face.label.ifEmpty { getString(R.string.live_name) }
        return says(face.hint ?: label)
            // A locked phone that hides private notifications shows that Meru is on, not what was saved.
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(says(label).build())
            .setContentIntent(open)
            .setOngoing(!paused)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(if (paused) Notification.Action.Builder(null, getString(R.string.go_on), goOn).build()
                else Notification.Action.Builder(null, getString(R.string.end_call), end).build())
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
