package com.chiraglabs.meru.ui.navigation

/**
 * The dock's tabs (Build plan §4): Today · Calendar · Habits · Tasks · Effort,
 * with Settings behind the gear. Today shipped with Phase 3, Calendar with
 * Phase 4.
 */
object AppTabs {
    val items: List<DockItem> = buildList {
        add(DockItem("today", "Today", MeruNavIcons.TodayOutlined, MeruNavIcons.TodayFilled))
        add(DockItem("calendar", "Calendar", MeruNavIcons.CalendarOutlined, MeruNavIcons.CalendarFilled))
        add(DockItem("habits", "Habits", MeruNavIcons.HabitsOutlined, MeruNavIcons.HabitsFilled))
        add(DockItem("tasks", "Tasks", MeruNavIcons.TasksOutlined, MeruNavIcons.TasksFilled))
        add(DockItem("effort", "Effort", MeruNavIcons.EffortOutlined, MeruNavIcons.EffortFilled))
    }

    val routes: List<String> = items.map { it.route }

    /**
     * The tab a route belongs to, so pushed screens keep their tab lit. A
     * habit's page belongs to the tab it was opened from ([from], the route
     * under it): Habits from the list, Effort from Effort.
     */
    fun tabFor(route: String?, from: String? = null): String? = when {
        route == null -> null
        route.startsWith("habitHistory/") -> from?.let { tabFor(it) } ?: "habits"
        route == "weeklyReview" -> "effort"
        route.startsWith("planDay/") -> "calendar"
        else -> route.takeIf { it in routes }
    }
}
