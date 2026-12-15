package com.chiraglabs.meru.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.chiraglabs.meru.data.HabitEntity

data class HabitAccent(
    val key: String,
    val name: String,
    val main: Color,
    val container: Color,
    val onContainer: Color,
)

/**
 * Redesign habit hues (Build plan §2, open decision 1): eight hues sit behind the
 * existing stored keys, so no habit row is rewritten. "moss" is Sage, "rose" and
 * "lavender" both read as Plum, legacy "teal" reads as Sky.
 */
object HabitAccentPalette {
    /** Picker order and the auto-assignment rotation: eight distinct hues. */
    val keys = listOf("blue", "coral", "amber", "ocean", "lavender", "moss", "slate", "indigo")

    private data class Hue(
        val name: String,
        val main: Color,
        val tint: Color,
        val onTint: Color,
        val mainDark: Color,
        val tintDark: Color,
    )

    private val iris = Hue("Iris", Color(0xFF716CBB), Color(0xFFECECFF), Color(0xFF4A4594), Color(0xFFB0ADFB), Color(0xFF2B2944))
    private val plum = Hue("Plum", Color(0xFF9E5B99), Color(0xFFFAE8F8), Color(0xFF74376F), Color(0xFFDF9ED9), Color(0xFF3A2537))
    private val sage = Hue("Sage", Color(0xFF398B50), Color(0xFFE2F4E5), Color(0xFF22602F), Color(0xFF82CB92), Color(0xFF1E3324))
    private val sky = Hue("Sky", Color(0xFF1E7FB6), Color(0xFFDEF2FF), Color(0xFF0E5A86), Color(0xFF71C1F7), Color(0xFF17303F))
    private val ochre = Hue("Ochre", Color(0xFF9C6E00), Color(0xFFF9EDDA), Color(0xFF6E4E00), Color(0xFFDCAF61), Color(0xFF372A12))
    private val teal = Hue("Teal", Color(0xFF008C8D), Color(0xFFDAF5F4), Color(0xFF00605F), Color(0xFF4FCDCD), Color(0xFF123433))
    private val stone = Hue("Stone", Color(0xFF7E766C), Color(0xFFF0EEEB), Color(0xFF57514A), Color(0xFFBEB6AC), Color(0xFF2E2B28))
    private val clay = Hue("Clay", Color(0xFFB25A44), Color(0xFFFFE8E2), Color(0xFF84382A), Color(0xFFF0A08C), Color(0xFF3D241D))

    private val byKey = mapOf(
        "indigo" to iris,
        "lavender" to plum,
        "rose" to plum,
        "moss" to sage,
        "blue" to sky,
        "teal" to sky,
        "amber" to ochre,
        "ocean" to teal,
        "slate" to stone,
        "coral" to clay,
    )

    /**
     * Meru keys each habit by its dark-theme main hue: this gives that hue's
     * accent for the light or dark theme. Null for a colour that isn't one of the hues.
     */
    fun forDarkMain(darkMain: Int, dark: Boolean): HabitAccent? {
        val rgb = darkMain and 0xFFFFFF
        val hue = listOf(iris, plum, sage, sky, ochre, teal, stone, clay).firstOrNull { (it.mainDark.toArgb() and 0xFFFFFF) == rgb }
            ?: return null
        return if (dark) HabitAccent("", hue.name, hue.mainDark, hue.tintDark, hue.mainDark)
        else HabitAccent("", hue.name, hue.main, hue.tint, hue.onTint)
    }

    fun accentIndexFor(habitId: Long): Int = ((habitId % keys.size).toInt() + keys.size) % keys.size

    fun nameFor(key: String): String = (byKey[key] ?: sky).name

    fun resolve(key: String, habitId: Long, darkTheme: Boolean): HabitAccent {
        val actualKey = if (key == "auto") keys[accentIndexFor(habitId)] else key.takeIf { it in byKey } ?: keys[accentIndexFor(habitId)]
        val hue = byKey.getValue(actualKey)
        return if (darkTheme) {
            HabitAccent(actualKey, hue.name, hue.mainDark, hue.tintDark, hue.mainDark)
        } else {
            HabitAccent(actualKey, hue.name, hue.main, hue.tint, hue.onTint)
        }
    }
}

@Composable
fun habitAccent(habit: HabitEntity): HabitAccent {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.2f
    return HabitAccentPalette.resolve(habit.colorKey, habit.id, isDark)
}
