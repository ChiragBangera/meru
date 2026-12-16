package com.chiraglabs.meru.meru

/** The sample Tuesday from the Rules board, and helpers to run a day through the engine. */
object MeruFixtures {

    /** A local midnight; any non-zero day works, the engine counts minutes from it. */
    const val TODAY = 1_791_331_200_000L
    const val MIN = 60_000L

    fun at(minute: Int) = TODAY + minute * MIN
    fun hm(h: Int, m: Int = 0) = h * 60 + m

    val meditate = MeruItem(
        key = "h:1", title = "Meditate", kind = MeruKind.TIME, nudgeAt = hm(6, 40), windowStart = hm(6, 30), windowEnd = hm(7, 10),
        anchor = "after coffee", target = 20.0, hue = 0xFF716CBB.toInt(),
    )
    val journal = MeruItem(
        key = "h:2", title = "Journal", kind = MeruKind.CHECK, nudgeAt = hm(7, 20), windowStart = hm(7, 10), windowEnd = hm(7, 50),
        anchor = "after meditating", after = "h:1", hue = 0xFF9E5B99.toInt(),
        steps = listOf(MeruStep("Today’s top priority", false), MeruStep("Three lines", false), MeruStep("Gratitude", false)),
    )
    val stretch = MeruItem(
        key = "h:3", title = "Stretch", kind = MeruKind.TIME, nudgeAt = hm(8), windowStart = hm(8), windowEnd = hm(8, 40),
        target = 10.0, hue = 0xFF398B50.toInt(),
    )
    val deepWork = MeruItem(
        key = "h:4", title = "Deep work", kind = MeruKind.TIME, nudgeAt = hm(9, 30), windowStart = hm(9, 30), windowEnd = hm(10, 10),
        target = 90.0, hue = 0xFF1E7FB6.toInt(),
    )
    val waterDoses = listOf(hm(8), hm(9, 43), hm(11, 26), hm(13, 9), hm(14, 51), hm(16, 34), hm(18, 17), hm(20)).map { it to 1.0 }
    val water = MeruItem(
        key = "h:5", title = "Water", kind = MeruKind.COUNT, target = 8.0, pace = waterDoses, hue = 0xFF008C8D.toInt(),
    )
    val read = MeruItem(
        key = "h:6", title = "Read", kind = MeruKind.TIME, nudgeAt = hm(13, 30), windowStart = hm(13, 20), windowEnd = hm(14),
        anchor = "after lunch", target = 20.0, hue = 0xFF9C6E00.toInt(),
    )
    val rent = MeruItem(key = "t:1", title = "Pay rent", kind = MeruKind.TASK, nudgeAt = hm(18), note = "Monthly on the 6th")
    val mom = MeruItem(key = "t:2", title = "Call mom", kind = MeruKind.TASK, nudgeAt = hm(19, 30))
    val sunset = MeruItem(
        key = "h:7", title = "Digital sunset", kind = MeruKind.CHECK, nudgeAt = hm(22, 10), windowStart = hm(22), windowEnd = hm(22, 40),
        anchor = "before bedtime", hue = 0xFF7E766C.toInt(),
    )

    val tuesday = listOf(meditate, journal, stretch, deepWork, water, read, rent, mom, sunset)
    val receipts = OverdueTask("t:9", "Submit expense receipts", "Fri")
    val lastNightSunset = CheckIn("h:7", "Digital sunset")

    fun inputs(
        minute: Int,
        items: List<MeruItem> = tuesday,
        level: MeruLevel = MeruLevel.BALANCED,
        overdue: List<OverdueTask> = emptyList(),
        checkIns: List<CheckIn> = emptyList(),
        isSunday: Boolean = false,
        timesUp: TimesUp? = null,
        runningKey: String? = null,
        lookBack: LookBack? = null,
        is24: Boolean = true,
        quietOn: Boolean = true,
        kept: KeptMoment? = null,
        now: Long = at(minute),
    ) = MeruInputs(
        now = now,
        today = TODAY,
        nowMinute = minute,
        is24 = is24,
        level = level,
        items = items,
        overdue = overdue,
        checkIns = checkIns,
        wakeMinute = hm(6, 15),
        bedMinute = hm(22, 30),
        quietOn = quietOn,
        eveningMinute = hm(21, 50),
        isSunday = isSunday,
        runningKey = runningKey,
        timesUp = timesUp,
        lookBack = lookBack,
        nightWords = "Wednesday · 8 planned",
        tomorrowWords = "Wednesday starts with Meditate after coffee, 6:30",
        freeSlotMinute = hm(18, 30),
        strength = mapOf("h:1" to 87),
        kept = kept,
    )

    /** A memory carried over from yesterday: an ordinary day, not Meru just turned on. */
    val yesterday = MeruMemory(day = TODAY - 24 * 60 * MIN)

    data class DayState(
        val items: List<MeruItem> = tuesday,
        val overdue: List<OverdueTask> = listOf(receipts),
        val checkIns: List<CheckIn> = listOf(lastNightSunset),
        val kept: KeptMoment? = null,
    ) {
        fun toInputs(minute: Int, level: MeruLevel) =
            inputs(minute, items, level, overdue, checkIns, kept = kept)

        /** Kept in the app at [minute]. */
        fun keptAt(key: String, minute: Int) = keep(key).copy(kept = KeptMoment(key, at(minute)))

        fun keep(key: String, amount: Double? = null) = copy(
            items = items.map {
                if (it.key == key) it.copy(done = true, amount = amount ?: it.target, steps = it.steps.map { s -> s.copy(done = true) }) else it
            },
        )

        fun add(key: String, n: Double) = copy(
            items = items.map {
                if (it.key == key) it.copy(amount = it.amount + n, done = it.amount + n >= it.target) else it
            },
        )
    }
}
