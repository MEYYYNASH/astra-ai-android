package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Island + Glass Design Spec Tokens
val AstraAccent = Color(0xFF2563EB)
val AstraAccent2 = Color(0xFF5B4BF0)

// Keep legacy aliases pointing to spec tokens for seamless compatibility
val AstraBlue = AstraAccent
val AstraBlueLight = Color(0xFF60A5FA)
val AstraBlueDark = Color(0xFF1D4ED8)
val AstraViolet = AstraAccent2
val AstraVioletLight = Color(0xFF818CF8)

// Ambient Background Glows
val AstraGlowBlue = Color(0xFF1E3A8A)
val AstraGlowViolet = Color(0xFF4C1D95)

// Dark Theme Foundations
val AstraDarkBackground = Color(0xFF070A16)
val AstraDarkSurface = Color(0xFF0F1528)
val AstraDarkSurfaceElevated = Color(0xFF172038)
val AstraDarkGlassFill = Color(0x0FFFFFFF)        // White 6%
val AstraDarkGlassBorder = Color(0x1FFFFFFF)      // White 12%
val AstraDarkGlassHighlight = Color(0x2EFFFFFF)   // Top 1px inner specular highlight
val AstraDarkText = Color(0xFFEEF1F8)
val AstraDarkMuted = Color(0xFFA3ADC7)
val AstraDarkOutline = Color(0xFF232C44)

// Light Theme Foundations
val AstraLightBackground = Color(0xFFEEF1F8)
val AstraLightSurface = Color(0xFFF7F9FD)
val AstraLightSurfaceElevated = Color(0xFFE3E9F5)
val AstraLightGlassFill = Color(0x8CFFFFFF)       // White 55%
val AstraLightGlassBorder = Color(0xB3FFFFFF)     // White 70%
val AstraLightGlassHighlight = Color(0xE6FFFFFF)  // Crisp top highlight
val AstraLightText = Color(0xFF0B1020)
val AstraLightMuted = Color(0xFF4B5672)
val AstraLightOutline = Color(0xFFCBD5E1)

// Semantic Colors
val AstraSuccess = Color(0xFF4ADE80)
val AstraSuccessTextDark = Color(0xFF4ADE80)
val AstraSuccessTextLight = Color(0xFF15803D)     // >= 4.5:1 contrast on light glass
val AstraWarning = Color(0xFFF59E0B)
val AstraWarningTextLight = Color(0xFFB45309)     // >= 4.5:1 contrast on light glass
val AstraDanger = Color(0xFFEF4444)
val AstraError = AstraDanger
val AstraInfo = Color(0xFF38BDF8)

// Status Island Surface (Black 82%)
val AstraIslandSurface = Color(0xD1000000)
val AstraIslandBorder = Color(0x24FFFFFF)
