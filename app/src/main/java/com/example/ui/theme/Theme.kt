package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val AstraDarkColorScheme = darkColorScheme(
    primary = AstraBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF172B59),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = AstraViolet,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF2D1B5E),
    onSecondaryContainer = Color(0xFFEDE9FE),
    tertiary = AstraInfo,
    onTertiary = AstraDarkBackground,
    background = AstraDarkBackground,
    onBackground = AstraDarkText,
    surface = AstraDarkSurface,
    onSurface = AstraDarkText,
    surfaceVariant = AstraDarkSurfaceElevated,
    onSurfaceVariant = AstraDarkMuted,
    outline = AstraDarkOutline,
    error = AstraError,
    onError = Color.White
)

private val AstraLightColorScheme = lightColorScheme(
    primary = AstraBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = AstraViolet,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE9FE),
    onSecondaryContainer = Color(0xFF4C1D95),
    tertiary = Color(0xFF0284C7),
    onTertiary = Color.White,
    background = AstraLightBackground,
    onBackground = AstraLightText,
    surface = AstraLightSurface,
    onSurface = AstraLightText,
    surfaceVariant = AstraLightSurfaceElevated,
    onSurfaceVariant = AstraLightMuted,
    outline = AstraLightOutline,
    error = AstraError,
    onError = Color.White
)

val AstraShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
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

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = AstraShapes,
        content = content
    )
}
