package com.xconflictionx.weatherwatcher.storm.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Dark Gray + Favorite Blue (#0078D4) Design System
val AppBg = Color(0xFF181818)
val DrawerBg = Color(0xFF151518)
val CardSurface = Color(0xFF1A1A1E)
val RaisedSurface = Color(0xFF222227)
val BorderColor = Color(0xFF2C2C33)
val OrangeAccent = Color(0xFF0078D4)
val OrangeBright = Color(0xFF4DA6FF)
val OrangeContainer = Color(0xFF0A2440)
val SuccessGreen = Color(0xFF22C55E)
val SuccessContainer = Color(0xFF0E2918)
val DangerRed = Color(0xFFEF4444)
val DangerContainer = Color(0xFF331417)
val ExtremeMagenta = Color(0xFFFF00CC)
val ExtremeContainer = Color(0xFF4C0519)
val InfoBlue = Color(0xFF38BDF8)
val InfoContainer = Color(0xFF0C4A6E)
val TextPrimary = Color(0xFFF4F4F5)
val TextMuted = Color(0xFFA1A1AA)
val TextSubtle = Color(0xFF71717A)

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
    onPrimary = AppBg,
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
