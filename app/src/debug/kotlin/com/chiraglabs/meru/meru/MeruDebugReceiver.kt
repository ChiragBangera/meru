package com.chiraglabs.meru.meru

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Dev app only: walk Meru through a day from adb (Gap check, "Checking a whole day").
 *
 *   adb shell am broadcast -a com.chiraglabs.meru.meru.DEBUG -p com.chiraglabs.sadhana.dev --es cmd on
 *   ... --es cmd at --es time 13:30      Meru's clock reads 13:30 today
 *   ... --es cmd now                     back to the real time
 *   ... --es cmd snap | unsnap           save today's memory before a moved-clock test, put it back after
 *   ... --es cmd refresh | off | level --es level ON_TRACK | reset
 *   ... --es cmd timer --es habit 1 --es seconds 15   (with the app open)
 *   ... --es cmd bead --es value on|off            0.3: the bead over other apps (needs the overlay permission)
 *   ... --es cmd beadsize --es value large|standard
 *   ... --es cmd inside --es value on|off          Inside Meru too
 *   ... --es cmd height --es value 0.5             where it rests, as a share of the screen
 *   ... --es cmd edge --es value left|right        which edge it rests on
 *   ... --es cmd push --es value 40                pushes the bead 40 dp into the edge; without a value, lets go
 *   ... --es cmd a11y                              logs the bead's TalkBack label and actions
 *   ... --es cmd a11y --es value "Tuck for 1 hour" performs that action, as TalkBack would
 *   ... --es cmd notifs --es value on|off          Settings › Notifications › All notifications
 *   ... --es cmd away --es value on|off|phone      pretend a call or the camera has the phone (phone: read it)
 */
class MeruDebugReceiver : BroadcastReceiver() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val cmd = intent.getStringExtra("cmd") ?: return
        val pending = goAsync()
        scope.launch {
            try {
                val prefs = MeruPrefs(app)
                when (cmd) {
                    "on" -> Meru.setOn(app, true)
                    "off" -> Meru.setOn(app, false)
                    "reset" -> prefs.setMemory(MeruMemory(day = com.chiraglabs.meru.data.Schedule.startOfDayMillis(MeruClock.now(app)) - 86_400_000L))
                    "level" -> prefs.setLevel(MeruLevel.of(intent.getStringExtra("level")))
                    "at" -> {
                        val (h, m) = (intent.getStringExtra("time") ?: "12:00").split(":").map { it.toInt() }
                        val zone = java.time.ZoneId.systemDefault()
                        val at = java.time.LocalDate.now(zone).atTime(h, m).atZone(zone).toInstant().toEpochMilli()
                        MeruClock.setDebugNow(app, at)
                    }
                    "now" -> MeruClock.setDebugNow(app, null)
                    // 0.4: Today's one Meru-off card, as an update with Meru off would raise it.
                    "offcard" -> { app.getSharedPreferences("meru_flags", Context.MODE_PRIVATE).edit().remove("meru_off_card").apply(); MeruPrefs.setMeruOffCardDue(app) }
                    // Keep today's memory safe across a test with a moved clock.
                    "snap" -> app.getSharedPreferences("meru_debug", Context.MODE_PRIVATE).edit()
                        .putString("snap", MeruMemoryCodec.encode(prefs.memory())).commit()
                    "unsnap" -> app.getSharedPreferences("meru_debug", Context.MODE_PRIVATE).getString("snap", null)
                        ?.let { prefs.setMemory(MeruMemoryCodec.decode(it)) }
                    "away" -> MeruSignals.debugAway = when (intent.getStringExtra("value")) { "on" -> true; "off" -> false; else -> null }
                    "bead" -> prefs.setBeadOn(intent.getStringExtra("value") != "off")
                    "beadsize" -> prefs.setSize(intent.getStringExtra("value") == "large")
                    "inside" -> prefs.setInsideToo(intent.getStringExtra("value") == "on")
                    "height" -> MeruPrefs.setHeight(app, intent.getStringExtra("value")?.toFloatOrNull() ?: MeruPrefs.DEFAULT_HEIGHT)
                    "edge" -> prefs.setEdge(BeadEdge.of(intent.getStringExtra("value")?.uppercase()))
                    "push" -> kotlinx.coroutines.withContext(Dispatchers.Main) {
                        com.chiraglabs.meru.ui.meru.BeadWindow.debugPush(intent.getStringExtra("value")?.toFloatOrNull())
                    }
                    "carda11y" -> kotlinx.coroutines.withContext(Dispatchers.Main) {
                        com.chiraglabs.meru.ui.meru.CardWindow.describeAccessibility().forEach { Log.d("MeruDebug", "card $it") }
                    }
                    "a11y" -> kotlinx.coroutines.withContext(Dispatchers.Main) {
                        val label = intent.getStringExtra("value")
                        if (label != null) Log.d("MeruDebug", "a11y perform '$label': ${com.chiraglabs.meru.ui.meru.BeadWindow.performAccessibility(label)}")
                        com.chiraglabs.meru.ui.meru.BeadWindow.describeAccessibility().forEach { Log.d("MeruDebug", "a11y $it") }
                    }
                    "notifs" -> {
                        com.chiraglabs.meru.notifications.NotifPrefs(app).setMaster(intent.getStringExtra("value") != "off")
                        (app as com.chiraglabs.meru.MeruApp).notifications.rescheduleAll()
                    }
                    // A short session for checking Time's up (start it with the app open).
                    "timer" -> {
                        val id = intent.getStringExtra("habit")?.toLongOrNull() ?: 1L
                        val h = (app as com.chiraglabs.meru.MeruApp).repository.allHabits.first().first { it.id == id }
                        com.chiraglabs.meru.timer.SessionTimerService.start(app, h.id, h.title, h.icon, intent.getStringExtra("seconds")?.toIntOrNull() ?: 15)
                    }
                }
                Meru.update(app)
                val loaded = MeruSource.load(app)
                val f = MeruEngine.decide(loaded.inputs, prefs.memory())
                Log.d("MeruDebug", "cmd=$cmd at=${loaded.inputs.nowMinute / 60}:${loaded.inputs.nowMinute % 60} state=${f.card.state} '${f.card.title}' / '${f.card.body}' buttons=${f.card.buttons.map { it.label }} items=${loaded.inputs.items.size}")
                Log.d("MeruDebug", "bead canShow=${MeruBead.canShow(app)} service=${MeruService.running} frame=${f.bead?.let { "${it.sky}/${it.light}/${it.pose} pill=${it.pill?.kind} tail=${it.tail.size} owed=${it.owed}" }} kept=${loaded.inputs.kept?.let { k -> "${k.key} ${(loaded.inputs.now - k.at) / 1000}s ago" }}")
            } catch (e: Exception) {
                Log.e("MeruDebug", "failed", e)
            } finally {
                pending.finish()
            }
        }
    }
}
