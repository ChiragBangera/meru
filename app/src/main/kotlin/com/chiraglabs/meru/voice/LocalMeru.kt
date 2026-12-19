package com.chiraglabs.meru.voice

import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.live.MeruPort
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

/**
 * Meru Live inside Meru: voice calls Meru's actions directly, in the same app. No door, no
 * signing checks, nothing crosses between apps. The actions, their checks and the reports are
 * the same code the voice door uses for the separate app. One per session, so undo is per session.
 */
class LocalMeru(app: MeruApp) : MeruPort {
    private val voice = VoiceActions(app.repository, app.database, timer = AppVoiceTimer(app))

    override val label = "Meru"
    override val actions: Set<String> get() = VoiceContract.ACTIONS.toSet()

    // Called on the session's tool thread, never the main one.
    override fun call(name: String, args: JSONObject, heard: List<String>): JSONObject = runBlocking { voice.call(name, args, heard) }

    override fun brief(): String = runBlocking { voice.brief() }
}
