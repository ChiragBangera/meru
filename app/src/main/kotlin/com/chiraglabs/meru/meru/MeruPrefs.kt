package com.chiraglabs.meru.meru

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.meruStore by preferencesDataStore(name = "meru_prefs")

/**
 * Meru's settings (Setup, Settings › Meru) and its memory of today. Off by
 * default: nothing changes for anyone until they hand their reminders over.
 */
class MeruPrefs(private val context: Context) {

    private object Keys {
        val on = booleanPreferencesKey("on")
        val level = stringPreferencesKey("level")
        val morning = booleanPreferencesKey("morning_on")
        val evening = booleanPreferencesKey("evening_on")
        val lookBack = booleanPreferencesKey("look_back_on")
        val vibrate = booleanPreferencesKey("timer_vibration")
        val meetShown = booleanPreferencesKey("meet_shown")
        val memory = stringPreferencesKey("memory")
        // Stored under its first name; renaming the key would reset the setting on every phone.
        val inside = booleanPreferencesKey("bead_inside_sadhana")
        val edge = stringPreferencesKey("bead_edge")
        val size = stringPreferencesKey("bead_size")
        // 0.4
        val tuckApps = androidx.datastore.preferences.core.stringSetPreferencesKey("tuck_apps")
        val tuckAppsSet = booleanPreferencesKey("tuck_apps_set")
        val askDue = booleanPreferencesKey("usage_ask_due")
        val askDone = booleanPreferencesKey("usage_ask_done")
        val askName = stringPreferencesKey("usage_ask_name")
        val stepBack = booleanPreferencesKey("coach_step_back")
        val betterTimes = booleanPreferencesKey("coach_better_times")
        val steppedBack = androidx.datastore.preferences.core.stringSetPreferencesKey("coach_stepped_back")
        val notBefore = stringPreferencesKey("coach_not_before")
        val shownUntil = stringPreferencesKey("coach_shown_until")
        val planBefore = stringPreferencesKey("coach_plan_before")
    }

    private val data: Flow<Preferences> get() = context.meruStore.data

    val on: Flow<Boolean> = data.map { it[Keys.on] ?: false }
    val level: Flow<MeruLevel> = data.map { MeruLevel.of(it[Keys.level]) }
    val morningOn: Flow<Boolean> = data.map { it[Keys.morning] ?: true }
    val eveningOn: Flow<Boolean> = data.map { it[Keys.evening] ?: true }
    val lookBackOn: Flow<Boolean> = data.map { it[Keys.lookBack] ?: true }

    /** A soft vibration when a timer ends. Off: a timer ends in silence. */
    val timerVibration: Flow<Boolean> = data.map { it[Keys.vibrate] ?: false }

    /** Meet Meru has been offered once (after onboarding, or from What's new). */
    val meetShown: Flow<Boolean> = data.map { it[Keys.meetShown] ?: false }

    suspend fun isOn(): Boolean = on.first()

    /**
     * 0.3 · Where it shows › Over other apps: the bead, when Android allows it
     * (MeruBead.canShow). Kept as a plain flag too, so the windows and receivers
     * can read it at once. Off until set up.
     */
    val beadOn: Flow<Boolean> = data.map { it[booleanPreferencesKey(KEY_BEAD)] ?: false }

    /** Inside Meru too: off hides the bead while the app is open. */
    val insideToo: Flow<Boolean> = data.map { it[Keys.inside] ?: false }

    /** Which edge it rests on: dragging it there, or TalkBack's Move to the other edge, remembers it. */
    val edge: Flow<BeadEdge> = data.map { BeadEdge.of(it[Keys.edge]) }

    /** Standard 44 dp or Large 56 dp. */
    val size: Flow<String> = data.map { it[Keys.size] ?: SIZE_STANDARD }

    suspend fun setBeadOn(value: Boolean) {
        context.meruStore.edit { it[booleanPreferencesKey(KEY_BEAD)] = value }
        flags(context).edit().putBoolean(FLAG_BEAD, value).apply()
    }

    suspend fun setInsideToo(value: Boolean) = context.meruStore.edit { it[Keys.inside] = value }
    suspend fun setEdge(value: BeadEdge) {
        setEdgeNow(context, value)
        context.meruStore.edit { it[Keys.edge] = value.name }
    }
    suspend fun setSize(large: Boolean) = context.meruStore.edit { it[Keys.size] = if (large) SIZE_LARGE else SIZE_STANDARD }

