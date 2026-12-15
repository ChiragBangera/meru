package com.chiraglabs.meru.meru

import android.app.Activity
import android.app.AppOpsManager
import android.app.Application
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What the phone tells Meru about the bead (Meru 0.3 plan, Build board): the
 * screen going off and the unlock, Do Not Disturb, Display over other apps
 * being switched in Settings, whether the app itself is on screen, and (slice
 * 7) a call or another app using the camera.
 *
 * Slice 0 found: none of these needs a permission; the unlock (USER_PRESENT)
 * is sent by System UI, so the receiver must be exported to hear it.
 */
object MeruSignals {

    private val main = Handler(Looper.getMainLooper())
    private var receiver: BroadcastReceiver? = null
    private var opsWatch: AppOpsManager.OnOpChangedListener? = null
    private var modeWatch: Any? = null
    private var cameraWatch: CameraManager.AvailabilityCallback? = null
    private var torchWatch: CameraManager.TorchCallback? = null

    /** Cameras another app has open now. The app never opens one, so any id here is someone else's. */
    private val camerasInUse = HashSet<String>()

    /**
     * Flashes another app's camera has made unavailable. Phone makers' own
     * camera apps often open a hidden camera (one maker's opens id 4)
     * that the camera list never reports to other apps, but the flash it
     * shares still goes unavailable while it is open, and comes back after.
     */
    private val flashesHeld = HashSet<String>()
    @Volatile private var cameraBusy = false

    /** A call is ringing or on, a phone call or a voice or video call in an app (spike (c): audio mode, no permission). */
    fun inCall(context: Context): Boolean {
        val mode = context.getSystemService(AudioManager::class.java)?.mode ?: return false
        return mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_CALL_SCREENING
    }

    /** Another app has had the camera for a moment (a face unlock's glance doesn't count). */
    fun cameraInUse(): Boolean = cameraBusy

    /** State 14: a call or the camera has the phone; the bead turns to a dim crescent. */
    fun away(context: Context): Boolean = debugAway ?: (inCall(context) || cameraInUse())

    /** Dev app: pretend a call or the camera has the phone (null: read the phone). */
    @Volatile var debugAway: Boolean? = null

    /** The screen is on and unlocked: a bead can be seen, and a bloom can show (rule 17). */
    fun screenOn(context: Context): Boolean {
        val power = context.getSystemService(PowerManager::class.java)
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        return (power?.isInteractive ?: true) && !(keyguard?.isKeyguardLocked ?: false)
    }

    /** Do Not Disturb, in any of its forms: with the bead, night (rule 21). */
    fun dnd(context: Context): Boolean {
        val filter = context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
            ?: NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        return filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY ||
            filter == NotificationManager.INTERRUPTION_FILTER_ALARMS ||
            filter == NotificationManager.INTERRUPTION_FILTER_NONE
    }

    /**
     * Listens while the bead is wanted (Meru on, Over other apps on), whether or
     * not Android allows it yet, so allowing it in Settings brings the bead out
     * at once. Called after every decision; cheap when nothing changes.
     */
    fun listen(context: Context, wanted: Boolean) {
        val app = context.applicationContext
        main.post { if (wanted) start(app) else stop(app) }
    }

