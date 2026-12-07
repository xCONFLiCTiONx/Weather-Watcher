package com.xconflictionx.weatherwatcher.storm.service

import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import com.xconflictionx.weatherwatcher.WeatherWatcherApp
import com.xconflictionx.weatherwatcher.storm.notifications.StormNotificationManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * Foreground service for 24/7 live severe weather monitoring & accurate GPS tracking
 * even when the screen is off.
 */
class StormMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, StormMonitorService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, StormMonitorService::class.java))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val app = application as WeatherWatcherApp
        val notif = app.stormNotifier.buildMonitorNotification(
            "Weather Watcher · Storm Monitor",
            "Monitoring NOAA/NWS & NEXRAD directly"
        )

        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (app.stormLocationTracker.hasAnyLocationPermission()) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            }
        } else 0

        ServiceCompat.startForeground(
            this,
            StormNotificationManager.MONITOR_NOTIFICATION_ID,
            notif,
            fgType
        )

        app.stormEngine.startLoop()
        if (app.stormDb.getSettings().followGpsEnabled && app.stormLocationTracker.hasAnyLocationPermission()) {
            app.stormLocationTracker.start()
        }

        scope.launch {
            val fmt = DateTimeFormatter.ofPattern("h:mm a").withZone(ZoneId.systemDefault())
            app.stormEngine.state.collectLatest { st ->
                val primary = st.assessments.firstOrNull()
                val title = if (primary != null) {
                    "Storm Monitor · ${primary.badge}"
                } else {
                    "Storm Monitor · Live Radar"
                }
                val timeStr = st.updatedAtIso?.let {
                    try { fmt.format(java.time.Instant.parse(it)) } catch (_: Exception) { "" }
                } ?: ""
                val gpsTag = if (app.stormLocationTracker.gpsStatus.value.active) " · GPS" else ""
                val sub = if (primary != null) {
                    "${primary.locationName} · ${st.health.activeAlerts} alerts$gpsTag${if (timeStr.isNotEmpty()) " · $timeStr" else ""}"
                } else {
                    "Waiting for GPS lock or saved location"
                }
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(
                    StormNotificationManager.MONITOR_NOTIFICATION_ID,
                    app.stormNotifier.buildMonitorNotification(title, sub)
                )
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as WeatherWatcherApp
        if (app.stormDb.getSettings().followGpsEnabled && app.stormLocationTracker.hasAnyLocationPermission()) {
            app.stormLocationTracker.start()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        val app = application as WeatherWatcherApp
        app.stormLocationTracker.stop()
        scope.cancel()
        super.onDestroy()
    }
}

class StormCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? WeatherWatcherApp ?: return Result.failure()
        return try {
            app.stormEngine.pollOnceNow(dispatchNotifications = true)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "xstorm_periodic_check"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<StormCheckWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val app = context.applicationContext as? WeatherWatcherApp ?: return
            StormCheckWorker.schedule(context)
            if (app.stormDb.getSettings().backgroundMonitorEnabled) {
                try {
                    StormMonitorService.start(context)
                } catch (_: Exception) {
                }
            }
        }
    }
}