    /**
     * Turning on starts a fresh memory: nothing that already passed today
     * catches up. Use [Meru.setOn], which also switches the reminders over.
     */
    suspend fun setOn(value: Boolean) {
        context.meruStore.edit {
            it[Keys.on] = value
            it[Keys.memory] = MeruMemoryCodec.encode(MeruMemory())
        }
        flags(context).edit().putBoolean(FLAG_ON, value).apply()
    }

    companion object {
        private const val FLAGS = "meru_flags"
        private const val FLAG_ON = "on"
        private const val FLAG_BEAD = "bead"
        private const val FLAG_HEIGHT = "bead_height"
        private const val FLAG_EDGE = "bead_edge"
        private const val KEY_BEAD = "bead_on"
        internal const val FLAG_LAST_CARD = "last_card"
        const val SIZE_STANDARD = "standard"
        const val SIZE_LARGE = "large"

        /** About a third of the way down (Bead board). */
        const val DEFAULT_HEIGHT = 1f / 3f

        internal fun flags(context: Context) = context.getSharedPreferences(FLAGS, Context.MODE_PRIVATE)

        /** A plain read for receivers that must decide at once (a stale alarm from before Meru). */
        fun isOnNow(context: Context): Boolean = flags(context).getBoolean(FLAG_ON, false)

        fun beadOnNow(context: Context): Boolean = flags(context).getBoolean(FLAG_BEAD, false)

        /** Where the bead rests, as a share of the screen's height; dragging it there remembers it (slice 4). */
        fun heightNow(context: Context): Float = flags(context).getFloat(FLAG_HEIGHT, DEFAULT_HEIGHT).coerceIn(.08f, .92f)

        fun setHeight(context: Context, value: Float) = flags(context).edit().putFloat(FLAG_HEIGHT, value.coerceIn(.08f, .92f)).apply()

        /** Which edge the bead rests on, read at once (Settings › Meru › Edge writes it too). */
        fun edgeNow(context: Context): BeadEdge = BeadEdge.of(flags(context).getString(FLAG_EDGE, null))

        fun setEdgeNow(context: Context, value: BeadEdge) = flags(context).edit().putString(FLAG_EDGE, value.name).apply()

        /** 5 Nov, Settings › Meru › Opens on: the card's first page, Habits (false) or Tasks. */
        private const val FLAG_OPENS_ON_TASKS = "opens_on_tasks"
        fun opensOnTasksNow(context: Context): Boolean = flags(context).getBoolean(FLAG_OPENS_ON_TASKS, false)
        fun setOpensOnTasks(context: Context, value: Boolean) = flags(context).edit().putBoolean(FLAG_OPENS_ON_TASKS, value).apply()

        /** 0.4, Screens04 board 5: Today's one card for someone updating with Meru off. */
        private const val FLAG_OFF_CARD = "meru_off_card"
        fun setMeruOffCardDue(context: Context) {
            if (!flags(context).contains(FLAG_OFF_CARD)) flags(context).edit().putBoolean(FLAG_OFF_CARD, true).apply()
        }
        fun meruOffCardDue(context: Context): Boolean = flags(context).getBoolean(FLAG_OFF_CARD, false) && !isOnNow(context)
        fun meruOffCardDone(context: Context) = flags(context).edit().putBoolean(FLAG_OFF_CARD, false).apply()
    }

    suspend fun setLevel(value: MeruLevel) = context.meruStore.edit { it[Keys.level] = value.name }
    suspend fun setMorningOn(value: Boolean) = context.meruStore.edit { it[Keys.morning] = value }
    suspend fun setEveningOn(value: Boolean) = context.meruStore.edit { it[Keys.evening] = value }
    suspend fun setLookBackOn(value: Boolean) = context.meruStore.edit { it[Keys.lookBack] = value }
    suspend fun setTimerVibration(value: Boolean) = context.meruStore.edit { it[Keys.vibrate] = value }
    suspend fun setMeetShown() = context.meruStore.edit { it[Keys.meetShown] = true }

    // ── 0.4 ───────────────────────────────────────────────────────────

    /** Tuck in these apps: package names, or null while you haven't changed the list (video and game apps then). */
    val tuckApps: Flow<Set<String>?> = data.map { if (it[Keys.tuckAppsSet] == true) it[Keys.tuckApps] ?: emptySet() else null }

    suspend fun setTuckApps(value: Set<String>) = context.meruStore.edit {
        it[Keys.tuckApps] = value
        it[Keys.tuckAppsSet] = true
    }

    /** The one ask for Usage access: due once a bloom has waited for a pause, done once answered. */
    val usageAskDue: Flow<Boolean> = data.map { it[Keys.askDue] == true && it[Keys.askDone] != true }

