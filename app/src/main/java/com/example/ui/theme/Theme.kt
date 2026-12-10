package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class AstraGlassPalette(
    val isDark: Boolean,
    val background: Color,
    val glassFill: Color,
    val glassStrongFill: Color,
    val glassBorder: Color,
    val glassTopHighlight: Color,
    val navFill: Color,
    val navBorder: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val accent: Color,
    val accent2: Color,
    val success: Color,
    val successText: Color,
    val successTint: Color,
    val warning: Color,
    val warningText: Color,
    val danger: Color,
    val answerScrim: Color
)

private val DarkGlassPalette = AstraGlassPalette(
    isDark = true,
    background = AstraDarkBackground,
    glassFill = AstraDarkGlassFill,
    glassStrongFill = Color(0xCC0D1326),
    glassBorder = AstraDarkGlassBorder,
    glassTopHighlight = AstraDarkGlassHighlight,
    navFill = Color(0xCC0B1022),
    navBorder = Color(0x24FFFFFF),
    textPrimary = AstraDarkText,
    textMuted = AstraDarkMuted,
    accent = AstraAccent,
    accent2 = AstraAccent2,
    success = AstraSuccess,
    successText = AstraSuccessTextDark,
    successTint = AstraSuccess.copy(alpha = 0.12f),
    warning = AstraWarning,
    warningText = AstraWarning,
    danger = AstraDanger,
    answerScrim = Color(0xE60C1A19)
)

private val LightGlassPalette = AstraGlassPalette(
    isDark = false,
    background = AstraLightBackground,
    glassFill = AstraLightGlassFill,
    glassStrongFill = Color(0xEBFFFFFF),
    glassBorder = AstraLightGlassBorder,
    glassTopHighlight = AstraLightGlassHighlight,
    navFill = Color(0xD9FFFFFF),
    navBorder = Color(0xCCFFFFFF),
    textPrimary = AstraLightText,
    textMuted = AstraLightMuted,
    accent = AstraAccent,
    accent2 = AstraAccent2,
    success = AstraSuccess,
    successText = AstraSuccessTextLight,
    successTint = AstraSuccess.copy(alpha = 0.14f),
    warning = AstraWarning,
    warningText = AstraWarningTextLight,
    danger = AstraDanger,
    answerScrim = Color(0xF0EDFDF2)
)

val LocalAstraGlass = staticCompositionLocalOf { DarkGlassPalette }

private val AstraDarkColorScheme = darkColorScheme(
    primary = AstraAccent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF172B59),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = AstraAccent2,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF28205C),
    onSecondaryContainer = Color(0xFFE0E7FF),
    tertiary = AstraInfo,
    onTertiary = AstraDarkBackground,
    background = AstraDarkBackground,
    onBackground = AstraDarkText,
    surface = AstraDarkSurface,
    onSurface = AstraDarkText,
    surfaceVariant = AstraDarkSurfaceElevated,
    onSurfaceVariant = AstraDarkMuted,
    outline = AstraDarkOutline,
    error = AstraDanger,
    onError = Color.White
)

private val AstraLightColorScheme = lightColorScheme(
    primary = AstraAccent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = AstraAccent2,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0E7FF),
    onSecondaryContainer = Color(0xFF312E81),
    tertiary = Color(0xFF0284C7),
    onTertiary = Color.White,
    background = AstraLightBackground,
    onBackground = AstraLightText,
    surface = AstraLightSurface,
    onSurface = AstraLightText,
    surfaceVariant = AstraLightSurfaceElevated,
    onSurfaceVariant = AstraLightMuted,
    outline = AstraLightOutline,
    error = AstraDanger,
    onError = Color.White
)

val AstraShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

enum class ThemePreference {
    SYSTEM,
    DARK,
    LIGHT
}

@Composable
fun AstraTheme(
    themePreference: ThemePreference = ThemePreference.DARK,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themePreference) {
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (darkTheme) AstraDarkColorScheme else AstraLightColorScheme
    val glassPalette = if (darkTheme) DarkGlassPalette else LightGlassPalette

    CompositionLocalProvider(LocalAstraGlass provides glassPalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = AstraShapes,
            content = content
        )
    }
}
