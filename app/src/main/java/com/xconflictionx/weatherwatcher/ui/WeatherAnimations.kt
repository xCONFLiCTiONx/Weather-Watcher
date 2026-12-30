package com.xconflictionx.weatherwatcher.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.compose.*
import com.xconflictionx.weatherwatcher.R
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class SkyPhase {
    NIGHT, DAWN, DAY, GOLDEN_HOUR, DUSK
}

/**
 * Parses sunrise/sunset strings (e.g., "06:42 AM", "6:42 AM", "2026-08-05T06:42")
 * into minutes since midnight, or null if unparseable.
 */
private fun parseTimeToMinutes(raw: String?): Int? {
    if (raw.isNullOrBlank()) return null
    val cleaned = raw.trim()
    // Handle ISO-8601 like "2026-08-05T06:42" or "2026-08-05T06:42:00"
    val timePart = if (cleaned.contains("T")) cleaned.substringAfter("T").take(5) else cleaned
    val formatters = listOf(
        DateTimeFormatter.ofPattern("h:mm a", Locale.US),
        DateTimeFormatter.ofPattern("hh:mm a", Locale.US),
        DateTimeFormatter.ofPattern("H:mm", Locale.US),
        DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    )
    for (fmt in formatters) {
        try {
            val lt = LocalTime.parse(timePart.uppercase(Locale.US), fmt)
            return lt.hour * 60 + lt.minute
        } catch (_: Exception) {
        }
    }
    return null
}

/**
 * Accurately determines the current sky phase from real sunrise/sunset times.
 * Falls back to realistic local clock hours (sunrise 6:30, sunset 19:00) if unavailable.
 */
fun resolveSkyPhase(sunrise: String?, sunset: String?, now: LocalTime = LocalTime.now()): SkyPhase {
    val nowMin = now.hour * 60 + now.minute
    val srMin = parseTimeToMinutes(sunrise) ?: (6 * 60 + 30)
    val ssMin = parseTimeToMinutes(sunset) ?: (19 * 60)

    return when {
        nowMin < srMin - 35 -> SkyPhase.NIGHT
        nowMin < srMin + 35 -> SkyPhase.DAWN
        nowMin < ssMin - 45 -> SkyPhase.DAY
        nowMin < ssMin + 15 -> SkyPhase.GOLDEN_HOUR
        nowMin < ssMin + 50 -> SkyPhase.DUSK
        else -> SkyPhase.NIGHT
    }
}

fun isDaytimeNow(sunrise: String?, sunset: String?): Boolean {
    val phase = resolveSkyPhase(sunrise, sunset)
    return phase == SkyPhase.DAY || phase == SkyPhase.DAWN || phase == SkyPhase.GOLDEN_HOUR
}

/**
 * Categorizes a NWS condition string into a stable visual category.
 */
fun getWeatherCategory(condition: String): String {
    val cond = condition.lowercase()
    return when {
        cond.contains("thunder") || cond.contains("t-storm") || cond.contains("lightning") -> "thunder"
        cond.contains("heavy rain") || cond.contains("downpour") -> "heavy_rain"
        cond.contains("rain") || cond.contains("showers") -> "rain"
        cond.contains("drizzle") -> "drizzle"
        cond.contains("snow") || cond.contains("flurries") || cond.contains("blizzard") -> "snow"
        cond.contains("ice") || cond.contains("sleet") || cond.contains("freezing") -> "ice"
        cond.contains("fog") || cond.contains("haze") || cond.contains("smoke") || cond.contains("mist") -> "mist"
        cond.contains("wind") || cond.contains("breezy") || cond.contains("gust") -> "wind"
        cond.contains("overcast") || cond == "cloudy" || cond.contains("mostly cloudy") || cond.contains("broken clouds") -> "clouds_heavy"
        cond.contains("partly") || cond.contains("scattered") || cond.contains("few clouds") || (cond.contains("mostly") && (cond.contains("sunny") || cond.contains("clear"))) -> "clouds_mixed"
        cond.contains("sun") || cond.contains("clear") || cond.contains("fair") -> "clear"
        else -> "clear"
    }
}

/**
 * Returns a list of Lottie resource IDs for legacy compatibility.
 */