    private fun start(app: Context) {
        if (receiver == null) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    when (i.action) {
                        // Hidden on the lock screen: nothing to draw under it.
                        Intent.ACTION_SCREEN_OFF -> MeruBead.screenChanged(app, false)
                        Intent.ACTION_USER_PRESENT -> MeruBead.screenChanged(app, true)
                        Intent.ACTION_SCREEN_ON -> if (screenOn(app)) MeruBead.screenChanged(app, true)
                        NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED -> {
                            MeruTrace.log(app, "do not disturb ${if (dnd(app)) "on" else "off"}")
                            Meru.refreshAsync(app)
                        }
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            }
            ContextCompat.registerReceiver(app, r, filter, ContextCompat.RECEIVER_EXPORTED)
            receiver = r
        }
        if (modeWatch == null) {
            val audio = app.getSystemService(AudioManager::class.java)
            if (audio != null) {
                var was = inCall(app)
                val w = AudioManager.OnModeChangedListener {
                    val now = inCall(app)
                    if (now != was) {
                        was = now
                        MeruTrace.log(app, if (now) "call started" else "call ended")
                        if (!now) MeruPauses.note(app, "call ended")
                        Meru.refreshAsync(app)
                    }
                }
                runCatching { audio.addOnModeChangedListener(ContextCompat.getMainExecutor(app), w) }.onSuccess { modeWatch = w }
            }
        }
        if (cameraWatch == null) {
            val cams = app.getSystemService(CameraManager::class.java)
            if (cams != null) {
                val w = object : CameraManager.AvailabilityCallback() {
                    override fun onCameraUnavailable(cameraId: String) {
                        camerasInUse += cameraId
                        // Face unlock and some lock screens open the front camera for a moment; wait it out.
                        main.postDelayed(settle(app), CAMERA_SETTLE_MS)
                    }
                    override fun onCameraAvailable(cameraId: String) {
                        camerasInUse -= cameraId
                        if (camerasInUse.isEmpty() && flashesHeld.isEmpty()) settle(app).run()
                    }
                }
                // Registering reports every camera once; those first calls set the starting state.
                runCatching { cams.registerAvailabilityCallback(w, main) }.onSuccess { cameraWatch = w }
            }
        }
        if (torchWatch == null) {
            val cams = app.getSystemService(CameraManager::class.java)
            if (cams != null) {
                val w = object : CameraManager.TorchCallback() {
                    override fun onTorchModeUnavailable(cameraId: String) {
                        flashesHeld += cameraId
                        main.postDelayed(settle(app), CAMERA_SETTLE_MS)
                    }
                    // Called when the flash is free again (on or off: the torch itself doesn't count).
                    override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                        if (flashesHeld.remove(cameraId) && camerasInUse.isEmpty() && flashesHeld.isEmpty()) settle(app).run()
                    }
                }
                // Registering reports each flash once, like the cameras above.
                runCatching { cams.registerTorchCallback(w, main) }.onSuccess { torchWatch = w }
            }
        }
        if (opsWatch == null) {
            val ops = app.getSystemService(AppOpsManager::class.java) ?: return
            val w = AppOpsManager.OnOpChangedListener { op, pkg ->
                if (op == AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW && pkg == app.packageName) {
                    // Settings writes the change a moment after the callback; read it after that.
                    main.postDelayed({
                        MeruTrace.log(app, "display over other apps ${if (MeruBead.allowed(app)) "allowed" else "off"}")
                        Meru.refreshAsync(app)
                    }, 300)
                }
            }
            runCatching { ops.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, app.packageName, w) }
                .onSuccess { opsWatch = w }
        }
    }

    private const val CAMERA_SETTLE_MS = 1_500L
    private var settleTask: Runnable? = null

    /** Reads the camera set once it has held still, and refreshes Meru if that changed. */
    private fun settle(app: Context): Runnable {
        settleTask?.let { main.removeCallbacks(it) }
        val r = Runnable {
            settleTask = null
            val busy = camerasInUse.isNotEmpty() || flashesHeld.isNotEmpty()
            if (busy != cameraBusy) {
                cameraBusy = busy
                MeruTrace.log(app, if (busy) "camera in use" else "camera free")
                Meru.refreshAsync(app)
            }
        }
        settleTask = r
        return r
    }

    private fun stop(app: Context) {
        receiver?.let { runCatching { app.unregisterReceiver(it) } }
        receiver = null
        opsWatch?.let { w -> app.getSystemService(AppOpsManager::class.java)?.let { runCatching { it.stopWatchingMode(w) } } }
        opsWatch = null
        (modeWatch as? AudioManager.OnModeChangedListener)?.let { w ->
            app.getSystemService(AudioManager::class.java)?.let { runCatching { it.removeOnModeChangedListener(w) } }
        }
        modeWatch = null
        cameraWatch?.let { w -> app.getSystemService(CameraManager::class.java)?.let { runCatching { it.unregisterAvailabilityCallback(w) } } }
        cameraWatch = null
        torchWatch?.let { w -> app.getSystemService(CameraManager::class.java)?.let { runCatching { it.unregisterTorchCallback(w) } } }
        torchWatch = null
        settleTask?.let { main.removeCallbacks(it) }
        settleTask = null
        camerasInUse.clear()
        flashesHeld.clear()
        cameraBusy = false
    }
}

/**
 * Whether one of the app's own screens is in front: the bead hides there
 * unless Inside Meru too is on (Bead board: "the app already shows the day").
 */
object AppInFront : Application.ActivityLifecycleCallbacks {

    private val started = MutableStateFlow(0)
    private val _shown = MutableStateFlow(false)
    val shown: StateFlow<Boolean> get() = _shown

    fun register(app: Application) = app.registerActivityLifecycleCallbacks(this)

    override fun onActivityStarted(activity: Activity) = set(started.value + 1, activity)
    override fun onActivityStopped(activity: Activity) = set((started.value - 1).coerceAtLeast(0), activity)

    private fun set(n: Int, activity: Activity) {
        started.value = n
        val now = n > 0
        if (now == _shown.value) return
        _shown.value = now
        MeruBead.appInFront(activity.applicationContext, now)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
