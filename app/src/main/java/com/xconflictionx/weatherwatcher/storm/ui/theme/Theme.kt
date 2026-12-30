package com.xconflictionx.weatherwatcher.storm.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Primary Blue (#0078D4) + Glassy Dark Grays Design System for Radar & Storm Tracker
val AppBg = Color(0xFF14161B)
val DrawerBg = Color(0xFF181B22)
val CardSurface = Color(0xFF252A35)
val RaisedSurface = Color(0xFF2E3442)
val BorderColor = Color(0xFF3E4658)
val GlassTop = Color(0xFF2C3240)
val GlassBottom = Color(0xFF212632)
val GlassStroke = Color(0x28FFFFFF)
val FloatingGlassBg = Color(0xD91A1E28)
val OrangeAccent = Color(0xFF0078D4)
val OrangeBright = Color(0xFF4DA6FF)
val OrangeContainer = Color(0xFF0D2847)
val SuccessGreen = Color(0xFF22C55E)
val SuccessContainer = Color(0xFF0E2918)
val DangerRed = Color(0xFFEF4444)
val DangerContainer = Color(0xFF3A161A)
val ExtremeMagenta = Color(0xFFD946EF)
val ExtremeContainer = Color(0xFF4A044E)
val InfoBlue = Color(0xFF38BDF8)
val InfoContainer = Color(0xFF0C4A6E)
val TextPrimary = Color(0xFFF4F4F6)
val TextMuted = Color(0xFFA8A8B3)
val TextSubtle = Color(0xFF7A7A86)

fun tierColor(tier: Int): Color = when {
    tier >= 4 -> ExtremeMagenta
    tier == 3 -> DangerRed
    tier == 2 -> OrangeAccent
    tier == 1 -> InfoBlue
    else -> SuccessGreen
}

fun tierContainer(tier: Int): Color = when {
    tier >= 4 -> ExtremeContainer
    tier == 3 -> DangerContainer
    tier == 2 -> OrangeContainer
    tier == 1 -> InfoContainer
    else -> SuccessContainer
}

private val StormDarkScheme = darkColorScheme(
    primary = OrangeAccent,
    onPrimary = Color.White,
    primaryContainer = OrangeContainer,
    onPrimaryContainer = OrangeBright,
    secondary = InfoBlue,
    onSecondary = AppBg,
    background = AppBg,
    onBackground = TextPrimary,
    surface = CardSurface,
    onSurface = TextPrimary,
    surfaceVariant = RaisedSurface,
    onSurfaceVariant = TextMuted,
    outline = BorderColor,
    error = DangerRed,
    onError = Color.White
)

@Composable
fun XStormTrackerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StormDarkScheme,
        content = content
    )
}