fun getWeatherPool(category: String, isDay: Boolean): List<Int> {
    return when (category) {
        "thunder" -> if (isDay) listOf(R.raw.weather_day_thunderstorm) else listOf(R.raw.weather_night_thunderstorm)
        "heavy_rain", "rain" -> if (isDay) listOf(R.raw.weather_day_rain) else listOf(R.raw.weather_night_rain)
        "drizzle" -> if (isDay) listOf(R.raw.partly_cloudy_day_drizzle) else listOf(R.raw.weather_night_shower_rains)
        "snow" -> if (isDay) listOf(R.raw.weather_day_snow) else listOf(R.raw.weather_night_snow)
        "ice" -> listOf(R.raw.overcast_day_sleet)
        "mist" -> if (isDay) listOf(R.raw.weather_day_mist) else listOf(R.raw.weather_night_mist)
        "wind" -> listOf(R.raw.weather_windy)
        "clouds_heavy" -> if (isDay) listOf(R.raw.overcast_day) else listOf(R.raw.weather_night_broken_clouds)
        "clouds_mixed" -> if (isDay) listOf(R.raw.weather_day_few_clouds) else listOf(R.raw.weather_night_few_clouds)
        "clear" -> if (isDay) listOf(R.raw.weather_day_clear_sky) else listOf(R.raw.its_sleeptime)
        else -> emptyList()
    }
}

/**
 * Procedural, time-of-day and condition-accurate atmospheric sky renderer for the Hero Card.
 */
@Composable
fun AtmosphericWeatherBackground(
    condition: String,
    sunrise: String?,
    sunset: String?,
    modifier: Modifier = Modifier
) {
    val category = remember(condition) { getWeatherCategory(condition) }
    val phase = remember(sunrise, sunset) { resolveSkyPhase(sunrise, sunset) }
    val isNight = phase == SkyPhase.NIGHT || phase == SkyPhase.DUSK
    val isStormy = category == "thunder" || category == "heavy_rain"
    val isOvercast = category == "clouds_heavy" || category == "rain" || category == "mist" || category == "ice"

    val infiniteTransition = rememberInfiniteTransition(label = "sky_anim")
    val slowDrift by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(24000, easing = LinearEasing), RepeatMode.Restart),
        label = "slow_drift"
    )
    val fastCycle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
        label = "fast_cycle"
    )
    val twinkle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "twinkle"
    )
    val lightningPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(5500, easing = LinearEasing), RepeatMode.Restart),
        label = "lightning"
    )

    val skyColors = remember(phase, category) {
        when {
            isStormy && isNight -> listOf(Color(0xFF0D1321), Color(0xFF1A2234), Color(0xFF232C3D))
            isStormy -> listOf(Color(0xFF1E293B), Color(0xFF334155), Color(0xFF1F2E46))
            isOvercast && isNight -> listOf(Color(0xFF121826), Color(0xFF1E2636), Color(0xFF283142))
            isOvercast -> listOf(Color(0xFF2B4162), Color(0xFF3E5673), Color(0xFF526B87))
            phase == SkyPhase.NIGHT -> listOf(Color(0xFF0B132B), Color(0xFF14244A), Color(0xFF1C3566))
            phase == SkyPhase.DAWN -> listOf(Color(0xFF16325B), Color(0xFF275B8C), Color(0xFF5A7CA8))
            phase == SkyPhase.GOLDEN_HOUR -> listOf(Color(0xFF005A9E), Color(0xFF1A6FB5), Color(0xFF4F7FA8))
            phase == SkyPhase.DUSK -> listOf(Color(0xFF101D38), Color(0xFF1E325C), Color(0xFF2E4272))
            else -> listOf(Color(0xFF00529B), Color(0xFF0078D4), Color(0xFF2997E8))
        }
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // 1. Base Atmospheric Sky Gradient
        drawRect(
            brush = Brush.verticalGradient(colors = skyColors),
            size = size
        )

        // Subtle warm horizon glow at Dawn or Golden Hour
        if ((phase == SkyPhase.DAWN || phase == SkyPhase.GOLDEN_HOUR) && !isStormy) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x44F59E0B), Color(0x00F59E0B)),
                    center = Offset(w * 0.8f, h * 0.85f),
                    radius = w * 0.75f
                ),
                size = size
            )
        }

        // 2. Celestial Layer (Stars + Moon at Night; Sun Corona + Rays in Day)
        if (isNight && !isStormy) {
            val starAlphaBase = if (isOvercast) 0.2f else 0.85f
            drawStarfield(w, h, twinkle, starAlphaBase)
            if (!isOvercast) {
                drawMoon(Offset(w * 0.82f, h * 0.20f), w * 0.085f)
            }
        } else if (!isNight && !isStormy && !isOvercast) {
            val sunCenter = Offset(w * 0.82f, h * 0.18f)
            drawSunGlow(sunCenter, w * 0.28f, slowDrift * 360f)
        }

        // 3. Layered Volumetric Drifting Clouds
        val cloudAlpha = when (category) {
            "clear" -> 0f
            "clouds_mixed", "drizzle" -> if (isNight) 0.22f else 0.30f
            "clouds_heavy", "rain", "snow", "ice", "mist" -> if (isNight) 0.32f else 0.42f
            "thunder", "heavy_rain" -> 0.48f
            else -> 0.20f
        }
        if (cloudAlpha > 0f) {
            val cloudTint = when {
                isStormy -> Color(0xFF94A3B8)
                isNight -> Color(0xFFCBD5E1)
                else -> Color.White
            }
            drawDriftingCloudBank(w, h, slowDrift, cloudTint.copy(alpha = cloudAlpha * 0.7f), yFraction = 0.22f, scale = 1.0f)
            drawDriftingCloudBank(w, h, (slowDrift + 0.45f) % 1f, cloudTint.copy(alpha = cloudAlpha), yFraction = 0.36f, scale = 1.25f)
        }

        // 4. Weather-Specific Atmospheric Particles
        when (category) {
            "drizzle", "rain", "heavy_rain", "thunder" -> {
                val count = when (category) {
                    "drizzle" -> 26
                    "rain" -> 48
                    else -> 72
                }
                drawRainStreaks(w, h, fastCycle, count, heavy = category == "heavy_rain" || category == "thunder")
                if (category == "thunder") {
                    drawLightningFlash(w, h, lightningPhase)
                }
            }
            "snow", "ice" -> {
                drawSnowflakes(w, h, slowDrift, fastCycle, count = 44)
            }
            "mist" -> {
                drawMistBands(w, h, slowDrift)
            }
            "wind" -> {
                drawWindRibbons(w, h, fastCycle)
            }
        }

        // 5. Bottom soft vignette so hero typography always pops with crisp contrast
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, Color(0x38000000)),
                startY = h * 0.55f,
                endY = h
            ),
            size = size
        )
    }
}

