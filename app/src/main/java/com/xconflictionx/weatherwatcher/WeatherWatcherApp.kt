package com.xconflictionx.weatherwatcher

import android.app.Application
import com.xconflictionx.weatherwatcher.data.WeatherRepository
import com.xconflictionx.weatherwatcher.storm.data.MonitoredLocation
import com.xconflictionx.weatherwatcher.storm.data.StormDatabase
import com.xconflictionx.weatherwatcher.storm.engine.StormCollectors
import com.xconflictionx.weatherwatcher.storm.engine.StormEngine
import com.xconflictionx.weatherwatcher.storm.notifications.StormNotificationManager
import com.xconflictionx.weatherwatcher.storm.service.LiveLocationTracker
import com.xconflictionx.weatherwatcher.storm.service.StormCheckWorker
import com.xconflictionx.weatherwatcher.util.NotificationHelper

class WeatherWatcherApp : Application() {
    lateinit var notificationHelper: NotificationHelper
        private set
    lateinit var stormDb: StormDatabase
        private set
    lateinit var stormNotifier: StormNotificationManager
        private set
    lateinit var stormEngine: StormEngine
        private set
    lateinit var stormLocationTracker: LiveLocationTracker
        private set

    override fun onCreate() {
        super.onCreate()
        // Register all Weather Watcher + Storm Tracker notification channel groups & channels immediately
        // so the user has full control in Phone Notification Settings out of the gate.
        notificationHelper = NotificationHelper(this)

        stormDb = StormDatabase(this)
        seedStormLocationFromWeatherWatcher()

        stormNotifier = StormNotificationManager(this, stormDb, notificationHelper)
        stormEngine = StormEngine(stormDb, stormNotifier)
        stormLocationTracker = LiveLocationTracker(this, stormEngine)
        StormCheckWorker.schedule(this)
    }

    /**
     * If Storm Tracker has no saved locations yet, seed it with Weather Watcher's
     * currently saved coordinates so radar & threat analysis work right away.
     */
    private fun seedStormLocationFromWeatherWatcher() {
        try {
            if (stormDb.listLocations().isNotEmpty()) return
            val repo = WeatherRepository(this)
            val coords = repo.getCoordinates() ?: return
            val parts = coords.split(",").mapNotNull { it.trim().toDoubleOrNull() }
            if (parts.size != 2) return
            val lat = parts[0]
            val lon = parts[1]
            val name = repo.getDisplayName().ifBlank { "My Location" }
            val nearest = StormCollectors.nearestRadars(lat, lon, 1).firstOrNull()
            stormDb.upsertLocation(
                MonitoredLocation(
                    id = "ww-primary",
                    name = name,
                    lat = lat,
                    lon = lon,
                    shelterType = "house",
                    primaryRadar = nearest?.id ?: "KSGF",
                    isPrimary = true,
                    enabled = true
                )
            )
        } catch (_: Exception) {
        }
    }
}
