package com.chiraglabs.meru.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/** Pure parser tests for the persisted view-mode enums — no DataStore needed. */
class ViewModesTest {

    @Test
    fun habitSortMode_parsesKnownNames_andDefaultsOnGarbage() {
        assertEquals(HabitSortMode.STREAK, HabitSortMode.fromRaw("STREAK"))
        assertEquals(HabitSortMode.ATTENTION, HabitSortMode.fromRaw("ATTENTION"))
        assertEquals(HabitSortMode.NAME, HabitSortMode.fromRaw("A_TO_Z"))
        assertEquals("old default opens by time of day", HabitSortMode.DAY, HabitSortMode.fromRaw("NAME"))
        assertEquals("null falls back", HabitSortMode.DAY, HabitSortMode.fromRaw(null))
        assertEquals("unknown falls back", HabitSortMode.DAY, HabitSortMode.fromRaw("LEGACY_VALUE"))
        assertEquals("by moment is now by time of day", HabitSortMode.DAY, HabitSortMode.fromRaw("MOMENT"))
        HabitSortMode.entries.forEach { assertEquals(it, HabitSortMode.fromRaw(HabitSortMode.toRaw(it))) }
    }

    @Test
    fun taskSortMode_parsesKnownNames_andDefaultsToDueDate() {
        assertEquals(TaskSortMode.PRIORITY, TaskSortMode.fromRaw("PRIORITY"))
        assertEquals(TaskSortMode.DUE_DATE, TaskSortMode.fromRaw("DUE_DATE"))
        assertEquals(TaskSortMode.NAME, TaskSortMode.fromRaw("NAME"))
        assertEquals(TaskSortMode.DUE_DATE, TaskSortMode.fromRaw(null))
        assertEquals(TaskSortMode.DUE_DATE, TaskSortMode.fromRaw("BOARD"))
    }

    @Test
    fun taskGroupBy_migratesLegacyTaskViewModeValues() {
        assertEquals(TaskGroupBy.SECTIONS, TaskGroupBy.fromStored(null))
        assertEquals(TaskGroupBy.NONE, TaskGroupBy.fromStored("NONE"))
        assertEquals(TaskGroupBy.SECTIONS, TaskGroupBy.fromStored("SECTIONS"))
        assertEquals("old LIST choice migrates to SECTIONS", TaskGroupBy.SECTIONS, TaskGroupBy.fromStored("LIST"))
        assertEquals(TaskGroupBy.PRIORITY, TaskGroupBy.fromStored("PRIORITY"))
        assertEquals("BY_TAG migrates to TAGS", TaskGroupBy.TAGS, TaskGroupBy.fromStored("BY_TAG"))
        assertEquals(TaskGroupBy.TAGS, TaskGroupBy.fromStored("TAGS"))
        assertEquals(TaskGroupBy.SECTIONS, TaskGroupBy.fromStored("GARBAGE"))
    }

    @Test
    fun taskPinPlacement_parsesKnownNames_andDefaultsToTopOfScreen() {
        assertEquals(TaskPinPlacement.TOP_OF_SCREEN, TaskPinPlacement.fromRaw("TOP_OF_SCREEN"))
        assertEquals(TaskPinPlacement.INSIDE_GROUPS, TaskPinPlacement.fromRaw("INSIDE_GROUPS"))
        assertEquals(TaskPinPlacement.TOP_OF_SCREEN, TaskPinPlacement.fromRaw(null))
        assertEquals(TaskPinPlacement.TOP_OF_SCREEN, TaskPinPlacement.fromRaw("UNKNOWN"))
    }

    @Test
    fun landingTab_routesRoundTrip_andDefaultsToToday() {
        assertEquals(LandingTab.HABITS, LandingTab.fromRaw("habits"))
        assertEquals(LandingTab.TASKS, LandingTab.fromRaw("tasks"))
        assertEquals(LandingTab.EFFORT, LandingTab.fromRaw("effort"))
        assertEquals(LandingTab.TODAY, LandingTab.fromRaw("today"))
        assertEquals(LandingTab.TODAY, LandingTab.fromRaw(null))
        // Settings left the dock; anything unknown opens on Today.
        assertEquals(LandingTab.TODAY, LandingTab.fromRaw("settings"))

        // Route strings must stay valid nav-graph destinations.
        assertEquals(
            listOf("today", "calendar", "habits", "tasks", "effort"),
            LandingTab.entries.map { it.route },
        )
    }

    @Test
    fun darkScheduleDefaults_matchDocumentedTimes() {
        assertEquals(19 * 60, SettingsStore.DEFAULT_DARK_SCHEDULE_ON)
        assertEquals(7 * 60, SettingsStore.DEFAULT_DARK_SCHEDULE_OFF)
    }
}
