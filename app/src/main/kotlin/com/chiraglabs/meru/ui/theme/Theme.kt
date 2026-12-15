package com.chiraglabs.meru.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.chiraglabs.meru.settings.AppFont

private val MeruShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

// --- 0. INK AND SAFFRON (the redesign default, Build plan §2) ---
// Ink is selection and primary action; saffron is "now" and "on plan".
internal val InkLightScheme = lightColorScheme(
    primary = InkSaffron.Ink,
    onPrimary = InkSaffron.Paper,
    primaryContainer = InkSaffron.Sunken,
    onPrimaryContainer = InkSaffron.Ink,
    secondary = InkSaffron.SaffronText,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = InkSaffron.SaffronWash,
    onSecondaryContainer = InkSaffron.SaffronText,
    tertiary = InkSaffron.SaffronDeep,
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = InkSaffron.SaffronWash,
    onTertiaryContainer = InkSaffron.SaffronText,
    error = InkSaffron.Danger,
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFBE4E0),
    onErrorContainer = Color(0xFF7A1A10),
    background = InkSaffron.Paper,
    onBackground = InkSaffron.Ink,
    surface = InkSaffron.Card,
    onSurface = InkSaffron.Ink,
    surfaceVariant = InkSaffron.Sunken,
    onSurfaceVariant = InkSaffron.Ink2,
    surfaceTint = Color.Transparent,
    inverseSurface = InkSaffron.Ink,
    inverseOnSurface = InkSaffron.Paper,
    inversePrimary = InkSaffron.SaffronLight,
    outline = Color(0xFFD9D3C8),
    outlineVariant = InkSaffron.Hairline,
    surfaceContainerLowest = InkSaffron.Card,
    surfaceContainerLow = Color(0xFFF9F7F3),
    surfaceContainer = InkSaffron.Settled,
    surfaceContainerHigh = InkSaffron.Sunken,
    surfaceContainerHighest = InkSaffron.Track,
    scrim = SystemScrim,
)

internal val InkDarkScheme = darkColorScheme(
    primary = InkSaffron.InkDark,
    onPrimary = InkSaffron.PaperDark,
    primaryContainer = InkSaffron.LiftedDark,
    onPrimaryContainer = InkSaffron.InkDark,
    secondary = InkSaffron.SaffronLight,
    onSecondary = InkSaffron.PaperDark,
    secondaryContainer = InkSaffron.SaffronWashDark,
    onSecondaryContainer = InkSaffron.SaffronLight,
    tertiary = InkSaffron.SaffronNowDark,
    onTertiary = InkSaffron.PaperDark,
    tertiaryContainer = InkSaffron.SaffronWashDark,
    onTertiaryContainer = InkSaffron.SaffronLight,
    error = InkSaffron.DangerDark,
    onError = InkSaffron.PaperDark,
    errorContainer = Color(0xFF4A1E18),
    onErrorContainer = Color(0xFFFFDAD4),
    background = InkSaffron.PaperDark,
    onBackground = InkSaffron.InkDark,
    surface = InkSaffron.CardDark,
    onSurface = InkSaffron.InkDark,
    surfaceVariant = InkSaffron.LiftedDark,
    onSurfaceVariant = InkSaffron.Ink2Dark,
    surfaceTint = Color.Transparent,
    inverseSurface = InkSaffron.InkDark,
    inverseOnSurface = InkSaffron.PaperDark,
    inversePrimary = InkSaffron.SaffronText,
    outline = Color(0xFF3A352F),
    outlineVariant = InkSaffron.HairlineDark,
    surfaceContainerLowest = Color(0xFF0D0C0B),
    surfaceContainerLow = InkSaffron.SettledDark,
    surfaceContainer = InkSaffron.CardDark,
    surfaceContainerHigh = InkSaffron.LiftedDark,
    surfaceContainerHighest = InkSaffron.TrackDark,
    scrim = SystemScrim,
)

/** Ink & Saffron, the app's one colour theme (the other presets were retired in 0.5). */
fun colorSchemeFor(darkTheme: Boolean): ColorScheme = if (darkTheme) InkDarkScheme else InkLightScheme

@Composable
fun MeruTheme(
    darkTheme: Boolean = false,
    font: AppFont = AppFont.MANROPE,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = colorSchemeFor(darkTheme),
        typography = typographyFor(font),
        shapes = MeruShapes,
        content = content,
    )
}

