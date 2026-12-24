package com.chiraglabs.meru.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** A habit done after midnight goes on the day whose planned time is nearer, until the new day starts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LastNightTest {
    private val zone = ZoneId.systemDefault()
    private val date = LocalDate.of(2026, 12, 16) // a Wednesday
    private fun at(h: Int, m: Int = 0, day: LocalDate = date) = day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
    private val today = at(0)
    private val yesterday = at(0, day = date.minusDays(1))
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db)
    }
    @After fun tearDown() = db.close()

    private fun habit(
        title: String, planned: Int?, mode: TrackingMode = TrackingMode.DONE, target: Double = 1.0, after: Long? = null,
        weekdays: String? = null, made: LocalDate = date.minusDays(9), steps: List<String> = emptyList(), total: Boolean = false,
    ): HabitEntity = runBlocking {
        val h = HabitEntity(
            title = title, trackingMode = mode.ordinal, target = target, planMinute = planned, afterHabitId = after,
            planKind = (if (after != null) PlanKind.AFTER_HABIT else if (planned != null) PlanKind.CLOCK else PlanKind.ANYTIME).ordinal,
            frequencyMode = (if (weekdays != null) FrequencyMode.WEEKDAYS else FrequencyMode.DAILY).ordinal, weekdays = weekdays ?: "1,2,3,4,5,6,7",
            stepsJson = encodeSteps(steps.map { HabitStep(it) }), createdAt = at(9, day = made),
            countBehavior = (if (total) CountBehavior.ACCUMULATING else CountBehavior.TARGETED).ordinal,
        )
        db.habitDao().getById(db.habitDao().insertNew(h))!!
    }
    private fun dayOf(h: HabitEntity, now: Long) = runBlocking { repo.logDay(h, now).day }

    @Test fun theNearerPlannedTimeDecides() {
        val dinner = habit("Dinner", 20 * 60)
        assertEquals(yesterday, dayOf(dinner, at(1)))
        assertEquals("a workout before dawn", today, dayOf(habit("Workout", 6 * 60), at(3, 30)))
        assertEquals("no planned time", today, dayOf(habit("Water", null), at(1)))
        assertEquals("planned after midnight", today, dayOf(habit("Night feed", 60), at(1, 10)))
        assertEquals("it follows dinner", yesterday, dayOf(habit("Dishes", null, after = dinner.id), at(1)))
    }

    @Test fun onceTheDayHasStartedItIsToday() {
        val read = habit("Read", 21 * 60)
        assertEquals(yesterday, dayOf(read, at(6, 14)))
        assertEquals(today, dayOf(read, at(6, 15)))
        assertEquals("reading over breakfast", today, dayOf(read, at(8)))
        habit("Run", 5 * 60)
        assertEquals("the run at 5 starts the day", today, dayOf(read, at(5)))
        assertEquals(yesterday, dayOf(read, at(4, 59)))
    }

    @Test fun yesterdayHasToHaveAskedForIt() {
        assertEquals("only planned from Wednesday", today, dayOf(habit("Class", 20 * 60, weekdays = "3,4"), at(1)))
        assertEquals("added today", today, dayOf(habit("New", 20 * 60, made = date), at(1)))
        val rested = habit("Stretch", 20 * 60)
        runBlocking { db.planDao().insertRestDays(listOf(RestDayEntity(day = yesterday, habitId = rested.id))) }
        assertEquals("a rest day", today, dayOf(rested, at(1)))
    }

    @Test fun movedForOneDayTheNewTimeCounts() {
        val h = habit("Read", 8 * 60)
        assertEquals(today, dayOf(h, at(0, 30)))
        runBlocking { db.planDao().putPlanOverride(PlanOverrideEntity(habitId = h.id, day = yesterday, minute = 23 * 60, durationMinutes = 20)) }
        assertEquals(yesterday, dayOf(h, at(0, 30)))
    }

    @Test fun whatWasDoneBeforeMidnightLeavesRoomForToday() = runBlocking {
        val dinner = habit("Dinner", 20 * 60)
        repo.completeCheckIn(dinner, yesterday, at(20, day = date.minusDays(1)))
        assertEquals(today, dayOf(dinner, at(1)))
        val read = habit("Read", 21 * 60, TrackingMode.MINUTES, 20.0)
        repo.addEffort(read, yesterday, 10.0, at = at(22, day = date.minusDays(1)))
        assertEquals("half of it is still open", yesterday, dayOf(read, at(1)))
    }

    @Test fun doneAgainTheSameNightIsARepeat() = runBlocking {
        val dinner = habit("Dinner", 20 * 60)
        assertFalse(repo.logDay(dinner, at(1)).already)
        repo.completeCheckIn(dinner, yesterday, at(1))
        val again = repo.logDay(dinner, at(1, 5))
        assertEquals(yesterday, again.day)
        assertTrue(again.already && again.lastNight)
    }

    @Test fun whatTodayAlreadyHoldsStaysTodays() = runBlocking {
        val dinner = habit("Dinner", 20 * 60)
        repo.completeCheckIn(dinner, today, at(0, 40))
        assertEquals(today, dayOf(dinner, at(1)))
        val pages = habit("Pages", 21 * 60, TrackingMode.COUNT, total = true)
        assertEquals(yesterday, dayOf(pages, at(1)))
        repo.addCountEvent(pages.id, 4.0, day = today, at = at(0, 40))
        assertEquals(today, dayOf(pages, at(1)))
        assertEquals(4.0, repo.logDay(pages, at(1)).amount, 0.0)
    }

    @Test fun aRoutineTickedAfterMidnightFinishesYesterdays() = runBlocking {
        val h = habit("Wind down", 22 * 60, steps = listOf("Lights", "Tea"))
        repo.completeStep(h, 0, yesterday)
        val on = repo.tapStep(h, 1, at(0, 30))
        assertEquals(yesterday, on.day)
        assertEquals(1.0, db.habitDao().completionForDay(h.id, yesterday)!!.value, 0.0)
        assertTrue("a step ticked before midnight is not unticked by a tap after it", repo.tapStep(h, 0, at(0, 31)).already)
        assertEquals(1.0, db.habitDao().completionForDay(h.id, yesterday)!!.value, 0.0)
        assertTrue(repo.tap(h, at(0, 32)).already)
        assertEquals(null, db.habitDao().completionForDay(h.id, today))
    }

    @Test fun aTapTogglesTodayAndOnlyFinishesLastNight() = runBlocking {
        val walk = habit("Walk", null)
        repo.tap(walk, at(1)); assertEquals(1.0, db.habitDao().completionForDay(walk.id, today)!!.value, 0.0)
        repo.tap(walk, at(1)); assertEquals(null, db.habitDao().completionForDay(walk.id, today))
        val dinner = habit("Dinner", 20 * 60)
        assertFalse(repo.tap(dinner, at(1)).already)
        assertTrue(repo.tap(dinner, at(1)).already)
        assertEquals(1.0, db.habitDao().completionForDay(dinner.id, yesterday)!!.value, 0.0)
        assertEquals(null, db.habitDao().completionForDay(dinner.id, today))
    }

    @Test fun theRealTimeIsKeptAndItIsNotAnEntryFromLater() = runBlocking {
        val now = System.currentTimeMillis()
        val day = Schedule.startOfDayMillis(now)
        val before = Schedule.startOfDayMillis(day - 1)
        val dinner = habit("Dinner", 20 * 60, made = LocalDate.now().minusDays(9))
        repo.completeCheckIn(dinner, before, day + 60_000L)
        val s = repo.effortSessions.first().single()
        assertEquals(day + 60_000L, s.startedAt)
        assertFalse(s.loggedLater)
        assertFalse(repo.completions.first().single().loggedLater)
        assertTrue(Schedule.timeKnown(s.startedAt, s.day))
        assertFalse("logged the next morning", Schedule.timeKnown(day + 9 * 3_600_000L, before))
        repo.retimeCheck(s.id, day + 30_000L, now)
        assertEquals(day + 30_000L, repo.effortSessions.first().single().startedAt)
    }

    // ---------------------------------------------------------------- what the review found

    @Test fun aStepNeverLowersANightThatWasMarkedWhole() = runBlocking {
        val h = habit("Wind down", 22 * 60, steps = listOf("Lights", "Tea", "Teeth"))
        repo.completeCheckIn(h, yesterday, at(0, 30))
        assertTrue(repo.tapStep(h, 1, at(0, 35)).already)
        repo.completeStep(h, 1, yesterday)
        assertEquals(1.0, db.habitDao().completionForDay(h.id, yesterday)!!.value, 0.0)
    }

    @Test fun aStepYesterdayDidNotAskForIsTodays() = runBlocking {
        val sunday = LocalDate.of(2026, 12, 13)
        val h = habit("Evening", 22 * 60)
        db.habitDao().upsert(h.copy(stepsJson = encodeSteps(listOf(HabitStep("Lights"), HabitStep("Pack bag", weekdaysOnly = true)))))
        val fresh = db.habitDao().getById(h.id)!!
        val monday = at(0, 30, sunday.plusDays(1))
        assertEquals(at(0, day = sunday.plusDays(1)), repo.tapStep(fresh, 1, monday).day)
        assertEquals(at(0, day = sunday), dayOf(habit("Read", 22 * 60), monday))
    }

    @Test fun onlyAskedForYesterdayItIsYesterdays() {
        assertEquals("Tuesdays only", yesterday, dayOf(habit("Gym", 10 * 60, weekdays = "2"), at(1)))
        val h = habit("Class", 10 * 60)
        runBlocking { db.planDao().insertRestDays(listOf(RestDayEntity(day = today, habitId = h.id))) }
        assertEquals("today is a rest day", yesterday, dayOf(h, at(1)))
    }

    @Test fun aTimerThatRanPastMidnightWasFinishedAfterIt() = runBlocking {
        val h = habit("Meditate", 22 * 60)
        repo.completeTimerSession(h.id, h.title, h.icon, yesterday, at(23, 50, date.minusDays(1)), at(0, 20))
        assertTrue(repo.logDay(h, at(0, 21)).already)
    }

    @Test fun whatWasSavedAfterMidnightIsARepeatWhateverItsTime() = runBlocking {
        val h = habit("Read", 21 * 60 + 30)
        db.habitDao().insertCompletion(CompletionEntity(habitId = h.id, day = yesterday, createdAt = at(0, 40)))
        val on = repo.logDay(h, at(0, 45))
        assertTrue(on.already && on.day == yesterday)
    }

    @Test fun filledInForYesterdayTheTimeStaysUnknown() = runBlocking {
        val now = System.currentTimeMillis()
        val before = Schedule.dayBefore(Schedule.startOfDayMillis(now))
        val lunch = habit("Lunch", 13 * 60, made = LocalDate.now().minusDays(9)); val read = habit("Read", 13 * 60, TrackingMode.MINUTES, 20.0, made = LocalDate.now().minusDays(9))
        repo.backfillDay(before, false, mapOf(lunch.id to 1.0, read.id to 20.0))
        assertTrue(repo.effortSessions.first().size == 2 && repo.effortSessions.first().all { it.loggedLater })
    }

    @Test fun fourInTheMorningIsNotOnPlanForHalfPastEleven() {
        val h = habit("Wind down", 23 * 60 + 30)
        fun onPlan(now: Long) = runBlocking {
            val book = repo.planBook.first()
            val s = EffortSessionEntity(habitId = h.id, habitTitle = h.title, habitIcon = h.icon, day = yesterday, startedAt = now, endedAt = now, minutes = 0.0, source = EffortSource.CHECKIN.ordinal)
            PlanScore.score(h, book, listOf(CompletionEntity(habitId = h.id, day = yesterday)), listOf(s), today).days.first { it.day == yesterday }.onPlan
        }
        assertTrue(onPlan(at(0, 5)))
        assertFalse(onPlan(at(4)))
    }

    @Test fun aHabitCanNotFollowOneThatFollowsIt() {
        val a = habit("Meditate", 7 * 60); val b = habit("Journal", null, after = a.id); val c = habit("Stretch", null, after = b.id); val d = habit("Walk", 8 * 60)
        val others = listOf(b, c, d)
        assertEquals(listOf(d), others.filter { com.chiraglabs.meru.ui.habits.canFollow(it, a.id, others) })
    }

    @Test fun aTimeInTheDayLogStaysWithItsNight() {
        val night = date; val evening = date.minusDays(1); val now = at(12)
        fun moved(from: Long, minutes: Int, kept: Long? = yesterday) = com.chiraglabs.meru.ui.today.retimed(from, kept, minutes, now, zone)
        assertEquals(at(21, 0, evening), moved(at(0, 40), 21 * 60))
        assertEquals("and back again", at(0, 40, night), moved(at(21, 0, evening), 40))
        assertEquals(at(1, 30, night), moved(at(0, 40), 90))
        assertEquals("a morning stays that morning", at(0, 40, evening), moved(at(7, 0, evening), 40))
        assertEquals("tonight isn't over yet", at(0, 40, night), moved(at(11, 0, night), 40, today))
        assertEquals("only logged: its own date", at(21, 0, evening), moved(at(0, 40, evening), 21 * 60, null))
    }
}