private fun DrawScope.drawStarfield(w: Float, h: Float, phase: Float, alphaScale: Float) {
    val stars = listOf(
        Triple(0.12f, 0.14f, 2.2f), Triple(0.24f, 0.26f, 1.6f), Triple(0.38f, 0.10f, 2.0f),
        Triple(0.51f, 0.22f, 1.5f), Triple(0.64f, 0.12f, 2.4f), Triple(0.18f, 0.42f, 1.4f),
        Triple(0.31f, 0.36f, 1.8f), Triple(0.46f, 0.32f, 1.5f), Triple(0.72f, 0.34f, 1.7f),
        Triple(0.88f, 0.40f, 1.4f), Triple(0.08f, 0.28f, 1.6f), Triple(0.58f, 0.08f, 1.9f),
        Triple(0.92f, 0.16f, 1.5f), Triple(0.27f, 0.12f, 1.3f)
    )
    stars.forEachIndexed { idx, (fx, fy, r) ->
        val pulse = 0.45f + 0.55f * ((sin(phase + idx * 1.1f) + 1f) * 0.5f)
        drawCircle(
            color = Color(0xFFE0F2FE).copy(alpha = (pulse * alphaScale).coerceIn(0f, 1f)),
            radius = r.dp.toPx() * 0.55f,
            center = Offset(w * fx, h * fy)
        )
    }
}

private fun DrawScope.drawMoon(center: Offset, radius: Float) {
    // Outer soft lunar halo
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0x55BAE6FD), Color(0x18BAE6FD), Color.Transparent),
            center = center,
            radius = radius * 3.0f
        ),
        radius = radius * 3.0f,
        center = center
    )
    // Glowing moon disc
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFF8FAFC), Color(0xFFDBEAFE)),
            center = center - Offset(radius * 0.2f, radius * 0.2f),
            radius = radius * 1.2f
        ),
        radius = radius,
        center = center
    )
}

