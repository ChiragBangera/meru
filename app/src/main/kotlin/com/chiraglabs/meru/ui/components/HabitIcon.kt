package com.chiraglabs.meru.ui.components

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsBike
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.CleanHands
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Kitchen
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.LocalFlorist
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Nightlight
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.PhoneDisabled
import androidx.compose.material.icons.outlined.Pool
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.RunCircle
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.SelfImprovement
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.SportsBasketball
import androidx.compose.material.icons.outlined.SportsGymnastics
import androidx.compose.material.icons.outlined.VolunteerActivism
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Structured categories for the full Icon Picker dialog. */
val HabitIconCategories = mapOf(
    "Fitness" to listOf("strength", "running", "walking", "pushups", "cycling", "swimming", "sports"),
    "Health & Wellness" to listOf("hydration", "nutrition", "skincare", "sleep", "wellness", "medicine", "teeth", "mental_health"),
    "Mindfulness & Spirit" to listOf("meditation", "journaling", "nature", "gratitude", "breathing", "prayer"),
    "Productivity & Learning" to listOf("work", "study", "reading", "learning", "programming", "writing", "schedule", "achievement", "finance", "cleaning"),
    "Routine & Lifestyle" to listOf("morning", "night", "coffee", "cooking", "pet", "music", "art", "digital_detox", "family"),
)

val AllHabitIconKeys = HabitIconCategories.values.flatten().distinct()

val HabitIconNames = mapOf(
    "meditation" to "Meditation",
    "nature" to "Nature",
    "strength" to "Strength & Gym",
    "reading" to "Reading",
    "journaling" to "Journaling",
    "running" to "Running",
    "wellness" to "Wellness & Spa",
    "sleep" to "Sleep & Rest",
    "hydration" to "Hydration & Water",
    "learning" to "Learning & Ideas",
    "music" to "Music & Instrument",
    "schedule" to "Schedule & Routine",
    "achievement" to "Achievement",
    "nutrition" to "Nutrition & Meals",
    "programming" to "Programming & Tech",
    "walking" to "Walking & Steps",
    "study" to "Study & Academic",
    "work" to "Work & Productivity",
    "pushups" to "Push-ups & Calisthenics",
    "cycling" to "Cycling & Bike",
    "swimming" to "Swimming",
    "sports" to "Sports & Activity",
    "skincare" to "Skincare & Grooming",
    "medicine" to "Medicine & Vitamins",
    "teeth" to "Dental & Hygiene",
    "mental_health" to "Mental Health & Mood",
    "gratitude" to "Gratitude & Kindness",
    "breathing" to "Breathing & Calm",
    "prayer" to "Prayer & Spiritual",
    "writing" to "Writing & Drafting",
    "finance" to "Finance & Budget",
    "cleaning" to "Chores & Cleaning",
    "morning" to "Morning & Sunrise",
    "night" to "Night & Evening",
    "coffee" to "Coffee & Tea",
    "cooking" to "Cooking & Meal Prep",
    "pet" to "Pet Care & Dog Walk",
    "art" to "Art & Creative",
    "digital_detox" to "Digital Detox",
    "family" to "Family & Social",
)