    /** The ask is due; [name] is the item that waited ("Read came due while you were in another app"). */
    suspend fun setUsageAskDue(name: String? = null) = context.meruStore.edit {
        if (it[Keys.askDone] != true) {
            it[Keys.askDue] = true
            if (name != null) it[Keys.askName] = name
        }
    }

    /** The item named by the ask, when one was kept with it. */
    val usageAskName: Flow<String?> = data.map { it[Keys.askName] }
    suspend fun setUsageAskDone() = context.meruStore.edit { it[Keys.askDone] = true }

    /** Step back from strong habits; Suggest better times (on by default, Screens04 board). */
    val stepBackOn: Flow<Boolean> = data.map { it[Keys.stepBack] ?: true }
    val betterTimesOn: Flow<Boolean> = data.map { it[Keys.betterTimes] ?: true }
    suspend fun setStepBackOn(value: Boolean) = context.meruStore.edit { it[Keys.stepBack] = value }
    suspend fun setBetterTimesOn(value: Boolean) = context.meruStore.edit { it[Keys.betterTimes] = value }

    /** Habit keys you said "Sounds good" for, as stored, whatever the level and the switch. */
    val steppedBackStored: Flow<Set<String>> = data.map { it[Keys.steppedBack] ?: emptySet() }

    /**
     * The habit keys Meru doesn't bloom for now: none on Keep me on track (it never steps
     * back, decision 5) or with Step back from strong habits off. The stored set stays,
     * so switching back brings the step-back back.
     */
    val steppedBack: Flow<Set<String>> = data.map {
        MeruCoach.activeSteppedBack(it[Keys.steppedBack] ?: emptySet(), MeruLevel.of(it[Keys.level]), it[Keys.stepBack] ?: true)
    }
    suspend fun setSteppedBack(value: Set<String>) = context.meruStore.edit { it[Keys.steppedBack] = value }

    private fun longs(raw: String?): Map<String, Long> {
        val o = runCatching { JSONObject(raw ?: "{}") }.getOrDefault(JSONObject())
        return o.keys().asSequence().associateWith { k -> o.optLong(k) }
    }

    /**
     * When each habit may be offered a change again: a week after showing, four after
     * Leave it. A change shown on today's card stays offered until it's answered or the
     * day ends ([MeruCoach.offerNotBefore]), so the open card keeps it.
     */
    val coachNotBefore: Flow<Map<String, Long>> = data.map { p ->
        MeruCoach.offerNotBefore(longs(p[Keys.notBefore]), longs(p[Keys.shownUntil]), MeruClock.now(context))
    }

    /** Shown on the morning card at [now]: not again for a week, but it stays on today's card until [dayEnd]. */
    suspend fun markCoachShown(key: String, now: Long, dayEnd: Long) = context.meruStore.edit { p ->
        val nb = runCatching { JSONObject(p[Keys.notBefore] ?: "{}") }.getOrDefault(JSONObject())
        val shown = runCatching { JSONObject(p[Keys.shownUntil] ?: "{}") }.getOrDefault(JSONObject())
        // Opening the card again the same day doesn't move the week on.
        if (shown.optLong(key) != dayEnd) {
            nb.put(key, maxOf(now + MeruCoach.OFFER_GAP_MS, nb.optLong(key)))
            shown.put(key, dayEnd)
        }
        p[Keys.notBefore] = nb.toString()
        p[Keys.shownUntil] = shown.toString()
    }

    /** Answered (yes or no): it leaves the card, and isn't offered again before [at]. */
    suspend fun answerCoach(key: String, at: Long) = context.meruStore.edit { p ->
        val nb = runCatching { JSONObject(p[Keys.notBefore] ?: "{}") }.getOrDefault(JSONObject())
        nb.put(key, maxOf(at, nb.optLong(key)))
        p[Keys.notBefore] = nb.toString()
        // Today's offer stays closed after it's answered: no third change comes in today.
        p[Keys.shownUntil] = JSONObject(MeruCoach.afterAnswer(longs(p[Keys.shownUntil]), key)).toString()
    }

    /** Move's Undo, kept on disk so it still works if Android restarted the app inside its 10 s. */
    suspend fun setPlanBefore(habitId: Long, value: JSONObject?) = context.meruStore.edit { p ->
        val o = runCatching { JSONObject(p[Keys.planBefore] ?: "{}") }.getOrDefault(JSONObject())
        if (value == null) o.remove(habitId.toString()) else o.put(habitId.toString(), value)
        p[Keys.planBefore] = o.toString()
    }

    suspend fun planBefore(habitId: Long): JSONObject? = data.map { p ->
        runCatching { JSONObject(p[Keys.planBefore] ?: "{}").optJSONObject(habitId.toString()) }.getOrNull()
    }.first()