private fun DrawScope.drawSunGlow(center: Offset, radius: Float, rotationDeg: Float) {
    // Outer warm atmospheric corona
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0x66FDE68A), Color(0x28FBBF24), Color.Transparent),
            center = center,
            radius = radius * 1.55f
        ),
        radius = radius * 1.55f,
        center = center
    )
    // Subtle rotating sunbeams
    rotate(degrees = rotationDeg, pivot = center) {
        val rayCount = 8
        for (i in 0 until rayCount) {
            val angle = (i * (360f / rayCount)) * (PI / 180.0)
            val start = Offset(
                center.x + (radius * 0.35f * cos(angle)).toFloat(),
                center.y + (radius * 0.35f * sin(angle)).toFloat()
            )
            val end = Offset(
                center.x + (radius * 1.1f * cos(angle)).toFloat(),
                center.y + (radius * 1.1f * sin(angle)).toFloat()
            )
            drawLine(
                color = Color(0x2AFDE68A),
                start = start,
                end = end,
                strokeWidth = 6.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
    // Core sun orb
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xCCFEF9C3), Color(0x99FBBF24), Color.Transparent),
            center = center,
            radius = radius * 0.55f
        ),
        radius = radius * 0.55f,
        center = center
    )
}

private fun DrawScope.drawDriftingCloudBank(
    w: Float,
    h: Float,
    drift: Float,
    color: Color,
    yFraction: Float,
    scale: Float
) {
    val span = w * 1.6f
    val baseX = (drift * span) - (w * 0.3f)
    val baseY = h * yFraction
    val r = 28.dp.toPx() * scale

    // Draw two wrapped copies for seamless looping
    listOf(baseX, baseX - span).forEach { cx ->
        drawCircle(color = color, radius = r * 0.9f, center = Offset(cx - r * 1.1f, baseY + r * 0.2f))
        drawCircle(color = color, radius = r * 1.25f, center = Offset(cx, baseY - r * 0.15f))
        drawCircle(color = color, radius = r * 1.0f, center = Offset(cx + r * 1.15f, baseY + r * 0.15f))
        drawRoundRect(
            color = color,
            topLeft = Offset(cx - r * 1.85f, baseY),
            size = Size(r * 3.7f, r * 1.05f),
            cornerRadius = CornerRadius(r * 0.55f, r * 0.55f)
        )
    }
}

