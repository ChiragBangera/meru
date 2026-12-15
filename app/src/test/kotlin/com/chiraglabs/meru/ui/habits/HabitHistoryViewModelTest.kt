package com.chiraglabs.meru.ui.habits

import com.chiraglabs.meru.data.CountBehavior
import com.chiraglabs.meru.data.CountEventEntity
import com.chiraglabs.meru.data.CountEventSource
import com.chiraglabs.meru.data.FakeCountEventDao
import com.chiraglabs.meru.data.FakeEffortSessionDao
import com.chiraglabs.meru.data.FakeHabitDao
import com.chiraglabs.meru.data.FakeTagDao
import com.chiraglabs.meru.data.FakeTaskCompletionDao
import com.chiraglabs.meru.data.FakeTaskDao
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.data.Repository
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.data.TrackingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HabitHistoryViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    private lateinit var fakeHabitDao: FakeHabitDao
    private lateinit var fakeEffortDao: FakeEffortSessionDao
    private lateinit var fakeCountDao: FakeCountEventDao
    private lateinit var fakeTagDao: FakeTagDao
    private lateinit var fakeTaskDao: FakeTaskDao
    private lateinit var fakeCompletionDao: FakeTaskCompletionDao
    private lateinit var repository: Repository

    private val today = Schedule.startOfDayMillis(System.currentTimeMillis())
    private val oneDayMs = 86_400_000L

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fakeHabitDao = FakeHabitDao()
        fakeEffortDao = FakeEffortSessionDao()
        fakeCountDao = FakeCountEventDao()
        fakeTagDao = FakeTagDao()
        fakeTaskDao = FakeTaskDao()
        fakeCompletionDao = FakeTaskCompletionDao()

        repository = Repository(
            taskDao = fakeTaskDao,
            habitDao = fakeHabitDao,
            effortSessionDao = fakeEffortDao,
            tagDao = fakeTagDao,
            countEventDao = fakeCountDao,
            completionDao = fakeCompletionDao,
            runInTransaction = { it() },
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun counterHabit_lifetimeCountSumsItsEvents() = runTest {
        val habit = HabitEntity(
            id = 101L,
            title = "Push ups",
            icon = "pushups",
            trackingMode = TrackingMode.COUNT.ordinal,
            countBehavior = CountBehavior.TARGETED.ordinal,
            target = 50.0,
            unit = "pushups",
        )
        fakeHabitDao.upsert(habit)

        // Log events across the past 3 days
        fakeCountDao.insert(
            CountEventEntity(
                habitId = 101L,
                day = today,
                amount = 50.0,
                source = CountEventSource.MANUAL.ordinal,
            )
        )
        fakeCountDao.insert(
            CountEventEntity(
                habitId = 101L,
                day = today - oneDayMs,
                amount = 30.0,
                source = CountEventSource.MANUAL.ordinal,
            )
        )
        fakeCountDao.insert(
            CountEventEntity(
                habitId = 101L,
                day = today - 2 * oneDayMs,
                amount = 50.0,
                source = CountEventSource.MANUAL.ordinal,
            )
        )

        val vm = HabitHistoryViewModel(habitId = 101L, repository = repository, computationDispatcher = testDispatcher)
        val state = vm.state.first { !it.isLoading }

        assertEquals(130.0, state.lifetimeCount, 0.01)
    }

    @Test
    fun counterHabit_fallbackToCompletions_whenNoCountEvents() = runTest {
        val habit = HabitEntity(
            id = 202L,
            title = "Water intake",
            icon = "water",
            trackingMode = TrackingMode.COUNT.ordinal,
            countBehavior = CountBehavior.TARGETED.ordinal,
            target = 8.0,
            unit = "glasses",
        )
        fakeHabitDao.upsert(habit)

        // Historical completion without count event (pre-migration scenario)
        fakeHabitDao.upsertCompletion(
            com.chiraglabs.meru.data.CompletionEntity(
                habitId = 202L,
                day = today,
                value = 8.0,
            )
        )

        val vm = HabitHistoryViewModel(habitId = 202L, repository = repository, computationDispatcher = testDispatcher)
        val state = vm.state.first { !it.isLoading }

        assertEquals(8.0, state.lifetimeCount, 0.01)
    }

    @Test
    fun counterHabit_addCountEvent_updatesLifetime() = runTest {
        val habit = HabitEntity(
            id = 303L,
            title = "Squats",
            icon = "squats",
            trackingMode = TrackingMode.COUNT.ordinal,
            countBehavior = CountBehavior.TARGETED.ordinal,
            target = 30.0,
            unit = "reps",
        )
        fakeHabitDao.upsert(habit)

        val vm = HabitHistoryViewModel(habitId = 303L, repository = repository, computationDispatcher = testDispatcher)
        val initialState = vm.state.first { !it.isLoading }
        assertEquals(0.0, initialState.lifetimeCount, 0.01)

        // Add 15 reps
        vm.addCountEvent(15.0, note = "Morning set")

        val updatedState = vm.state.first { it.lifetimeCount == 15.0 }
        assertEquals(15.0, updatedState.lifetimeCount, 0.01)

        // Add another 15 reps to reach 30
        vm.addCountEvent(15.0, note = "Evening set")
        val finalState = vm.state.first { it.lifetimeCount == 30.0 }
        assertEquals(30.0, finalState.lifetimeCount, 0.01)
    }

    @Test
    fun checkOffHabit_withSubtasks_populatesRoutineAnalytics() = runTest {
        val steps = listOf(
            com.chiraglabs.meru.data.HabitStep(title = "Floss", done = true),
            com.chiraglabs.meru.data.HabitStep(title = "Brush teeth", done = false),
        )
        val habit = HabitEntity(
            id = 505L,
            title = "Evening Routine",
            icon = "moon",
            trackingMode = TrackingMode.DONE.ordinal,
            stepsJson = com.chiraglabs.meru.data.encodeSteps(steps),
        )
        fakeHabitDao.upsert(habit)

        val vm = HabitHistoryViewModel(habitId = 505L, repository = repository, computationDispatcher = testDispatcher)
        val state = vm.state.first { !it.isLoading && it.totalStepsCount > 0 }

        assertEquals(2, state.totalStepsCount)
        assertEquals(1, state.doneStepsCount)
        assertNotNull(state.routineAnalytics)
        assertEquals(2, state.routineAnalytics!!.subtaskMetrics.size)
    }

    @Test
    fun accumulatingHabit_lifetimeCountSumsItsEvents() = runTest {
        val habit = HabitEntity(
            id = 606L,
            title = "Pages Read",
            icon = "book",
            trackingMode = TrackingMode.COUNT.ordinal,
            countBehavior = CountBehavior.ACCUMULATING.ordinal,
            unit = "pages",
        )
        fakeHabitDao.upsert(habit)
        fakeCountDao.insert(CountEventEntity(habitId = 606L, day = today - oneDayMs, amount = 12.0, source = CountEventSource.MANUAL.ordinal))
        fakeCountDao.insert(CountEventEntity(habitId = 606L, day = today, amount = 20.0, source = CountEventSource.MANUAL.ordinal))

        val vm = HabitHistoryViewModel(habitId = 606L, repository = repository, computationDispatcher = testDispatcher)
        val state = vm.state.first { !it.isLoading }

        assertEquals(32.0, state.lifetimeCount, 0.01)
    }
}

