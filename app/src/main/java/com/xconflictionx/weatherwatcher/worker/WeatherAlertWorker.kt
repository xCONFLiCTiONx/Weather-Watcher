package com.xconflictionx.weatherwatcher.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.xconflictionx.weatherwatcher.data.*
import com.xconflictionx.weatherwatcher.util.ConsoleManager
import com.xconflictionx.weatherwatcher.util.NotificationHelper
import kotlinx.coroutines.*
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

class WeatherAlertWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        val repository = WeatherRepository(applicationContext)
        val notificationHelper = NotificationHelper(applicationContext)
        
        repository.saveLastBackgroundSyncTime(System.currentTimeMillis())

        // 1. Every check starts with a Location Refresh
        try {
            val newLocation = repository.refreshLocationFromGps()
            if (newLocation != null && repository.isLocationUpdatesEnabled()) {
                // User has traveled to a new area
                notificationHelper.showNotification(
                    title = "📍 Tracking active",
                    message = "Location updated to $newLocation. Monitoring local hazards.",
                    channelId = NotificationHelper.CHANNEL_LOCATION_ID,
                    notificationId = NotificationHelper.LOCATION_NOTIFICATION_ID
                )
            }
        } catch (e: Exception) {
            ConsoleManager.logError("WeatherAlertWorker", "Background location tracking failed", e)
        }

        // 2. Parallel Background Fetch
        val (currentWeather, periods, dailyPeriods) = coroutineScope {
            val weatherDef = async { repository.fetchCurrentWeather() }
            val forecastDef = async { repository.fetchForecast() }
            val dailyDef = async { repository.fetchDailyForecast() }
            Triple(weatherDef.await(), forecastDef.await(), dailyDef.await())
        }

        // Update cache
        if (periods != null) {
            repository.saveLastHourlyForecast(periods.take(24))
        }
        if (dailyPeriods != null) {
            repository.saveLastDailyForecast(dailyPeriods)
        }

        // 3. Condition Change Detection
        if (currentWeather != null) {
            // If Track is ON, check for condition changes and notify
            if (repository.isTrackWeatherEnabled()) {
                val lastWeather = repository.getLastWeather()
                if (lastWeather != null && currentWeather.condition != lastWeather.condition) {
                    val condition = currentWeather.condition
                    val verb = if (condition.contains("Showers", true) || 
                                 condition.contains("Thunderstorms", true) ||
                                 condition.contains("Clouds", true)) "are" else "is"
                    
                    notificationHelper.showNotification(
                        title = "Weather Update",
                        message = "Current conditions: $condition $verb currently in progress.",
                        channelId = NotificationHelper.CHANNEL_CONDITION_ID,
                        notificationId = NotificationHelper.CONDITION_UPDATE_ID
                    )
                }
            }
            // Always update cache to keep the dashboard fresh in the background
            repository.saveLastWeather(currentWeather)
        }

        // 4. Proactive Rain Detection (Now with Fallback for Forecast Lag)
        if (repository.isRainAlertEnabled()) {
            try {
                // Priority 1: NWS Hourly Forecast (gives us timing)
                val nextRain = periods?.firstOrNull { 
                    val prob = it.probabilityOfPrecipitation?.value ?: 0
                    val isRain = it.shortForecast?.contains("Rain", ignoreCase = true) == true ||
                                 it.shortForecast?.contains("Showers", ignoreCase = true) == true ||
                                 it.shortForecast?.contains("Drizzle", ignoreCase = true) == true ||
                                 it.shortForecast?.contains("Thunderstorm", ignoreCase = true) == true ||
                                 it.shortForecast?.contains("Precipitation", ignoreCase = true) == true ||
                                 it.shortForecast?.contains("Sleet", ignoreCase = true) == true ||
                                 it.shortForecast?.contains("Snow", ignoreCase = true) == true
                    
                    val endTime = ZonedDateTime.parse(it.endTime)
                    prob > 20 && isRain && endTime.isAfter(ZonedDateTime.now())
                }

                if (nextRain != null) {
                    val startTime = ZonedDateTime.parse(nextRain.startTime)
                    val now = ZonedDateTime.now()
                    val diffMinutes = java.time.Duration.between(now, startTime).toMinutes()

                    // Window: Starts within next 75 mins OR started within last 60 mins (expanded window)
                    if (diffMinutes in -60..75) {
                        if (repository.shouldNotifyForRainPeriod(nextRain.startTime)) {
                            val justStarted = diffMinutes < 0
                            val timeLabel = startTime.format(DateTimeFormatter.ofPattern("h:mm a"))
                            val intensity = nextRain.shortForecast ?: "Rain"
                            val title = if (justStarted) "🌧️ Rain has started" else "🌧️ Rain starting at $timeLabel"
                            
                            val verb = if (intensity.contains("Showers", true) || 
                                         intensity.contains("Thunderstorms", true) ||
                                         intensity.contains("Clouds", true)) "are" else "is"
                            
                            val message = if (justStarted) {
                                "$intensity $verb currently in progress. Expected start was around $timeLabel."
                            } else {
                                "$intensity $verb forecasted. Current probability is ${nextRain.probabilityOfPrecipitation?.value}%."
                            }
                            
                            notificationHelper.showNotification(
                                title = title,
                                message = message,
                                channelId = NotificationHelper.CHANNEL_RAIN_ID,
                                notificationId = NotificationHelper.RAIN_NOTIFICATION_ID
                            )
                        }

                        // Update stop time to maintain cooldown
                        try {
                            val stopTime = ZonedDateTime.parse(nextRain.endTime).toInstant().toEpochMilli()
                            repository.saveLastRainStopTime(stopTime)
                        } catch (e: Exception) {
                            repository.saveLastRainStopTime(System.currentTimeMillis() + 3600000)
                        }
                    }
                } else if (currentWeather != null) {
                    // Priority 2: Current Condition Fallback (if NWS forecast misses it)
                    val cat = com.xconflictionx.weatherwatcher.ui.getWeatherCategory(currentWeather.condition)
                    if (cat == "rain" || cat == "heavy_rain" || cat == "thunder" || cat == "drizzle") {
                        if (repository.shouldNotifyForRainPeriod("current_fallback_${currentWeather.condition}")) {
                            notificationHelper.showNotification(
                                title = "🌧️ Precipitation detected",
                                message = "Current conditions: ${currentWeather.condition}. Rain has started unexpectedly.",
                                channelId = NotificationHelper.CHANNEL_RAIN_ID,
                                notificationId = NotificationHelper.RAIN_NOTIFICATION_ID
                            )
                            // Use +1 hour as a safe default stop time for cooldown
                            repository.saveLastRainStopTime(System.currentTimeMillis() + 3600000)
                        }
                    }
                }
            } catch (e: Exception) {
                ConsoleManager.logError("WeatherAlertWorker", "Rain processing failed", e)
            }
        }

        // 4b. Proactive Freezing Temperature Warning (32°F or below in 7-day outlook)
        if (repository.isFreezeAlertEnabled() && !dailyPeriods.isNullOrEmpty()) {
            try {
                val freezingPeriods = dailyPeriods.filter { it.isFreezing() }
                if (freezingPeriods.isNotEmpty()) {
                    val freezeDates = freezingPeriods.mapNotNull {
                        try {
                            ZonedDateTime.parse(it.startTime).toLocalDate()
                        } catch (_: Exception) {
                            null
                        }
                    }
                    if (repository.shouldNotifyForFreeze(freezeDates)) {
                        val first = freezingPeriods.first()
                        val firstDate = try {
                            ZonedDateTime.parse(first.startTime).toLocalDate()
                        } catch (_: Exception) {
                            null
                        }
                        val dayName = first.name ?: "Upcoming Day"
                        val lowTemp = first.temperature?.toString() ?: "--"
                        val matchingHigh = if (firstDate != null) {
                            dailyPeriods.firstOrNull {
                                it.isDaytime == true && try {
                                    ZonedDateTime.parse(it.startTime).toLocalDate() == firstDate
                                } catch (_: Exception) {
                                    false
                                }
                            }?.temperature?.toString()
                        } else null

                        val timeRange = try {
                            val start = ZonedDateTime.parse(first.startTime).format(DateTimeFormatter.ofPattern("h a"))
                            val end = ZonedDateTime.parse(first.endTime).format(DateTimeFormatter.ofPattern("h a"))
                            "$start - $end"
                        } catch (_: Exception) {
                            "overnight"
                        }

                        val highPart = if (matchingHigh != null) " | High: $matchingHigh°" else ""
                        val extraNights = if (freezingPeriods.size > 1) {
                            "\n${freezingPeriods.size} freezing nights in the 7-day outlook."
                        } else ""

                        notificationHelper.showNotification(
                            title = "❄️ Freezing Temperatures Warning",
                            message = "Freezing temperatures expected for $dayName!\nLow: $lowTemp°$highPart\nTime: $timeRange$extraNights",
                            channelId = NotificationHelper.CHANNEL_FREEZE_ID,
                            isEmergency = true,
                            notificationId = NotificationHelper.FREEZE_NOTIFICATION_ID
                        )
                    }
                }
            } catch (e: Exception) {
                ConsoleManager.logError("WeatherAlertWorker", "Freezing alert processing failed", e)
            }
        }

        // 5. Consolidated Alerts (Regional & Infrastructure)
        try {
            val nwsAlerts = repository.fetchAlerts()
            // Update cache so UI can react (only if we got a successful fetch)
            if (nwsAlerts != null) {
                repository.saveLastAlerts(nwsAlerts)
            }

            val localAlerts = if (repository.isInfrastructureAlertsEnabled()) {
                repository.fetchInfrastructureAlerts()
            } else emptyList()

            val combined = mutableListOf<WeatherEvent>()
            if (nwsAlerts != null) combined.addAll(nwsAlerts)
            if (localAlerts != null) combined.addAll(localAlerts)

            combined.forEach { event ->
                if (repository.shouldNotifyForNwsAlert(event)) {
                    val summary = event.description?.split("\n")?.firstOrNull() ?: "View details in app."
                    val isLocal = event.id.contains("infra", true)
                    
                    // Logic: NWS events use severity; Local events are always info
                    val isEmergency = if (isLocal) false else {
                        event.severity.lowercase() == "extreme" || 
                        event.severity.lowercase() == "severe" ||
                        event.title.contains("Danger", true) ||
                        event.title.contains("Emergency", true)
                    }

                    notificationHelper.showNotification(
                        title = "${if (isLocal) "📍" else "⚠️"} ${event.title}",
                        message = "$summary\n\nSource: ${if (isLocal) "Local Community" else "NWS"}",
                        channelId = if (isLocal) NotificationHelper.CHANNEL_LOCAL_ID else NotificationHelper.CHANNEL_SEVERE_ID,
                        isEmergency = isEmergency,
                        notificationId = NotificationHelper.ALERT_BASE_ID + Math.abs(event.title.hashCode())
                    )
                }
            }
        } catch (e: Exception) {
            ConsoleManager.logError("WeatherAlertWorker", "Alerts processing failed", e)
        }

        return Result.success()
    }
}