    suspend fun setCoachNotBefore(key: String, at: Long) = context.meruStore.edit { p ->
        val o = runCatching { JSONObject(p[Keys.notBefore] ?: "{}") }.getOrDefault(JSONObject())
        o.put(key, maxOf(at, o.optLong(key)))
        p[Keys.notBefore] = o.toString()
    }

    val memory: Flow<MeruMemory> = data.map { MeruMemoryCodec.decode(it[Keys.memory]) }

    suspend fun memory(): MeruMemory = memory.first()

    suspend fun setMemory(value: MeruMemory) {
        context.meruStore.edit { it[Keys.memory] = MeruMemoryCodec.encode(value) }
    }

    /** Read, change and write the memory in one step, so two writers can't lose each other's change. */
    suspend fun updateMemory(change: (MeruMemory) -> MeruMemory): MeruMemory {
        var out = MeruMemory()
        context.meruStore.edit {
            out = change(MeruMemoryCodec.decode(it[Keys.memory]))
            it[Keys.memory] = MeruMemoryCodec.encode(out)
        }
        return out
    }
}

/** Meru's memory as JSON. Anything unreadable starts a fresh memory rather than failing. */
object MeruMemoryCodec {

    fun encode(m: MeruMemory): String = JSONObject().apply {
        put("day", m.day)
        m.lastBudgetedAt?.let { put("lastBudgetedAt", it) }
        m.lastBloomAt?.let { put("lastBloomAt", it) }
        m.lastReason?.let { put("lastReason", it.name) }
        put("lastKeys", JSONArray(m.lastKeys))
        put("bloomed", JSONArray(m.bloomed.toList()))
        put("lastCalled", JSONArray(m.lastCalled.toList()))
        put("paceAlerted", JSONArray(m.paceAlerted.toList()))
        put("later", JSONObject(m.later as Map<*, *>))
        put("laterCount", JSONObject(m.laterCount as Map<*, *>))
        put("notToday", JSONArray(m.notToday.toList()))
        put("tuckedUntil", m.tuckedUntil)
        put("morningDone", m.morningDone)
        put("eveningDone", m.eveningDone)
        put("lookBackDone", m.lookBackDone)
        put("timesUpShown", m.timesUpShown)
        put("bloomsToday", m.bloomsToday)
        put("allKeptDone", m.allKeptDone)
        put("beadSeenAt", m.beadSeenAt)
        put("waitingSince", m.waitingSince)
    }.toString()

    fun decode(json: String?): MeruMemory {
        if (json.isNullOrBlank()) return MeruMemory()
        return try {
            val o = JSONObject(json)
            fun strings(key: String): List<String> = o.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
            fun longs(key: String): Map<String, Long> = o.optJSONObject(key)?.let { m -> m.keys().asSequence().associateWith { m.getLong(it) } }.orEmpty()
            fun ints(key: String): Map<String, Int> = o.optJSONObject(key)?.let { m -> m.keys().asSequence().associateWith { m.getInt(it) } }.orEmpty()
            MeruMemory(
                day = o.optLong("day", 0L),
                lastBudgetedAt = if (o.has("lastBudgetedAt")) o.getLong("lastBudgetedAt") else null,
                lastBloomAt = if (o.has("lastBloomAt")) o.getLong("lastBloomAt") else null,
                lastReason = o.optString("lastReason").takeIf { it.isNotEmpty() }?.let { r -> BloomReason.entries.firstOrNull { it.name == r } },
                lastKeys = strings("lastKeys"),
                bloomed = strings("bloomed").toSet(),
                lastCalled = strings("lastCalled").toSet(),
                paceAlerted = strings("paceAlerted").toSet(),
                later = longs("later"),
                laterCount = ints("laterCount"),
                notToday = strings("notToday").toSet(),
                tuckedUntil = o.optLong("tuckedUntil", 0L),
                morningDone = o.optBoolean("morningDone", false),
                eveningDone = o.optBoolean("eveningDone", false),
                lookBackDone = o.optBoolean("lookBackDone", false),
                timesUpShown = o.optLong("timesUpShown", 0L),
                bloomsToday = o.optInt("bloomsToday", 0),
                allKeptDone = o.optBoolean("allKeptDone", false),
                beadSeenAt = o.optLong("beadSeenAt", 0L),
                waitingSince = o.optLong("waitingSince", 0L),
            )
        } catch (_: Exception) {
            MeruMemory()
        }
    }
}

enum class BeadEdge {
    RIGHT, LEFT;

    companion object {
        fun of(name: String?): BeadEdge = entries.firstOrNull { it.name == name } ?: RIGHT
    }
}
