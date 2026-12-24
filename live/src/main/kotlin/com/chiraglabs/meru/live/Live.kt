package com.chiraglabs.meru.live

import android.content.Context
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * The one session of this process. The app screen and the widget both show it. Whenever it is
 * on, a foreground service holds it, so it keeps working with the app closed or the screen off
 * (Android 17 silences background audio without one).
 */
internal object Live {
    @Volatile internal var instance: LiveCall? = null
    private val scope = MainScope()

    fun call(context: Context): LiveCall = instance ?: synchronized(this) {
        instance ?: LiveCall(context.applicationContext).also { call ->
            instance = call
            val app = context.applicationContext
            LiveHaptics(app).follow(call, scope)
            scope.launch {
                snapshotFlow { call.active && !call.demo }.distinctUntilChanged().collect { on ->
                    if (on) runCatching { app.startForegroundService(LiveService.intent(app, LiveService.SHOW)) }
                }
            }
        }
    }
}
