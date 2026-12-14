package com.xconflictionx.weatherwatcher.storm.notifications

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.xconflictionx.weatherwatcher.MainActivity
import com.xconflictionx.weatherwatcher.R
import com.xconflictionx.weatherwatcher.storm.data.AlertLogEntry
import com.xconflictionx.weatherwatcher.storm.data.LocationAssessment
import com.xconflictionx.weatherwatcher.storm.data.StormDatabase
import com.xconflictionx.weatherwatcher.util.NotificationHelper
import java.util.concurrent.ConcurrentHashMap

/**
 * Unified Storm Tracker notification dispatcher that routes each threat tier
 * to its own dedicated Android NotificationChannel (managed by NotificationHelper)
 * and enforces both in-app notification controls and Android system channel controls.
 */
class StormNotificationManager(
    private val context: Context,
    private val db: StormDatabase,
    private val notificationHelper: NotificationHelper = NotificationHelper(context)
) {
    companion object {
        const val MONITOR_NOTIFICATION_ID = NotificationHelper.MONITOR_NOTIFICATION_ID
    }

    // locId -> highest tier already notified for the current storm episode
    private val notifiedTier = ConcurrentHashMap<String, Int>()

    init {
        notificationHelper.createNotificationChannels()
    }

    fun channelForTier(tier: Int): String = when {
        tier >= 3 -> NotificationHelper.CHANNEL_STORM_EMERGENCY
        tier == 2 -> NotificationHelper.CHANNEL_STORM_WARNING
        else -> NotificationHelper.CHANNEL_STORM_WATCH
    }

    fun buildMonitorNotification(statusTitle: String, statusSubtitle: String): Notification {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(NotificationHelper.EXTRA_OPEN_ROUTE, "storm_tracker")
        }
        val pi = PendingIntent.getActivity(
            context,
            MONITOR_NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, NotificationHelper.CHANNEL_STORM_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_storm)
            .setContentTitle(statusTitle)
            .setContentText(statusSubtitle)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pi)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    /**
     * Zero-spam rule: sends ONE clean notification per storm episode, and only notifies again
     * if the threat escalates to a higher tier (resets automatically once back to Tier 0 All Clear).
     * Respects both Storm Tracker's minimum tier setting AND Weather Watcher's unified notification controls.
     */
    fun maybeDispatchAssessment(assessment: LocationAssessment, source: String = "live"): AlertLogEntry? {
        val settings = db.getSettings()
        val tier = assessment.tier
        val locId = assessment.locationId

        if (source == "live" && assessment.isSilentCloseWatch && tier <= 1) {
            return null
        }

        if (tier < settings.minAlertTier && source == "live") {
            if (tier == 0) notifiedTier.remove(locId)
            return null
        }

        if (source == "live") {
            val prevTier = notifiedTier[locId]
            if (prevTier != null && tier <= prevTier) {
                return null
            }
            notifiedTier[locId] = tier
        }

        val prefix = if (source == "drill") "[DRILL] " else ""
        val title = "$prefix${assessment.badge} — ${assessment.locationName}"
        val body = assessment.reasons.firstOrNull() ?: assessment.statusLabel
        val action = assessment.shelterAdvice
        val eventKey = "$source:$locId:t$tier"

        val entry = db.recordAlert(
            eventKey = eventKey,
            locationId = locId,
            locationName = assessment.locationName,
            tier = tier,
            title = title,
            body = body,
            actionText = action,
            source = source
        )

        val channelId = channelForTier(tier)
        if (!notificationHelper.isChannelAllowedInApp(channelId)) {
            return entry
        }

        // Single notification ID per location so updates never stack duplicates
        postSystemNotification(
            id = (locId.hashCode() and 0x7FFFFFFF) + NotificationHelper.STORM_ALERT_BASE_ID,
            channelId = channelId,
            title = title,
            body = "$body\n\n$action",
            isEmergency = tier >= 2
        )
        return entry
    }

    fun sendTestNotification(channelId: String = NotificationHelper.CHANNEL_STORM_WARNING): Boolean {
        val channelName = NotificationHelper.ALL_CHANNELS.firstOrNull { it.id == channelId }?.name ?: "Storm Alerts"
        return postSystemNotification(
            id = NotificationHelper.TEST_NOTIFICATION_ID,
            channelId = channelId,
            title = "Weather Watcher · Test Alert",
            body = "Notifications are active for \"$channelName\". You can customize sound & vibration in Phone Notification Settings.",
            isEmergency = true
        )
    }

    private fun postSystemNotification(
        id: Int,
        channelId: String,
        title: String,
        body: String,
        isEmergency: Boolean
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                return false
            }
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(NotificationHelper.EXTRA_OPEN_ROUTE, "storm_tracker")
        }
        val pi = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_storm)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(if (isEmergency) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STATUS)
            .setPriority(if (isEmergency) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)

        return try {
            NotificationManagerCompat.from(context).notify(id, builder.build())
            true
        } catch (_: Exception) {
            false
        }
    }
}
