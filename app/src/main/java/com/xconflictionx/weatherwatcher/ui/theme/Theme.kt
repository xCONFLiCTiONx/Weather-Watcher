package com.xconflictionx.weatherwatcher.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = PrimaryBlue,
    onPrimary = Color.White,
    primaryContainer = PrimaryBlueContainerDark,
    onPrimaryContainer = PrimaryBlueBright,
    secondary = SkyCyan,
    onSecondary = Color(0xFF0A1929),
    secondaryContainer = Color(0xFF143147),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = Color(0xFF60A5FA),
    onTertiary = Color(0xFF0A1929),
    background = DarkBackground,
    onBackground = DarkTextPrimary,
    surface = DarkSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkSurfaceContainer,
    onSurfaceVariant = DarkTextSecondary,
    surfaceContainerLowest = DarkBackground,
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceRaised,
    surfaceContainerHighest = Color(0xFF32323C),
    outline = DarkBorder,
    outlineVariant = Color(0xFF2B2B33),
    error = StatusRed,
    onError = Color.White,
    errorContainer = StatusRedContainerDark,
    onErrorContainer = Color(0xFFFCA5A5)
)

private val LightColorScheme = lightColorScheme(
    primary = PrimaryBlue,
    onPrimary = Color.White,
    primaryContainer = PrimaryBlueContainerLight,
    onPrimaryContainer = PrimaryBlueDark,
    secondary = SkyCyanDark,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0F2FE),
    onSecondaryContainer = Color(0xFF075985),
    tertiary = Color(0xFF2563EB),
    onTertiary = Color.White,
    background = LightBackground,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceContainer,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceRaised,
    surfaceContainerHighest = Color(0xFFDCE3EC),
    outline = LightBorder,
    outlineVariant = Color(0xFFE5EAF0),
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = StatusRedContainerLight,
    onErrorContainer = Color(0xFF991B1B)
)

@Composable
fun WeatherWatcherTheme(
    themeMode: String = "system",
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
                WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}

/**
 * Frosted glass container modifier that gives tiles and cards a luminous,
 * slightly brighter glass surface over the deeper background canvas, with a
 * crisp specular top-to-bottom rim highlight in both dark and light themes.
 */
@Composable
fun Modifier.glassSurface(
    shape: Shape = RoundedCornerShape(24.dp),
    tintColor: Color? = null,
    borderColor: Color? = null,
    borderWidth: Dp = 1.dp,
    elevated: Boolean = false
): Modifier {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val fillBrush = if (tintColor != null) {
        Brush.verticalGradient(
            colors = listOf(
                tintColor.copy(alpha = if (isDark) 0.30f else 0.20f),
                tintColor.copy(alpha = if (isDark) 0.16f else 0.10f)
            )
        )
    } else if (isDark) {
        Brush.verticalGradient(
            colors = if (elevated) {
                listOf(Color(0xFF33394A), Color(0xFF252A36))
            } else {
                listOf(DarkGlassFillTop, DarkGlassFillBottom)
            }
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(LightGlassFillTop, LightGlassFillBottom)
        )
    }

    val strokeBrush = if (borderColor != null) {
        Brush.verticalGradient(
            colors = listOf(borderColor.copy(alpha = 0.85f), borderColor.copy(alpha = 0.35f))
        )
    } else if (isDark) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = if (elevated) 0.22f else 0.16f),
                Color.White.copy(alpha = 0.05f)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.95f),
                LightBorder.copy(alpha = 0.70f)
            )
        )
    }

    return this
        .clip(shape)
        .background(brush = fillBrush, shape = shape)
        .border(width = borderWidth, brush = strokeBrush, shape = shape)
}
