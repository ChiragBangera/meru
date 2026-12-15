package com.chiraglabs.meru.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The shade's buttons: logs from the card without opening the app. Every
 * action updates its card in place with Undo ([HabitNotifier.handle]).
 */
class QuickLogReceiver : BroadcastReceiver() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        scope.launch {
            try {
                HabitNotifier.handle(context, intent)
            } catch (e: Exception) {
                android.util.Log.e("Meru", "Notification action failed", e)
            } finally {
                pending.finish()
            }
        }
    }
}