private val HabitIconMap = mapOf(
    "meditation" to Icons.Outlined.SelfImprovement,
    "nature" to Icons.Outlined.LocalFlorist,
    "strength" to Icons.Outlined.FitnessCenter,
    "reading" to Icons.Outlined.AutoStories,
    "journaling" to Icons.Outlined.EditNote,
    "running" to Icons.Outlined.RunCircle,
    "wellness" to Icons.Outlined.Spa,
    "sleep" to Icons.Outlined.Bedtime,
    "hydration" to Icons.Outlined.WaterDrop,
    "learning" to Icons.Outlined.Lightbulb,
    "music" to Icons.Outlined.MusicNote,
    "schedule" to Icons.Outlined.Schedule,
    "achievement" to Icons.Outlined.EmojiEvents,
    "nutrition" to Icons.Outlined.Restaurant,
    "programming" to Icons.Outlined.Code,
    "walking" to Icons.AutoMirrored.Outlined.DirectionsWalk,
    "study" to Icons.Outlined.School,
    "work" to Icons.Outlined.Work,
    "pushups" to Icons.Outlined.SportsGymnastics,
    "cycling" to Icons.AutoMirrored.Outlined.DirectionsBike,
    "swimming" to Icons.Outlined.Pool,
    "sports" to Icons.Outlined.SportsBasketball,
    "skincare" to Icons.Outlined.Face,
    "medicine" to Icons.Outlined.Medication,
    "teeth" to Icons.Outlined.CleanHands,
    "mental_health" to Icons.Outlined.Psychology,
    "gratitude" to Icons.Outlined.Favorite,
    "breathing" to Icons.Outlined.Air,
    "prayer" to Icons.Outlined.VolunteerActivism,
    "writing" to Icons.Outlined.Draw,
    "finance" to Icons.Outlined.Savings,
    "cleaning" to Icons.Outlined.CleaningServices,
    "morning" to Icons.Outlined.WbSunny,
    "night" to Icons.Outlined.Nightlight,
    "coffee" to Icons.Outlined.LocalCafe,
    "cooking" to Icons.Outlined.Kitchen,
    "pet" to Icons.Outlined.Pets,
    "art" to Icons.Outlined.Palette,
    "digital_detox" to Icons.Outlined.PhoneDisabled,
    "family" to Icons.Outlined.Groups,
)

@Composable
fun HabitIcon(
    key: String,
    modifier: Modifier = Modifier,
    tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Icon(
        imageVector = HabitIconMap[key] ?: Icons.Outlined.SelfImprovement,
        contentDescription = HabitIconNames[key] ?: key,
        tint = tint,
        modifier = modifier,
    )
}

fun habitImageVector(key: String): ImageVector =
    HabitIconMap[key] ?: Icons.Outlined.SelfImprovement

fun habitIconName(key: String): String =
    HabitIconNames[key] ?: key.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

/**
 * Full categorized catalog dialog for choosing from all 40+ habit icons.
 * Follows the app's dominant theme with identical circular elevation styling as in-view icons.
 */
@Composable
fun AllHabitIconsDialog(
    selectedIcon: String,
    accentColor: androidx.compose.ui.graphics.Color,
    onSelectIcon: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val haptic = LocalHapticFeedback.current
    var currentSelected by remember(selectedIcon) { mutableStateOf(selectedIcon) }

    MeruAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Choose Icon",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = habitIconName(currentSelected),
                        style = MaterialTheme.typography.labelSmall,
                        color = accentColor,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = "${AllHabitIconKeys.size} icons",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                HabitIconCategories.forEach { (category, keys) ->
                    item(key = category) {
                        Column {
                            Text(
                                text = category.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(bottom = 10.dp),
                            )
                            keys.chunked(6).forEach { rowKeys ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    rowKeys.forEach { key ->
                                        val isSelected = key == currentSelected
                                        Box(
                                            modifier = Modifier.weight(1f),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Surface(
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    currentSelected = key
                                                    onSelectIcon(key)
                                                },
                                                shape = CircleShape,
                                                color = if (isSelected) accentColor else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                shadowElevation = if (isSelected) (if (isDark) 1.dp else 2.dp) else 0.dp,
                                                modifier = Modifier.size(40.dp),
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    HabitIcon(
                                                        key = key,
                                                        tint = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(20.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    repeat(6 - rowKeys.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            MeruDialogPrimaryButton(
                text = "Done",
                onClick = onDismiss,
            )
        },
        dismissButton = {
            MeruDialogDismissButton(
                text = "Cancel",
                onClick = {
                    onSelectIcon(selectedIcon)
                    onDismiss()
                },
            )
        },
    )
}


