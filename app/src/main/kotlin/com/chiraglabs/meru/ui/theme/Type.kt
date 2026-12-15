package com.chiraglabs.meru.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.R
import com.chiraglabs.meru.settings.AppFont

/** Weights the app's type scale actually uses. */
private val UsedWeights = listOf(
    FontWeight.Normal,
    FontWeight.Medium,
    FontWeight.SemiBold,
    FontWeight.Bold,
    FontWeight.ExtraBold,
)

/**
 * Builds a [FontFamily] from a variable-font resource by pinning one instance
 * per used weight. Every bundled family is a variable font with a non-regular
 * default instance (Outfit defaults to Thin 100, Manrope to ExtraLight 200), so
 * without pinned instances Compose would render only that default and
 * synthesize every bolder style as faux-bold.
 */
@OptIn(ExperimentalTextApi::class)
private fun variableFamily(resId: Int): FontFamily = FontFamily(
    *UsedWeights.map { weight ->
        Font(
            resId = resId,
            weight = weight,
            variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
        )
    }.toTypedArray(),
)

fun fontFamilyFor(appFont: AppFont): FontFamily {
    return when (appFont) {
        AppFont.MANROPE -> variableFamily(R.font.manrope_variable)
        // Google Sans itself is proprietary; Outfit is its closest libre stand-in.
        AppFont.GOOGLE_SANS -> variableFamily(R.font.outfit_variable)
        AppFont.JETBRAINS_MONO -> variableFamily(R.font.jetbrains_mono_variable)
    }
}

/**
 * The redesign's ten steps (Build plan §2, "Type"): 32/800 · 22/800 · 19/800 ·
 * 16/800 · 14.5/800 · 13.5/700 · 12.5/500 · 11.5/800 caps · mono 12/600 ·
 * mono 26–60. Material roles map onto them; anything else rounds to a step.
 */
fun typographyFor(appFont: AppFont): Typography {
    val family = fontFamilyFor(appFont)
    fun style(size: Float, line: Float, weight: FontWeight, tracking: Float = 0f) = TextStyle(
        fontFamily = family,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = line.sp,
        letterSpacing = tracking.sp,
    )
    return Typography(
        displayLarge = style(32f, 38f, FontWeight.ExtraBold, -0.8f),
        displayMedium = style(32f, 38f, FontWeight.ExtraBold, -0.8f),
        displaySmall = style(22f, 28f, FontWeight.ExtraBold, -0.3f),
        headlineLarge = style(22f, 28f, FontWeight.ExtraBold, -0.3f),
        headlineMedium = style(19f, 24f, FontWeight.ExtraBold, -0.2f),
        headlineSmall = style(16f, 22f, FontWeight.ExtraBold),
        titleLarge = style(19f, 24f, FontWeight.ExtraBold, -0.2f),
        titleMedium = style(16f, 22f, FontWeight.ExtraBold),
        titleSmall = style(14.5f, 20f, FontWeight.ExtraBold),
        labelLarge = style(13.5f, 18f, FontWeight.Bold),
        labelMedium = style(12.5f, 17f, FontWeight.Medium),
        labelSmall = style(11.5f, 14f, FontWeight.ExtraBold, 0.6f),
        bodyLarge = style(16f, 23f, FontWeight.Medium),
        bodyMedium = style(13.5f, 19f, FontWeight.Medium),
        bodySmall = style(12.5f, 17f, FontWeight.Medium),
    )
}

/**
 * The mono voice: kickers ("TUE, OCT 6 · 2 KEPT") and numerals. Always JetBrains
 * Mono, whatever body font the person picked, so numbers line up.
 */
object MeruMono {
    private val family by lazy { fontFamilyFor(AppFont.JETBRAINS_MONO) }

    val kicker: TextStyle
        get() = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.4.sp,
        )

    /** Big numbers, 26–60 sp: durations, counts, the timer. */
    fun numeral(size: Int = 26): TextStyle = TextStyle(
        fontFamily = family,
        fontWeight = FontWeight.Bold,
        fontSize = size.sp,
        lineHeight = (size * 1.1f).sp,
        letterSpacing = (-0.5).sp,
    )
}