private fun DrawScope.drawRainStreaks(w: Float, h: Float, cycle: Float, count: Int, heavy: Boolean) {
    val strokeW = if (heavy) 2.dp.toPx() else 1.4.dp.toPx()
    val streakLen = if (heavy) 22.dp.toPx() else 15.dp.toPx()
    val angleDx = -streakLen * 0.22f

    for (i in 0 until count) {
        val seedX = ((i * 73) % 100) / 100f
        val seedY = ((i * 37) % 100) / 100f
        val speed = if (i % 3 == 0) 1.35f else 1.0f
        val yPos = ((seedY + cycle * speed) % 1f) * (h + streakLen) - streakLen
        val xPos = seedX * w
        val alpha = if (i % 2 == 0) 0.38f else 0.22f
        drawLine(
            color = Color(0xFFBAE6FD).copy(alpha = alpha),
            start = Offset(xPos, yPos),
            end = Offset(xPos + angleDx, yPos + streakLen),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawLightningFlash(w: Float, h: Float, phase: Float) {
    // Brief double-flash around phase 0.72..0.78
    val flashAlpha = when {
        phase in 0.72f..0.74f -> 0.45f
        phase in 0.755f..0.775f -> 0.28f
        else -> 0f
    }
    if (flashAlpha > 0f) {
        drawRect(color = Color(0xFFE0F2FE).copy(alpha = flashAlpha), size = size)
        val boltPath = Path().apply {
            moveTo(w * 0.68f, h * 0.08f)
            lineTo(w * 0.61f, h * 0.30f)
            lineTo(w * 0.67f, h * 0.32f)
            lineTo(w * 0.56f, h * 0.58f)
        }
        drawPath(
            path = boltPath,
            color = Color(0xFFFEF08A).copy(alpha = (flashAlpha * 1.9f).coerceAtMost(0.9f)),
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

private fun DrawScope.drawSnowflakes(w: Float, h: Float, slowDrift: Float, fastCycle: Float, count: Int) {
    for (i in 0 until count) {
        val seedX = ((i * 59) % 100) / 100f
        val seedY = ((i * 29) % 100) / 100f
        val yPos = ((seedY + slowDrift * (1.2f + (i % 3) * 0.4f)) % 1f) * h
        val sway = sin((fastCycle * 2f * PI + i).toDouble()).toFloat() * 10.dp.toPx()
        val xPos = (seedX * w + sway + w) % w
        val radius = (1.5f + (i % 3) * 1.1f).dp.toPx()
        drawCircle(
            color = Color(0xFFE0F2FE).copy(alpha = if (i % 2 == 0) 0.75f else 0.45f),
            radius = radius,
            center = Offset(xPos, yPos)
        )
    }
}

private fun DrawScope.drawMistBands(w: Float, h: Float, drift: Float) {
    for (i in 0..2) {
        val y = h * (0.28f + i * 0.22f)
        val offset = ((drift + i * 0.33f) % 1f) * w * 0.4f - w * 0.2f
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, Color(0x30E2E8F0), Color.Transparent),
                startX = offset,
                endX = offset + w
            ),
            topLeft = Offset(0f, y),
            size = Size(w, 26.dp.toPx()),
            cornerRadius = CornerRadius(13.dp.toPx())
        )
    }
}

private fun DrawScope.drawWindRibbons(w: Float, h: Float, cycle: Float) {
    for (i in 0..3) {
        val y = h * (0.20f + i * 0.18f)
        val startX = ((cycle + i * 0.27f) % 1f) * (w * 1.3f) - w * 0.3f
        val path = Path().apply {
            moveTo(startX, y)
            cubicTo(
                startX + w * 0.12f, y - 10.dp.toPx(),
                startX + w * 0.24f, y + 10.dp.toPx(),
                startX + w * 0.36f, y
            )
        }
        drawPath(
            path = path,
            color = Color(0x40E0F2FE),
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

/**
 * Multi-color, time-aware custom vector weather icon for Hero Card & Forecast tiles.
 */
@Composable
fun ColorfulWeatherIcon(
    condition: String,
    isDay: Boolean = true,
    size: Dp = 48.dp,
    modifier: Modifier = Modifier
) {
    val category = remember(condition) { getWeatherCategory(condition) }

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        fun drawSunBadge(cx: Float, cy: Float, r: Float) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFFDE047), Color(0xFFF59E0B)),
                    center = Offset(cx - r * 0.2f, cy - r * 0.2f),
                    radius = r * 1.2f
                ),
                radius = r,
                center = Offset(cx, cy)
            )
            for (i in 0 until 8) {
                val ang = i * (PI / 4.0)
                drawLine(
                    color = Color(0xFFFBBF24),
                    start = Offset(cx + (r * 1.22f * cos(ang)).toFloat(), cy + (r * 1.22f * sin(ang)).toFloat()),
                    end = Offset(cx + (r * 1.52f * cos(ang)).toFloat(), cy + (r * 1.52f * sin(ang)).toFloat()),
                    strokeWidth = (w * 0.055f).coerceAtLeast(1.5f),
                    cap = StrokeCap.Round
                )
            }
        }

        fun drawMoonBadge(cx: Float, cy: Float, r: Float) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFF8FAFC), Color(0xFF93C5FD)),
                    center = Offset(cx, cy),
                    radius = r * 1.15f
                ),
                radius = r,
                center = Offset(cx, cy)
            )
            // Small golden star beside moon
            drawCircle(color = Color(0xFFFDE047), radius = r * 0.16f, center = Offset(cx + r * 1.1f, cy - r * 0.6f))
            drawCircle(color = Color(0xFFBAE6FD), radius = r * 0.11f, center = Offset(cx - r * 1.0f, cy - r * 0.7f))
        }

        fun drawCloudShape(cx: Float, cy: Float, scale: Float, dark: Boolean = false) {
            val topColor = if (dark) Color(0xFF94A3B8) else Color(0xFFFFFFFF)
            val botColor = if (dark) Color(0xFF64748B) else Color(0xFFCBD5E1)
            val brush = Brush.verticalGradient(listOf(topColor, botColor), startY = cy - w * 0.25f * scale, endY = cy + w * 0.22f * scale)
            val r = w * 0.16f * scale
            drawCircle(brush = brush, radius = r * 0.85f, center = Offset(cx - r * 1.05f, cy + r * 0.18f))
            drawCircle(brush = brush, radius = r * 1.15f, center = Offset(cx - r * 0.1f, cy - r * 0.22f))
            drawCircle(brush = brush, radius = r * 0.9f, center = Offset(cx + r * 0.95f, cy + r * 0.12f))
            drawRoundRect(
                brush = brush,
                topLeft = Offset(cx - r * 1.75f, cy - r * 0.02f),
                size = Size(r * 3.5f, r * 1.02f),
                cornerRadius = CornerRadius(r * 0.52f, r * 0.52f)
            )
        }

        when (category) {
            "clear" -> {
                if (isDay) drawSunBadge(w * 0.5f, h * 0.5f, w * 0.24f)
                else drawMoonBadge(w * 0.5f, h * 0.5f, w * 0.26f)
            }
            "clouds_mixed" -> {
                if (isDay) drawSunBadge(w * 0.63f, h * 0.34f, w * 0.17f)
                else drawMoonBadge(w * 0.64f, h * 0.34f, w * 0.17f)
                drawCloudShape(w * 0.45f, h * 0.58f, scale = 1.05f)
            }
            "clouds_heavy" -> {
                drawCloudShape(w * 0.58f, h * 0.44f, scale = 0.85f, dark = true)
                drawCloudShape(w * 0.44f, h * 0.56f, scale = 1.05f, dark = false)
            }
            "drizzle", "rain", "heavy_rain" -> {
                drawCloudShape(w * 0.5f, h * 0.42f, scale = 1.05f, dark = category == "heavy_rain")
                val drops = if (category == "drizzle") 2 else 3
                val startX = w * 0.33f
                val step = w * 0.17f
                for (i in 0 until drops) {
                    val x = startX + i * step
                    drawLine(
                        color = Color(0xFF38BDF8),
                        start = Offset(x, h * 0.64f),
                        end = Offset(x - w * 0.05f, h * 0.82f),
                        strokeWidth = (w * 0.065f).coerceAtLeast(2f),
                        cap = StrokeCap.Round
                    )
                }
            }
            "thunder" -> {
                drawCloudShape(w * 0.5f, h * 0.38f, scale = 1.05f, dark = true)
                val bolt = Path().apply {
                    moveTo(w * 0.53f, h * 0.52f)
                    lineTo(w * 0.41f, h * 0.72f)
                    lineTo(w * 0.50f, h * 0.72f)
                    lineTo(w * 0.45f, h * 0.90f)
                    lineTo(w * 0.61f, h * 0.66f)
                    lineTo(w * 0.51f, h * 0.66f)
                    close()
                }
                drawPath(path = bolt, color = Color(0xFFFACC15))
            }
            "snow", "ice" -> {
                drawCloudShape(w * 0.5f, h * 0.42f, scale = 1.05f, dark = false)
                listOf(0.32f, 0.50f, 0.68f).forEachIndexed { i, fx ->
                    drawCircle(
                        color = Color(0xFFBAE6FD),
                        radius = w * 0.05f,
                        center = Offset(w * fx, h * (if (i == 1) 0.78f else 0.68f))
                    )
                }
            }
            "mist" -> {
                drawCloudShape(w * 0.5f, h * 0.42f, scale = 1.0f, dark = false)
                listOf(0.66f, 0.77f).forEach { fy ->
                    drawLine(
                        color = Color(0xFFCBD5E1),
                        start = Offset(w * 0.22f, h * fy),
                        end = Offset(w * 0.78f, h * fy),
                        strokeWidth = (w * 0.06f).coerceAtLeast(2f),
                        cap = StrokeCap.Round
                    )
                }
            }
            "wind" -> {
                listOf(0.36f, 0.52f, 0.68f).forEachIndexed { idx, fy ->
                    drawLine(
                        color = if (idx == 1) Color(0xFF38BDF8) else Color(0xFFE2E8F0),
                        start = Offset(w * 0.16f, h * fy),
                        end = Offset(w * (0.78f - idx * 0.08f), h * fy),
                        strokeWidth = (w * 0.065f).coerceAtLeast(2f),
                        cap = StrokeCap.Round
                    )
                }
            }
            else -> {
                drawCloudShape(w * 0.5f, h * 0.5f, scale = 1.05f, dark = false)
            }
        }
    }
}

@Composable
fun WeatherBackground(resId: Int?, modifier: Modifier = Modifier) {
    Crossfade(
        targetState = resId,
        modifier = modifier,
        animationSpec = tween(1500),
        label = "weather_fade"
    ) { targetResId ->
        if (targetResId != null) {
            LottieWeatherAnimation(targetResId, Modifier.fillMaxSize())
        }
    }
}

@Composable
fun LottieWeatherAnimation(resId: Int, modifier: Modifier = Modifier) {
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(resId))
    val progress by animateLottieCompositionAsState(
        composition,
        iterations = LottieConstants.IterateForever
    )

    LottieAnimation(
        composition = composition,
        progress = { progress },
        modifier = modifier
            .alpha(0.14f)
            .blur(radius = 7.dp),
        contentScale = ContentScale.Crop,
        alignment = androidx.compose.ui.Alignment.Center
    )
}
