package com.chiraglabs.meru

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.chiraglabs.meru.live.LiveWidget

/**
 * The widget's and the notification's way into Meru. Talking turns the microphone on, so it has
 * its own door, an alias other apps can't open; Meru's normal screen is open to every launcher.
 */
object VoiceEntry {
    private const val NAME = "com.chiraglabs.meru.VoiceEntry"
    private const val SHOW = "com.chiraglabs.meru.voice.SHOW"

    /** [action]: [LiveWidget.TALK] to start talking, or null to just open Meru. */
    fun intent(context: Context, action: String?): Intent =
        Intent(action ?: SHOW).setComponent(ComponentName(context.packageName, NAME))

    /** Coming back from Recents replays the last intent: that isn't someone asking to talk. */
    fun asksToTalk(i: Intent?): Boolean = i != null && i.action == LiveWidget.TALK && i.component?.className == NAME &&
        i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
}
