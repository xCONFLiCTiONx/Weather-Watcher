package com.xconflictionx.weatherwatcher.util

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.xconflictionx.weatherwatcher.MainActivity
import com.xconflictionx.weatherwatcher.R

data class NotificationChannelMeta(
    val id: String,
    val groupId: String,
    val name: String,
    val description: String,
    val importance: Int,
    val isOngoingService: Boolean = false
)

class NotificationHelper(private val context: Context) {

    private val prefs: SharedPreferences by lazy {
        context.getSharedPreferences("weather_prefs", Context.MODE_PRIVATE)
    }

    companion object {
        const val EXTRA_OPEN_ROUTE = "open_route"

        // Channel Groups (visible in Android Phone Notification Settings)
        const val GROUP_WEATHER_WATCHER = "group_weather_watcher"
        const val GROUP_STORM_TRACKER = "group_storm_tracker"

        // Weather Watcher Channels
        const val CHANNEL_SEVERE_ID = "severe_alerts"
        const val CHANNEL_SEVERE_NAME = "NWS Weather Hazards"

        const val CHANNEL_RAIN_ID = "rain_notices"
        const val CHANNEL_RAIN_NAME = "Rain & Precipitation Alerts"

        const val CHANNEL_FREEZE_ID = "freeze_alerts"
        const val CHANNEL_FREEZE_NAME = "Freezing Temperature Alerts"

        const val CHANNEL_DAILY_ID = "daily_briefing"
        const val CHANNEL_DAILY_NAME = "Daily Weather Summary"

        const val CHANNEL_CONDITION_ID = "weather_changes"
        const val CHANNEL_CONDITION_NAME = "Weather Condition Changes"

        const val CHANNEL_LOCAL_ID = "local_community"
        const val CHANNEL_LOCAL_NAME = "Local Community & Infrastructure"

        const val CHANNEL_LOCATION_ID = "location_updates"
        const val CHANNEL_LOCATION_NAME = "Location Change Updates"

        const val CHANNEL_GENERAL_ID = "general_info"
        const val CHANNEL_GENERAL_NAME = "System & Service Confirmations"

        // Storm Tracker Channels
        const val CHANNEL_STORM_WATCH = "storm_tier_watch"
        const val CHANNEL_STORM_WATCH_NAME = "Storm Watch & Advisories (Tier 1)"

        const val CHANNEL_STORM_WARNING = "storm_tier_warning"
        const val CHANNEL_STORM_WARNING_NAME = "Approaching Severe / RV Alerts (Tier 2)"

        const val CHANNEL_STORM_EMERGENCY = "storm_tier_emergency"
        const val CHANNEL_STORM_EMERGENCY_NAME = "Take Shelter / Tornado Emergency (Tier 3–4)"

        const val CHANNEL_STORM_MONITOR = "storm_monitor_service"
        const val CHANNEL_STORM_MONITOR_NAME = "24/7 Storm Monitor (Ongoing Status)"

        // Notification IDs
        const val RAIN_NOTIFICATION_ID = 555
        const val FREEZE_NOTIFICATION_ID = 666
        const val LOCATION_NOTIFICATION_ID = 777
        const val DAILY_REPORT_ID = 101
        const val CONDITION_UPDATE_ID = 102
        const val MONITOR_NOTIFICATION_ID = 1001
        const val ALERT_BASE_ID = 2000
        const val STORM_ALERT_BASE_ID = 5000
        const val TEST_NOTIFICATION_ID = 9999

        // Preference keys
        const val PREF_MASTER_NOTIFICATIONS = "notifications_master_enabled"
        private const val PREF_CHANNEL_PREFIX = "notif_channel_enabled_"

        private val LEGACY_CHANNELS = listOf(
            "xstorm_tier1_watch",
            "xstorm_tier2_prepare",
            "xstorm_tier3_shelter",
            "xstorm_tier4_extreme",
            "xstorm_alerts_standard_v2",
            "xstorm_monitor_service"
        )

        val ALL_CHANNELS: List<NotificationChannelMeta> = listOf(
            // Weather Watcher Group
            NotificationChannelMeta(
                id = CHANNEL_SEVERE_ID,
                groupId = GROUP_WEATHER_WATCHER,
                name = CHANNEL_SEVERE_NAME,
                description = "Official NWS severe weather warnings, watches, and advisories.",
                importance = NotificationManager.IMPORTANCE_HIGH
            ),
            NotificationChannelMeta(
                id = CHANNEL_RAIN_ID,
                groupId = GROUP_WEATHER_WATCHER,
                name = CHANNEL_RAIN_NAME,
                description = "Proactive alerts for upcoming or starting rain, showers, or snow.",
                importance = NotificationManager.IMPORTANCE_DEFAULT
            ),
            NotificationChannelMeta(
                id = CHANNEL_FREEZE_ID,
                groupId = GROUP_WEATHER_WATCHER,
                name = CHANNEL_FREEZE_NAME,
                description = "At most one alert per cold spell (24h cooldown) when lows drop to 32°F or below.",
                importance = NotificationManager.IMPORTANCE_HIGH
            ),
            NotificationChannelMeta(
                id = CHANNEL_DAILY_ID,
                groupId = GROUP_WEATHER_WATCHER,
                name = CHANNEL_DAILY_NAME,
                description = "Scheduled daily weather, air quality, rain, and hazard briefing.",
                importance = NotificationManager.IMPORTANCE_DEFAULT
            ),
            NotificationChannelMeta(
                id = CHANNEL_CONDITION_ID,
                groupId = GROUP_WEATHER_WATCHER,
                name = CHANNEL_CONDITION_NAME,
                description = "Notifications when tracked current weather conditions change.",
                importance = NotificationManager.IMPORTANCE_LOW
            ),
            NotificationChannelMeta(
                id = CHANNEL_LOCAL_ID,
                groupId = GROUP_WEATHER_WATCHER,
                name = CHANNEL_LOCAL_NAME,
                description = "Updates from local municipal feeds, roads, and utility infrastructure.",
                importance = NotificationManager.IMPORTANCE_DEFAULT
            ),
            NotificationChannelMeta(
                id = CHANNEL_LOCATION_ID,
                groupId = GROUP_WEATHER_WATCHER,
                name = CHANNEL_LOCATION_NAME,
                description = "Notifications when your monitored location changes during travel.",
                importance = NotificationManager.IMPORTANCE_LOW
            ),
            NotificationChannelMeta(
                id = CHANNEL_GENERAL_ID,
                groupId = GROUP_WEATHER_WATCHER,
                name = CHANNEL_GENERAL_NAME,
                description = "Non-critical system notes and monitoring confirmation messages.",
                importance = NotificationManager.IMPORTANCE_LOW
            ),
            // Storm Tracker Group
            NotificationChannelMeta(
                id = CHANNEL_STORM_EMERGENCY,
                groupId = GROUP_STORM_TRACKER,
                name = CHANNEL_STORM_EMERGENCY_NAME,
                description = "Immediate life-threatening tornado warnings and take-shelter alerts (Tier 3–4).",
                importance = NotificationManager.IMPORTANCE_HIGH
            ),
            NotificationChannelMeta(
                id = CHANNEL_STORM_WARNING,
                groupId = GROUP_STORM_TRACKER,
                name = CHANNEL_STORM_WARNING_NAME,
                description = "Approaching severe thunderstorms, hail, or RV shelter alerts (Tier 2).",
                importance = NotificationManager.IMPORTANCE_HIGH
            ),
            NotificationChannelMeta(
                id = CHANNEL_STORM_WATCH,
                groupId = GROUP_STORM_TRACKER,
                name = CHANNEL_STORM_WATCH_NAME,
                description = "Regional storm watches, mesoscale discussions, and early advisories (Tier 1).",
                importance = NotificationManager.IMPORTANCE_DEFAULT
            ),
            NotificationChannelMeta(
                id = CHANNEL_STORM_MONITOR,
                groupId = GROUP_STORM_TRACKER,
                name = CHANNEL_STORM_MONITOR_NAME,
                description = "Silent persistent status bar indicator while 24/7 storm monitoring is active.",
                importance = NotificationManager.IMPORTANCE_LOW,
                isOngoingService = true
            )
        )
    }

