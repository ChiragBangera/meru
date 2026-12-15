package com.chiraglabs.meru.ui.meru

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.chiraglabs.meru.R
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.meru.Meru
import com.chiraglabs.meru.meru.MeruBead
import com.chiraglabs.meru.meru.MeruClock
import com.chiraglabs.meru.meru.MeruEngine
import com.chiraglabs.meru.meru.MeruPrefs
import com.chiraglabs.meru.meru.MeruSignals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Quick Settings tile (Meru 0.3 slice 7, Build board): on while the bead is
 * out; a tap tucks it for an hour, or wakes it if it's tucked. Off with words
 * when it can't: Meru off, or Display over other apps not allowed.
 */
class MeruTile : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onStartListening() {
        super.onStartListening()
        scope.launch { show() }
    }

    override fun onClick() {
        super.onClick()
        val app = applicationContext
        scope.launch {
            val prefs = MeruPrefs(app)
            if (!prefs.isOn() || !MeruBead.canShow(app)) return@launch
            val now = MeruClock.now(app)
            val tucked = prefs.memory().tuckedUntil > now
            Meru.update(app) { if (tucked) MeruEngine.wake(it) else MeruEngine.tuck(it, now) }
            show()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    private suspend fun show() {
        val app = applicationContext
        val prefs = MeruPrefs(app)
        val on = prefs.isOn()
        val can = on && MeruBead.canShow(app)
        val now = MeruClock.now(app)
        val until = prefs.memory().tuckedUntil.takeIf { it > now }
        val is24 = android.text.format.DateFormat.is24HourFormat(app)
        val untilMinute = until?.let { ((it - Schedule.startOfDayMillis(it)) / 60_000L).toInt() }
        val words = tileWords(on, can, until, now, MeruSignals.dnd(app), untilMinute, is24)
        withContext(Dispatchers.Main) {
            val t = qsTile ?: return@withContext
            t.label = "Meru"
            // 0.4 Tile board: the bead and tail while out, its tucked twin while tucked.
            t.icon = Icon.createWithResource(app, if (until != null) R.drawable.ic_meru_tucked else R.drawable.ic_meru_bead)
            t.state = when {
                !can -> Tile.STATE_UNAVAILABLE
                until != null -> Tile.STATE_INACTIVE
                else -> Tile.STATE_ACTIVE
            }
            t.subtitle = words.subtitle
            t.contentDescription = "Meru, ${words.spoken}"
            t.stateDescription = words.spoken
            t.updateTile()
        }
    }

    /** The tile's short subtitle (TileIcons board) and the longer words TalkBack reads. */
    data class TileWords(val subtitle: String, val spoken: String)

    companion object {
        /**
         * TileIcons board: "Out", and "Tucked for 1 h" for the tile's own hour tuck.
         * A longer tuck (quiet until morning) still names its time, in 12 h or 24 h.
         */
        fun tileWords(on: Boolean, can: Boolean, until: Long?, now: Long, dnd: Boolean, untilMinute: Int?, is24: Boolean): TileWords = when {
            !on -> TileWords("Off", "off")
            !can -> TileWords("Not over other apps", "not allowed over other apps")
            until != null && until - now <= MeruEngine.TUCK_MINUTES * 60_000L -> {
                val till = untilMinute?.let { com.chiraglabs.meru.meru.meruClock(it, is24) }
                TileWords("Tucked for 1 h", if (till != null) "tucked for 1 hour, till $till. Tap to bring it out" else "tucked for 1 hour. Tap to bring it out")
            }
            until != null -> {
                val till = untilMinute?.let { com.chiraglabs.meru.meru.meruClock(it, is24) } ?: ""
                TileWords("Tucked till $till", "tucked till $till. Tap to bring it out")
            }
            dnd -> TileWords("Night · Do Not Disturb", "night, Do Not Disturb is on")
            else -> TileWords("Out", "out. Tap to tuck it for 1 hour")
        }


        /** Asks the tile to read Meru again, if it's in Quick Settings. Cheap when it isn't. */
        fun changed(context: Context) {
            runCatching { requestListeningState(context, ComponentName(context, MeruTile::class.java)) }
        }
    }
}
