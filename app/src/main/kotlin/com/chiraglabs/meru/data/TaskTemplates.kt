package com.chiraglabs.meru.data

/**
 * Optional starting points offered in the New Task sheet ("Start from").
 *
 * Rule for [items]: only things a person would tick exactly as written.
 * Placeholder prose ("Top recommended film", "Fresh vegetables & fruits")
 * is worse than nothing — every line becomes something to delete before the
 * list is usable. Films and books start empty with the checklist switched
 * on; Shopping starts with the board's five staples.
 */
data class TaskTemplate(
    val id: String,
    /** Title given to the task; arrives selected so typing replaces it. */
    val title: String,
    /** Short label for the chip row. */
    val chipLabel: String,
    val iconName: String,
    val subtitle: String,
    val priority: Int = 1,
    val notes: String = "",
    val items: List<String> = emptyList(),
)

object TaskTemplates {

    val all: List<TaskTemplate> = listOf(
        TaskTemplate(
            id = "shopping",
            title = "Shopping list",
            chipLabel = "Shopping",
            iconName = "shopping",
            subtitle = "Groceries & household essentials",
            items = listOf("Milk", "Eggs", "Bread", "Spinach", "Coffee beans"),
        ),
        TaskTemplate(
            id = "packing",
            title = "Packing list",
            chipLabel = "Packing",
            iconName = "packing",
            subtitle = "Travel & trip checklist",
            items = listOf(
                "Passport & ID",
                "Wallet",
                "Phone charger",
                "Clothes",
                "Toiletries",
                "Medicines",
                "Tickets",
            ),
        ),
        TaskTemplate(
            id = "chores",
            title = "Weekend reset",
            chipLabel = "Weekend reset",
            iconName = "chores",
            subtitle = "Home cleaning & organizing",
            items = listOf(
                "Laundry",
                "Dishes",
                "Vacuum",
                "Take out trash",
                "Water plants",
            ),
        ),
        TaskTemplate(
            id = "work",
            title = "Meeting prep",
            chipLabel = "Meeting prep",
            iconName = "work",
            subtitle = "Agenda & follow-ups",
            items = listOf(
                "Write agenda",
                "Send invite",
                "Share notes",
                "Follow up on actions",
            ),
        ),
        TaskTemplate(
            id = "movies",
            title = "Watchlist",
            chipLabel = "Watchlist",
            iconName = "movies",
            subtitle = "Films, shows & documentaries",
            priority = 0,
        ),
        TaskTemplate(
            id = "reading",
            title = "Reading list",
            chipLabel = "Reading",
            iconName = "reading",
            subtitle = "Books & articles",
            priority = 0,
        ),
    )
}