    init {
        createNotificationChannels()
    }

    fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            // Clean up any legacy channels from older builds
            for (oldId in LEGACY_CHANNELS) {
                try {
                    nm.deleteNotificationChannel(oldId)
                } catch (_: Exception) {
                }
            }

            // Register clear channel groups for Android's Notification Settings UI
            val groups = listOf(
                NotificationChannelGroup(GROUP_WEATHER_WATCHER, "Weather Watcher"),
                NotificationChannelGroup(GROUP_STORM_TRACKER, "Storm Tracker & Radar")
            )
            nm.createNotificationChannelGroups(groups)

            // Register every granular channel so user has full control in Phone Settings immediately
            val channels = ALL_CHANNELS.map { meta ->
                NotificationChannel(meta.id, meta.name, meta.importance).apply {
                    group = meta.groupId
                    description = meta.description
                    if (meta.isOngoingService) {
                        setShowBadge(false)
                    }
                    if (meta.id == CHANNEL_STORM_EMERGENCY || meta.id == CHANNEL_STORM_WARNING || meta.id == CHANNEL_SEVERE_ID) {
                        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    }
                }
            }
            nm.createNotificationChannels(channels)
        }
    }

    // --- In-App Notification Control State ---

    fun isMasterNotificationsEnabled(): Boolean =
        prefs.getBoolean(PREF_MASTER_NOTIFICATIONS, true)

    fun setMasterNotificationsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(PREF_MASTER_NOTIFICATIONS, enabled).apply()
    }

    /**
     * Checks whether a specific channel is allowed by the user's in-app settings.
     * Bridges cleanly with existing WeatherRepository keys so there are never duplicate/conflicting toggles.
     */
    fun isChannelEnabledInApp(channelId: String): Boolean {
        return when (channelId) {
            CHANNEL_RAIN_ID -> prefs.getBoolean("rain_alerts_enabled", true)
            CHANNEL_FREEZE_ID -> prefs.getBoolean("freeze_alerts_enabled", true)
            CHANNEL_DAILY_ID -> prefs.getBoolean("daily_report_enabled", true)
            CHANNEL_CONDITION_ID -> prefs.getBoolean("track_weather_enabled", false)
            CHANNEL_LOCAL_ID -> prefs.getBoolean("infrastructure_alerts_enabled", true)
            CHANNEL_LOCATION_ID -> prefs.getBoolean("location_updates_enabled", true)
            else -> prefs.getBoolean("$PREF_CHANNEL_PREFIX$channelId", true)
        }
    }

    fun setChannelEnabledInApp(channelId: String, enabled: Boolean) {
        val editor = prefs.edit()
        when (channelId) {
            CHANNEL_RAIN_ID -> editor.putBoolean("rain_alerts_enabled", enabled)
            CHANNEL_FREEZE_ID -> editor.putBoolean("freeze_alerts_enabled", enabled)
            CHANNEL_DAILY_ID -> editor.putBoolean("daily_report_enabled", enabled)
            CHANNEL_CONDITION_ID -> editor.putBoolean("track_weather_enabled", enabled)
            CHANNEL_LOCAL_ID -> editor.putBoolean("infrastructure_alerts_enabled", enabled)
            CHANNEL_LOCATION_ID -> editor.putBoolean("location_updates_enabled", enabled)
            else -> editor.putBoolean("$PREF_CHANNEL_PREFIX$channelId", enabled)
        }
        editor.apply()
    }

    fun isChannelAllowedInApp(channelId: String): Boolean {
        if (channelId == CHANNEL_STORM_MONITOR) return true
        return isMasterNotificationsEnabled() && isChannelEnabledInApp(channelId)
    }

    // --- Phone System Notification Settings Inspection & Intents ---

    fun areNotificationsEnabledInSystem(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun isChannelEnabledInSystem(channelId: String): Boolean {
        if (!areNotificationsEnabledInSystem()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = nm.getNotificationChannel(channelId) ?: return true
            return ch.importance != NotificationManager.IMPORTANCE_NONE
        }
        return true
    }

    fun getAllSystemChannelStates(): Map<String, Boolean> {
        return ALL_CHANNELS.associate { it.id to isChannelEnabledInSystem(it.id) }
    }

    fun getAllInAppChannelStates(): Map<String, Boolean> {
        return ALL_CHANNELS.associate { it.id to isChannelEnabledInApp(it.id) }
    }

    fun openAppNotificationSettings(activityContext: Context = context) {
        try {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activityContext.startActivity(intent)
        } catch (e: Exception) {
            ConsoleManager.logError("NotificationHelper", "Failed to open app notification settings", e)
        }
    }

    fun openChannelNotificationSettings(activityContext: Context = context, channelId: String) {
        try {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            activityContext.startActivity(intent)
        } catch (e: Exception) {
            ConsoleManager.logError("NotificationHelper", "Failed to open channel notification settings", e)
            openAppNotificationSettings(activityContext)
        }
    }

    // --- Posting Notifications ---

    fun showNotification(
        title: String,
        message: String,
        channelId: String,
        isEmergency: Boolean = false,
        iconRes: Int? = null,
        notificationId: Int? = null,
        openRoute: String? = null,
        bypassInAppFilter: Boolean = false
    ): Boolean {
        if (!bypassInAppFilter && !isChannelAllowedInApp(channelId)) {
            return false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                return false
            }
        }

        val priority = if (isEmergency) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT
        val finalIcon = iconRes ?: if (isEmergency) {
            R.drawable.ic_stat_storm
        } else {
            android.R.drawable.ic_dialog_info
        }

        val id = notificationId ?: System.currentTimeMillis().toInt()
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (!openRoute.isNullOrBlank()) {
                putExtra(EXTRA_OPEN_ROUTE, openRoute)
            }
        }
        val pendingIntent: PendingIntent = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(finalIcon)
            .setContentTitle(title)
            .setPriority(priority)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        if (message.isNotBlank()) {
            builder.setContentText(message)
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(message))
        }

        return try {
            NotificationManagerCompat.from(context).notify(id, builder.build())
            true
        } catch (e: SecurityException) {
            ConsoleManager.logError("NotificationHelper", "Notification permission missing", e)
            false
        } catch (e: Exception) {
            ConsoleManager.logError("NotificationHelper", "Failed to show notification", e)
            false
        }
    }
}
