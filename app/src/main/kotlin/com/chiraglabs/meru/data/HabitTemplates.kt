package com.chiraglabs.meru.data

/**
 * Curated template library for new habits across 6 key life areas.
 * Designed with clean defaults, thoughtful icons, and optimal tracking modes.
 */
data class HabitTemplate(
    val category: String,
    val title: String,
    val icon: String,
    val trackingMode: TrackingMode,
    val target: Double,
    val unit: String = "",
    val frequencyMode: FrequencyMode = FrequencyMode.DAILY,
    val weekdays: String = "1,2,3,4,5",
    val timesPerWeek: Int = 3,
    val intervalDays: Int = 2,
    val colorKey: String = "auto",
    val steps: List<String> = emptyList(),
)

object HabitTemplates {

    val all: List<HabitTemplate> = listOf(
        // Mind
        HabitTemplate(
            category = "Mind",
            title = "Morning Meditation",
            icon = "meditation",
            trackingMode = TrackingMode.MINUTES,
            target = 20.0,
            unit = "min",
            colorKey = "ocean",
        ),
        HabitTemplate(
            category = "Mind",
            title = "Morning Journal",
            icon = "journaling",
            trackingMode = TrackingMode.DONE,
            target = 1.0,
            colorKey = "lavender",
            steps = listOf("Write 3 things I'm grateful for", "Set top daily priority", "Clear mental clutter"),
        ),
        HabitTemplate(
            category = "Mind",
            title = "Digital Sunset",
            icon = "sleep",
            trackingMode = TrackingMode.DONE,
            target = 1.0,
            colorKey = "indigo",
        ),

        // Body & Fitness
        HabitTemplate(
            category = "Body",
            title = "Drink Water",
            icon = "hydration",
            trackingMode = TrackingMode.COUNT,
            target = 8.0,
            unit = "glasses",
            colorKey = "blue",
        ),
        HabitTemplate(
            category = "Body",
            title = "Daily Workout",
            icon = "strength",
            trackingMode = TrackingMode.MINUTES,
            target = 30.0,
            unit = "min",
            frequencyMode = FrequencyMode.WEEKDAYS,
            colorKey = "coral",
        ),
        HabitTemplate(
            category = "Body",
            title = "Evening Stretch",
            icon = "nature",
            trackingMode = TrackingMode.MINUTES,
            target = 15.0,
            unit = "min",
            colorKey = "rose",
        ),

        // Productivity
        HabitTemplate(
            category = "Productivity",
            title = "Deep Work Session",
            icon = "achievement",
            trackingMode = TrackingMode.MINUTES,
            target = 50.0,
            unit = "min",
            frequencyMode = FrequencyMode.WEEKDAYS,
            colorKey = "amber",
        ),
        HabitTemplate(
            category = "Productivity",
            title = "Inbox Zero",
            icon = "schedule",
            trackingMode = TrackingMode.DONE,
            target = 1.0,
            frequencyMode = FrequencyMode.WEEKDAYS,
            colorKey = "slate",
        ),
        HabitTemplate(
            category = "Productivity",
            title = "Code / Ship Project",
            icon = "programming",
            trackingMode = TrackingMode.MINUTES,
            target = 60.0,
            unit = "min",
            colorKey = "ocean",
        ),

        // Learning & Growth
        HabitTemplate(
            category = "Learning",
            title = "Read a Book",
            icon = "reading",
            trackingMode = TrackingMode.COUNT,
            target = 20.0,
            unit = "pages",
            colorKey = "amber",
        ),
        HabitTemplate(
            category = "Learning",
            title = "Language Practice",
            icon = "learning",
            trackingMode = TrackingMode.MINUTES,
            target = 15.0,
            unit = "min",
            colorKey = "lavender",
        ),
        HabitTemplate(
            category = "Learning",
            title = "Daily Micro-Article",
            icon = "wellness",
            trackingMode = TrackingMode.DONE,
            target = 1.0,
            colorKey = "blue",
        ),

        // Creative
        HabitTemplate(
            category = "Creative",
            title = "Daily Sketch",
            icon = "nature",
            trackingMode = TrackingMode.MINUTES,
            target = 20.0,
            unit = "min",
            colorKey = "rose",
        ),
        HabitTemplate(
            category = "Creative",
            title = "Practice Instrument",
            icon = "music",
            trackingMode = TrackingMode.MINUTES,
            target = 25.0,
            unit = "min",
            colorKey = "coral",
        ),
        HabitTemplate(
            category = "Creative",
            title = "Creative Writing",
            icon = "journaling",
            trackingMode = TrackingMode.COUNT,
            target = 500.0,
            unit = "words",
            colorKey = "indigo",
        ),

        // Wellness
        HabitTemplate(
            category = "Wellness",
            title = "Sleep by 10:30 PM",
            icon = "sleep",
            trackingMode = TrackingMode.DONE,
            target = 1.0,
            colorKey = "indigo",
        ),
        HabitTemplate(
            category = "Wellness",
            title = "Healthy Home Meal",
            icon = "nutrition",
            trackingMode = TrackingMode.DONE,
            target = 1.0,
            colorKey = "coral",
        ),
        HabitTemplate(
            category = "Wellness",
            title = "Daily Walk",
            icon = "running",
            trackingMode = TrackingMode.COUNT,
            target = 8000.0,
            unit = "steps",
            colorKey = "blue",
        ),
    )
}
