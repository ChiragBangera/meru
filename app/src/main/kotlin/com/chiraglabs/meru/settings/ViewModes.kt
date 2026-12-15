package com.chiraglabs.meru.settings

/**
 * List/view preferences shared between the DataStore layer and the UI.
 * Living here (not inside ViewModel files) lets [SettingsStore] expose typed
 * flows, making persisted-string parsing a one-place concern.
 *
 * Each enum owns its persisted-name contract and a total `fromRaw` parser so
 * unknown/corrupt values degrade to the documented default instead of throwing.
 */

enum class HabitSortMode(val label: String, val sub: String) {
    MOMENT("By moment", "Grouped by what each habit hangs on, in the order of your day"),
    ATTENTION("Needs attention first", "Lowest strength first, so a slipping habit is never buried"),
    STREAK("Longest streak", "Current streak, highest first"),
    NAME("Name", "A to Z"),
    ;

    companion object {
        /**
         * Stored as `A_TO_Z` for Name: before the redesign "NAME" was the
         * default, so an old "NAME" opens on the new default, By moment.
         */
        fun fromRaw(raw: String?): HabitSortMode = when (raw) {
            "A_TO_Z" -> NAME
            "NAME" -> MOMENT
            else -> entries.firstOrNull { it.name == raw } ?: MOMENT
        }

        fun toRaw(mode: HabitSortMode): String = if (mode == NAME) "A_TO_Z" else mode.name
    }
}

enum class TaskSortMode(val label: String) {
    PRIORITY("Priority (High to Low)"),
    DUE_DATE("Due Date (Earliest)"),
    NAME("Alphabetical (A–Z)"),
    ;

    companion object {
        fun fromRaw(raw: String?): TaskSortMode =
            entries.firstOrNull { it.name == raw } ?: DUE_DATE
    }
}

/** The SINGLE active group-by for the task list — mutually exclusive by definition. */
enum class TaskGroupBy(val label: String) {
    NONE("None"),
    SECTIONS("Sections"),
    PRIORITY("Priority"),
    TAGS("Tags"),
    ;

    companion object {
        /**
         * Parses the historical "task_view_mode" key. Legacy values migrate
         * in place: BY_TAG/TAGS → TAGS, anything else (incl. old LIST choice
         * and null) falls back to SECTIONS.
         */
        fun fromStored(raw: String?): TaskGroupBy = when (raw) {
            "NONE" -> NONE
            "PRIORITY" -> PRIORITY
            "BY_TAG", "TAGS" -> TAGS
            else -> SECTIONS
        }
    }
}

/** Where pinned tasks are anchored when groups are active. */
/** How the Tasks tab lays out the same tasks (View and filter › VIEW). */
enum class TaskLayout { LIST, BOARD, MATRIX }

/** What the Board's columns are. */
enum class TaskBoardMode(val label: String) { STAGES("Your stages"), DATE("By date"), PRIORITY("By priority") }

enum class TaskPinPlacement(val label: String) {
    TOP_OF_SCREEN("Top of Screen"),
    INSIDE_GROUPS("Inside Groups"),
    ;

    companion object {
        fun fromRaw(raw: String?): TaskPinPlacement =
            entries.firstOrNull { it.name == raw } ?: TOP_OF_SCREEN
    }
}

/** Which workspace opens on a cold launch. Route strings match nav graph routes. */
enum class LandingTab(val route: String, val label: String) {
    TODAY("today", "Today"),
    CALENDAR("calendar", "Calendar"),
    HABITS("habits", "Habits"),
    TASKS("tasks", "Tasks"),
    EFFORT("effort", "Effort"),
    ;

    companion object {
        fun fromRaw(raw: String?): LandingTab =
            // Today is home since Phase 3; a tab someone picked themselves stays theirs.
            entries.firstOrNull { it.route == raw } ?: TODAY
    }
}
