package com.chiraglabs.meru.voice

import android.text.format.DateFormat
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.live.MeruPort
import com.chiraglabs.meru.notifications.NotifChannels
import com.chiraglabs.meru.notifications.NotifKind
import com.chiraglabs.meru.notifications.NotifPrefs
import kotlin.random.Random
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

/**
 * Meru Live inside Meru: voice calls Meru's actions directly, in the same app. No door, no
 * signing checks, nothing crosses between apps. The actions, their checks and the reports are
 * the same code the voice door uses for the separate app. One per session, so undo is per session.
 */
class LocalMeru(app: MeruApp) : MeruPort {
    private val voice = voiceActions(app)

    override val label = "Meru"
    override val actions: Set<String> get() = VoiceContract.ACTIONS.toSet()

    // Called on the session's tool thread, never the main one.
    override fun call(name: String, args: JSONObject, heard: List<String>): JSONObject = runBlocking { voice.call(name, args, heard) }

    override fun open(): String = voice.openPlan()

    override fun title(id: String): String? = runBlocking { voice.title(id) }

    override fun brief(): String = runBlocking { voice.brief() }
}

/** Meru's actions over its real data, for voice in Meru and for the voice door. */
internal fun voiceActions(app: MeruApp) = VoiceActions(
    app.repository, app.database, timer = AppVoiceTimer(app),
    usual = { app.settings.remindBefore.first() },
    book = GoogleEventBook(app.googleCalendar, app.calendarEditor, app.eventReminders, { NotifChannels.allowedBySystem(app, NotifKind.TASK_DUE) && runBlocking { NotifPrefs(app).isOn(NotifKind.TASK_DUE) } }) { VoiceCalendar.state(app) },
    is24 = { DateFormat.is24HourFormat(app) },
    firstRef = Random.nextInt(100, 900),
    desk = app.datesDesk,
    plan = VoicePlan(app.planDesk, {
        when {
            app.googleCalendar.choices.state.value.calendars.isEmpty() -> PlanCalendar.NONE
            VoiceCalendar.on(app) -> PlanCalendar.READY
            else -> PlanCalendar.OFF
        }
    }, { DateFormat.is24HourFormat(app) }),
)
