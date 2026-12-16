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
 * What the day engine remembers for the widgets: the level and the morning,
 * evening and look-back moments it plans with, today's memory, and Move's Undo. The bead and the card that used these to show
 * themselves were removed on 17 Dec 2026; their keys are left on disk, unread.
 */
class MeruPrefs(private val context: Context) {

    private object Keys {
        val level = stringPreferencesKey("level")
        val morning = booleanPreferencesKey("morning_on")
        val evening = booleanPreferencesKey("evening_on")
        val lookBack = booleanPreferencesKey("look_back_on")
        val memory = stringPreferencesKey("memory")
        val planBefore = stringPreferencesKey("coach_plan_before")
    }

    private val data: Flow<Preferences> get() = context.meruStore.data

    val level: Flow<MeruLevel> = data.map { MeruLevel.of(it[Keys.level]) }
    val morningOn: Flow<Boolean> = data.map { it[Keys.morning] ?: true }
    val eveningOn: Flow<Boolean> = data.map { it[Keys.evening] ?: true }
    val lookBackOn: Flow<Boolean> = data.map { it[Keys.lookBack] ?: true }

    companion object {
        private const val FLAGS = "meru_flags"
        private const val FLAG_ON = "on"
        private const val FLAG_OPENS_ON_TASKS = "opens_on_tasks"

        internal fun flags(context: Context) = context.getSharedPreferences(FLAGS, Context.MODE_PRIVATE)

        /**
         * The bead and card were on before this update: they had taken over
         * reminders. Read once at start-up so reminders come back without a
         * burst of catch-ups, then cleared ([clearWasOn]).
         */
        fun wasOn(context: Context): Boolean = flags(context).getBoolean(FLAG_ON, false)
        fun clearWasOn(context: Context) = flags(context).edit().putBoolean(FLAG_ON, false).apply()

        /** The day card's first page, Habits (false) or Tasks, as last chosen in the old Settings. */
        fun opensOnTasksNow(context: Context): Boolean = flags(context).getBoolean(FLAG_OPENS_ON_TASKS, false)
    }

    private fun longs(raw: String?): Map<String, Long> {
        val o = runCatching { JSONObject(raw ?: "{}") }.getOrDefault(JSONObject())
        return o.keys().asSequence().associateWith { k -> o.optLong(k) }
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
