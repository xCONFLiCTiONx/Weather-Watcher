package com.xconflictionx.weatherwatcher.storm.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import androidx.core.content.ContextCompat
import com.xconflictionx.weatherwatcher.storm.data.MonitoredLocation
import com.xconflictionx.weatherwatcher.storm.engine.GeoMath
import com.xconflictionx.weatherwatcher.storm.engine.StormCollectors
import com.xconflictionx.weatherwatcher.storm.engine.StormEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class GpsStatus(
    val active: Boolean = false,
    val hasFinePermission: Boolean = false,
    val hasBackgroundPermission: Boolean = false,
    val lat: Double? = null,
    val lon: Double? = null,
    val accuracyMeters: Float? = null,
    val provider: String? = null,
    val lastFixMs: Long? = null
)

/**
 * Continuous accurate GPS tracker that follows the user's phone in real time.
 * Automatically maintains the "live-gps" monitored location, switches nearest NEXRAD radar
 * as you travel, and triggers threat CPA/ETA recomputes whenever you move.
 */
class LiveLocationTracker(
    private val context: Context,
    private val engine: StormEngine
) {
    companion object {
        const val LIVE_GPS_LOC_ID = "live-gps"
        private const val FG_UPDATE_MS = 20_000L
        private const val FG_UPDATE_METERS = 150f
        private const val BG_UPDATE_MS = 180_000L
        private const val BG_UPDATE_METERS = 500f
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val _gpsStatus = MutableStateFlow(GpsStatus())
    val gpsStatus: StateFlow<GpsStatus> = _gpsStatus.asStateFlow()

    @Volatile
    private var started = false
    @Volatile
    private var highPowerMode = true
    private var lastAppliedLat: Double? = null
    private var lastAppliedLon: Double? = null
    private var lastFeedRefreshLat: Double? = null
    private var lastFeedRefreshLon: Double? = null
    private var currentFixCancel: CancellationSignal? = null

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            handleLocation(location)
        }

        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    fun hasFineLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasAnyLocationPermission(): Boolean =
        hasFineLocationPermission() ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasBackgroundLocationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return hasAnyLocationPermission()
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    fun refreshPermissionStatus() {
        _gpsStatus.value = _gpsStatus.value.copy(
            hasFinePermission = hasFineLocationPermission(),
            hasBackgroundPermission = hasBackgroundLocationPermission()
        )
    }

    @SuppressLint("MissingPermission")
    fun setHighPowerMode(highPower: Boolean) {
        if (highPowerMode == highPower) return
        highPowerMode = highPower
        if (started) {
            // Re-register with updated battery-friendly cadence
            try { locationManager.removeUpdates(listener) } catch (_: Exception) {}
            registerOptimalProvider()
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerOptimalProvider() {
        val minTime = if (highPowerMode) FG_UPDATE_MS else BG_UPDATE_MS
        val minDist = if (highPowerMode) FG_UPDATE_METERS else BG_UPDATE_METERS
        val all = try { locationManager.allProviders } catch (_: Exception) { emptyList() }

        // Prefer FUSED_PROVIDER on Android 12+ (blends GPS + cell + Wi-Fi at a fraction of raw GPS power)
        val chosen = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && all.contains(LocationManager.FUSED_PROVIDER) ->
                listOf(LocationManager.FUSED_PROVIDER)
            highPowerMode && hasFineLocationPermission() && all.contains(LocationManager.GPS_PROVIDER) ->
                listOfNotNull(
                    LocationManager.GPS_PROVIDER,
                    LocationManager.NETWORK_PROVIDER.takeIf { all.contains(it) }
                )
            all.contains(LocationManager.NETWORK_PROVIDER) ->
                listOf(LocationManager.NETWORK_PROVIDER)
            all.contains(LocationManager.GPS_PROVIDER) ->
                listOf(LocationManager.GPS_PROVIDER)
            else -> emptyList()
        }

        for (p in chosen) {
            try {
                if (locationManager.isProviderEnabled(p)) {
                    locationManager.requestLocationUpdates(p, minTime, minDist, listener, Looper.getMainLooper())
                }
            } catch (_: Exception) {
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        refreshPermissionStatus()
        if (!hasAnyLocationPermission()) {
            _gpsStatus.value = _gpsStatus.value.copy(active = false)
            return
        }
        if (started) return
        started = true
        _gpsStatus.value = _gpsStatus.value.copy(active = true)

        // 1) Immediately seed with best cached location if available
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }.filter { p ->
            try {
                locationManager.allProviders.contains(p)
            } catch (_: Exception) {
                false
            }
        }

        var bestLast: Location? = null
        for (p in providers) {
            val l = try { locationManager.getLastKnownLocation(p) } catch (_: Exception) { null } ?: continue
            if (bestLast == null || l.accuracy < bestLast.accuracy) bestLast = l
        }
        bestLast?.let { handleLocation(it) }

        // 2) Request an immediate high-accuracy current fix on Android 11+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val fastProvider = when {
                providers.contains(LocationManager.FUSED_PROVIDER) -> LocationManager.FUSED_PROVIDER
                providers.contains(LocationManager.GPS_PROVIDER) && hasFineLocationPermission() -> LocationManager.GPS_PROVIDER
                providers.contains(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                else -> null
            }
            if (fastProvider != null) {
                try {
                    currentFixCancel?.cancel()
                    val sig = CancellationSignal()
                    currentFixCancel = sig
                    locationManager.getCurrentLocation(
                        fastProvider,
                        sig,
                        context.mainExecutor
                    ) { loc ->
                        if (loc != null) handleLocation(loc)
                    }
                } catch (_: Exception) {
                }
            }
        }

        // 3) Subscribe using optimal battery-friendly provider & adaptive interval
        registerOptimalProvider()
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        started = false
        currentFixCancel?.cancel()
        currentFixCancel = null
        try {
            locationManager.removeUpdates(listener)
        } catch (_: Exception) {
        }
        _gpsStatus.value = _gpsStatus.value.copy(active = false)
    }

    private fun handleLocation(loc: Location) {
        val lat = GeoMath.roundTo(loc.latitude, 5)
        val lon = GeoMath.roundTo(loc.longitude, 5)
        val acc = if (loc.hasAccuracy()) loc.accuracy else null

        _gpsStatus.value = _gpsStatus.value.copy(
            active = started,
            hasFinePermission = hasFineLocationPermission(),
            hasBackgroundPermission = hasBackgroundLocationPermission(),
            lat = lat,
            lon = lon,
            accuracyMeters = acc,
            provider = loc.provider,
            lastFixMs = System.currentTimeMillis()
        )

        if (!engine.db.getSettings().followGpsEnabled) return

        val movedMi = if (lastAppliedLat != null && lastAppliedLon != null) {
            GeoMath.haversineMi(lastAppliedLat!!, lastAppliedLon!!, lat, lon)
        } else 999.0

        // Skip tiny jitter (< 0.15 mi) once we already have a lock
        if (movedMi < 0.15) return
        lastAppliedLat = lat
        lastAppliedLon = lon

        val movedSinceFeedMi = if (lastFeedRefreshLat != null && lastFeedRefreshLon != null) {
            GeoMath.haversineMi(lastFeedRefreshLat!!, lastFeedRefreshLon!!, lat, lon)
        } else 999.0
        val shouldRefreshFeeds = movedSinceFeedMi >= 3.0
        if (shouldRefreshFeeds) {
            lastFeedRefreshLat = lat
            lastFeedRefreshLon = lon
        }

        scope.launch {
            val existing = engine.db.listLocations().firstOrNull { it.id == LIVE_GPS_LOC_ID }
            val nearest = StormCollectors.nearestRadars(lat, lon, 1).firstOrNull()
            val updated = MonitoredLocation(
                id = LIVE_GPS_LOC_ID,
                name = existing?.name ?: "My Live GPS",
                lat = lat,
                lon = lon,
                shelterType = existing?.shelterType?.takeIf { it != "rv" } ?: "house",
                primaryRadar = nearest?.id ?: existing?.primaryRadar ?: "KSGF",
                alertRadiusMi = existing?.alertRadiusMi ?: 60.0,
                earlyWarningRadiusMi = existing?.earlyWarningRadiusMi ?: 90.0,
                notes = existing?.notes ?: "Auto-follows your accurate GPS position.",
                isPrimary = existing?.isPrimary ?: true,
                enabled = true
            )
            engine.db.upsertLocation(updated)
            if (shouldRefreshFeeds) {
                engine.forceRefresh()
            } else {
                engine.recompute(dispatchNotifications = true)
            }
        }
    }
}
