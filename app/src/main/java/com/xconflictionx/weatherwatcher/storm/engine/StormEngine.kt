package com.xconflictionx.weatherwatcher.storm.engine

import com.xconflictionx.weatherwatcher.storm.data.*
import com.xconflictionx.weatherwatcher.storm.notifications.StormNotificationManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant

/**
 * Main standalone storm-monitoring coordinator running directly on the Android device.
 * Fetches official NOAA/NWS, IEM NEXRAD Level III, IEM LSR, and NOAA SPC feeds over
 * cellular or Wi-Fi with zero external server dependency.
 */
class StormEngine(
    val db: StormDatabase,
    val notifier: StormNotificationManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null

    @Volatile
    var isForegroundUi: Boolean = true
        private set

    private val lock = Any()
    private var alerts: List<NwsAlert> = emptyList()
    private var rawCells: List<NexradCell> = emptyList()
    private var lsrReports: List<LsrReport> = emptyList()
    private var spcWatches: List<SpcWatch> = emptyList()
    private var spcMcds: List<SpcMcd> = emptyList()
    private var spcOutlooks: SpcOutlooks = SpcOutlooks()
    private val localWeather = mutableMapOf<String, LocalWeather>()
    private var surfaceObs: List<SurfaceObservation> = emptyList()
    private val cellPersistence = mutableMapOf<String, Int>()
    private val prevCellMetrics = mutableMapOf<String, Pair<Double, Int>>()
    private var cellTrends: Map<String, String> = emptyMap()

    private var drillPayload: DrillPayload? = null

    private val feeds = mutableMapOf(
        "nws_alerts" to FeedStatus(),
        "nexrad_cells" to FeedStatus(),
        "lsr_reports" to FeedStatus(),
        "spc_watches" to FeedStatus(),
        "spc_mcds" to FeedStatus(),
        "spc_outlooks" to FeedStatus(),
        "local_weather" to FeedStatus(),
        "surface_obs" to FeedStatus()
    )
    private val lastPollMs = mutableMapOf<String, Long>().apply {
        feeds.keys.forEach { this[it] = 0L }
    }

    private val _state = MutableStateFlow(buildInitialState())
    val state: StateFlow<StormState> = _state.asStateFlow()

    private fun buildInitialState(): StormState {
        val locs = db.listLocations()
        val settings = db.getSettings()
        val (clat, clon) = primaryCenter(locs)
        return StormState(
            locations = locs,
            settings = settings,
            nearestRadars = StormCollectors.nearestRadars(clat, clon, 6),
            alertHistory = db.listAlertLog(30)
        )
    }

    fun setForegroundUi(active: Boolean) {
        val wasBg = !isForegroundUi
        isForegroundUi = active
        if (active && wasBg) {
            // Wake immediately when user opens the app
            forceRefresh()
        }
    }

    fun startLoop() {
        if (loopJob?.isActive == true) return
        loopJob = scope.launch {
            while (isActive) {
                pollDueFeeds(dispatchNotifications = true)
                val maxTier = _state.value.health.maxTier
                // Adaptive wake cadence: 5s in foreground/active storm, 15s on Watch, 30s in quiet background
                val sleepMs = when {
                    isForegroundUi || maxTier >= 2 -> 5_000L
                    maxTier == 1 -> 15_000L
                    else -> 30_000L
                }
                delay(sleepMs)
            }
        }
    }

    fun stopLoop() {
        loopJob?.cancel()
        loopJob = null
    }

    fun forceRefresh() {
        synchronized(lock) {
            lastPollMs.keys.forEach { lastPollMs[it] = 0L }
        }
        scope.launch {
            pollDueFeeds(dispatchNotifications = false)
        }
    }

    suspend fun pollOnceNow(dispatchNotifications: Boolean = true): StormState {
        synchronized(lock) {
            lastPollMs.keys.forEach { lastPollMs[it] = 0L }
        }
        pollDueFeeds(dispatchNotifications = dispatchNotifications)
        return _state.value
    }

    private fun primaryCenter(locs: List<MonitoredLocation>): Pair<Double, Double> {
        val prim = locs.firstOrNull { it.isPrimary } ?: locs.firstOrNull()
        return if (prim != null) prim.lat to prim.lon else 36.5 to -92.5
    }

    private fun markFeed(name: String, ok: Boolean, count: Int = 0, error: String? = null) {
        val nowIso = Instant.now().toString()
        synchronized(lock) {
            val prev = feeds[name] ?: FeedStatus()
            feeds[name] = if (ok) {
                prev.copy(ok = true, lastOkIso = nowIso, lastAttemptIso = nowIso, error = null, count = count)
            } else {
                prev.copy(ok = false, lastAttemptIso = nowIso, error = error ?: "Fetch error")
            }
        }
    }

    private suspend fun pollDueFeeds(dispatchNotifications: Boolean) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val settings = db.getSettings()
        val locs = db.listLocations()
        val (clat, clon) = primaryCenter(locs)
        var changed = false

        // Adaptive polling intervals: real-time (45s) when app is open or storm is active,
        // ultra-low-power standby when running in background on clear days.
        val maxTier = _state.value.health.maxTier
        val fastMode = isForegroundUi || maxTier >= 2
        val watchMode = !fastMode && maxTier == 1

        val nwsInterval = when { fastMode -> StormConstants.POLL_NWS_MS; watchMode -> 90_000L; else -> 180_000L }
        val nexradInterval = when { fastMode -> StormConstants.POLL_NEXRAD_MS; watchMode -> 90_000L; else -> 300_000L }
        val lsrInterval = when { fastMode -> StormConstants.POLL_LSR_MS; watchMode -> 180_000L; else -> 600_000L }
        val spcWatchInterval = when { fastMode -> StormConstants.POLL_SPC_WATCH_MS; watchMode -> 300_000L; else -> 600_000L }
        val spcOutlookInterval = if (fastMode) StormConstants.POLL_SPC_OUTLOOK_MS else 1_800_000L
        val localWxInterval = when { isForegroundUi -> StormConstants.POLL_LOCAL_WX_MS; watchMode -> 900_000L; else -> 1_800_000L }
        val surfaceInterval = when { isForegroundUi -> StormConstants.POLL_SURFACE_MS; watchMode -> 900_000L; else -> 1_800_000L }

        val jobs = mutableListOf<Deferred<Boolean>>()

        if (now - (lastPollMs["surface_obs"] ?: 0L) >= surfaceInterval) {
            lastPollMs["surface_obs"] = now
            jobs += async {
                try {
                    val sobs = SurfaceCollector.fetchSurfaceObservations()
                    synchronized(lock) { surfaceObs = sobs }
                    markFeed("surface_obs", sobs.isNotEmpty(), sobs.size)
                    recompute(dispatchNotifications = false)
                    true
                } catch (e: Exception) {
                    markFeed("surface_obs", false, error = e.message)
                    false
                }
            }
        }

        if (now - (lastPollMs["nws_alerts"] ?: 0L) >= nwsInterval) {
            lastPollMs["nws_alerts"] = now
            jobs += async {
                try {
                    val prioZones = synchronized(lock) {
                        localWeather.values.flatMap { listOf(it.zoneUrl, it.countyUrl) }
                            .filter { it.isNotBlank() }
                            .toSet()
                    }
                    val res = StormCollectors.fetchNwsAlerts(settings.nwsStates, settings.coverageMode, prioZones)
                    synchronized(lock) { alerts = res }
                    markFeed("nws_alerts", true, res.size)
                    // Push warnings to map immediately without waiting for slower SPC/forecast feeds
                    recompute(dispatchNotifications = false)
                    true
                } catch (e: Exception) {
                    markFeed("nws_alerts", false, error = e.message)
                    false
                }
            }
        }

        if (now - (lastPollMs["nexrad_cells"] ?: 0L) >= nexradInterval) {
            lastPollMs["nexrad_cells"] = now
            jobs += async {
                try {
                    val maxD = if (settings.coverageMode == "us") 0.0 else 380.0
                    val res = StormCollectors.fetchNexradStormCells(clat, clon, maxD)
                    synchronized(lock) {
                        rawCells = res
                        val seenKeys = HashSet<String>(res.size)
                        val newTrends = HashMap<String, String>()
                        for (c in res) {
                            val ck = c.cellKey
                            seenKeys.add(ck)
                            if (c.hasTvs || c.mesoRank >= 4) {
                                cellPersistence[ck] = minOf(20, (cellPersistence[ck] ?: 0) + 1)
                            }
                            val prevM = prevCellMetrics[ck]
                            if (prevM != null) {
                                val (prevDbz, prevMeso) = prevM
                                newTrends[ck] = when {
                                    c.maxDbz <= prevDbz - 8.0 && c.mesoRank < prevMeso -> "weakening"
                                    c.maxDbz >= prevDbz + 6.0 || c.mesoRank > prevMeso -> "intensifying"
                                    else -> "steady"
                                }
                            }
                            prevCellMetrics[ck] = c.maxDbz to c.mesoRank
                        }
                        cellPersistence.keys.retainAll(seenKeys)
                        prevCellMetrics.keys.retainAll(seenKeys)
                        cellTrends = newTrends
                    }
                    db.recordCellPositions(res)
                    markFeed("nexrad_cells", true, res.size)
                    // Push storm cells & likely cores immediately
                    recompute(dispatchNotifications = false)
                    true
                } catch (e: Exception) {
                    markFeed("nexrad_cells", false, error = e.message)
                    false
                }
            }
        }

        if (now - (lastPollMs["lsr_reports"] ?: 0L) >= lsrInterval) {
            lastPollMs["lsr_reports"] = now
            jobs += async {
                try {
                    val maxD = if (settings.coverageMode == "us") 0.0 else 420.0
                    val res = StormCollectors.fetchLocalStormReports(clat, clon, maxD)
                    synchronized(lock) { lsrReports = res }
                    markFeed("lsr_reports", true, res.size)
                    true
                } catch (e: Exception) {
                    markFeed("lsr_reports", false, error = e.message)
                    false
                }
            }
        }

        if (now - (lastPollMs["spc_watches"] ?: 0L) >= spcWatchInterval) {
            lastPollMs["spc_watches"] = now
            jobs += async {
                var okAny = false
                try {
                    val w = StormCollectors.fetchSpcWatches()
                    synchronized(lock) { spcWatches = w }
                    markFeed("spc_watches", true, w.size)
                    okAny = true
                } catch (e: Exception) {
                    markFeed("spc_watches", false, error = e.message)
                }
                try {
                    val m = StormCollectors.fetchSpcMcds()
                    synchronized(lock) { spcMcds = m }
                    markFeed("spc_mcds", true, m.size)
                    okAny = true
                } catch (e: Exception) {
                    markFeed("spc_mcds", false, error = e.message)
                }
                okAny
            }
        }

        if (now - (lastPollMs["spc_outlooks"] ?: 0L) >= spcOutlookInterval) {
            lastPollMs["spc_outlooks"] = now
            jobs += async {
                try {
                    val out = StormCollectors.fetchSpcOutlooks()
                    synchronized(lock) { spcOutlooks = out }
                    val total = out.cat.size + out.torn.size + out.hail.size + out.wind.size
                    markFeed("spc_outlooks", true, total)
                    true
                } catch (e: Exception) {
                    markFeed("spc_outlooks", false, error = e.message)
                    false
                }
            }
        }

        if (now - (lastPollMs["local_weather"] ?: 0L) >= localWxInterval && locs.isNotEmpty()) {
            lastPollMs["local_weather"] = now
            jobs += async {
                var okCnt = 0
                var lastErr: String? = null
                for (loc in locs.take(5)) {
                    try {
                        val wx = StormCollectors.fetchLocalWeather(loc.lat, loc.lon)
                        synchronized(lock) { localWeather[loc.id] = wx }
                        okCnt++
                    } catch (e: Exception) {
                        lastErr = e.message
                    }
                }
                markFeed("local_weather", okCnt > 0, okCnt, error = lastErr)
                okCnt > 0
            }
        }

        for (j in jobs) {
            if (j.await()) changed = true
        }

        if (changed || _state.value.updatedAtIso == null) {
            recompute(dispatchNotifications = dispatchNotifications)
        }
    }

    fun recompute(dispatchNotifications: Boolean = false) {
        val settings = db.getSettings()
        val locs = db.listLocations()
        val (clat, clon) = primaryCenter(locs)

        val curAlerts: List<NwsAlert>
        val curRawCells: List<NexradCell>
        val curLsrs: List<LsrReport>
        val curWatches: List<SpcWatch>
        val curMcds: List<SpcMcd>
        val curOutlooks: SpcOutlooks
        val curWeather: Map<String, LocalWeather>
        val curSurfaceObs: List<SurfaceObservation>
        val curPersistence: Map<String, Int>
        val curTrends: Map<String, String>
        val activeDrill: String?
        val source: String
        val feedsSnapshot: Map<String, FeedStatus>

        synchronized(lock) {
            val d = drillPayload
            if (d != null) {
                curAlerts = d.alerts
                curRawCells = d.rawCells
                curLsrs = d.lsrReports
                curWatches = d.spcWatches
                curMcds = spcMcds
                curOutlooks = spcOutlooks
                activeDrill = d.scenario
                source = "drill"
            } else {
                curAlerts = alerts
                curRawCells = rawCells
                curLsrs = lsrReports
                curWatches = spcWatches
                curMcds = spcMcds
                curOutlooks = spcOutlooks
                activeDrill = null
                source = "live"
            }
            curWeather = localWeather.toMap()
            curSurfaceObs = surfaceObs
            curPersistence = if (source == "live") cellPersistence.toMap() else emptyMap()
            curTrends = if (source == "live") cellTrends else emptyMap()
            feedsSnapshot = feeds.toMap()
        }

        val trails = if (source == "live") db.getCellTrails(curRawCells.map { it.cellKey }) else emptyMap()
        val fused = StormFusionEngine.fuseStormTracks(curAlerts, curRawCells, curLsrs, trails)

        val enabledLocs = locs.filter { it.enabled }
        val assessments = enabledLocs.map { loc ->
            ThreatEngine.evaluateLocationThreat(
                location = loc,
                alerts = curAlerts,
                likelyCores = fused.likelyCores,
                cells = fused.cells,
                spcWatches = curWatches,
                spcMcds = curMcds,
                spcOutlooks = curOutlooks,
                lsrReports = curLsrs,
                quietBroadRotation = settings.quietBroadRotation,
                localWeather = curWeather[loc.id],
                surfaceObs = curSurfaceObs
            )
        }

        val insights = enabledLocs.map { loc ->
            MeteorologistEngine.evaluateMeteorologistInsight(
                location = loc,
                alerts = curAlerts,
                likelyCores = fused.likelyCores,
                cells = fused.cells,
                spcWatches = curWatches,
                spcMcds = curMcds,
                spcOutlooks = curOutlooks,
                lsrReports = curLsrs,
                cellPersistence = curPersistence,
                cellTrends = curTrends,
                localWeather = curWeather[loc.id],
                surfaceObs = curSurfaceObs
            )
        }

        if (dispatchNotifications) {
            for (ass in assessments) {
                notifier.maybeDispatchAssessment(ass, source = source)
            }
        }

        val nowIso = Instant.now().toString()
        val criticalDown = listOf("nws_alerts", "nexrad_cells").filter { feedsSnapshot[it]?.ok != true }
        val maxTier = assessments.maxOfOrNull { it.tier } ?: 0
        val health = EngineHealth(
            ok = criticalDown.isEmpty(),
            degraded = criticalDown.isNotEmpty() && feedsSnapshot.values.any { it.lastAttemptIso != null },
            degradedFeeds = criticalDown,
            lastRecomputeIso = nowIso,
            maxTier = maxTier,
            trackedCells = fused.cells.size,
            likelyCores = fused.likelyCores.size,
            activeAlerts = curAlerts.size,
            drillActive = activeDrill,
            feeds = feedsSnapshot
        )

        _state.value = StormState(
            health = health,
            drillActive = activeDrill,
            locations = locs,
            settings = settings,
            assessments = assessments,
            insights = insights,
            likelyCores = fused.likelyCores,
            cells = fused.cells,
            alerts = curAlerts,
            spcWatches = curWatches,
            spcMcds = curMcds,
            spcOutlooks = curOutlooks,
            lsrReports = curLsrs,
            localWeather = curWeather,
            surfaceObs = curSurfaceObs,
            nearestRadars = StormCollectors.nearestRadars(clat, clon, 6),
            regionalRadars = StormConstants.REGIONAL_RADARS,
            alertHistory = db.listAlertLog(30),
            updatedAtIso = nowIso
        )
    }

    fun setDrill(scenario: String?) {
        if (scenario.isNullOrBlank() || scenario == "clear") {
            synchronized(lock) { drillPayload = null }
            recompute(dispatchNotifications = false)
            return
        }
        val (clat, clon) = primaryCenter(db.listLocations())
        val payload = DrillSimulator.buildDrill(scenario, clat, clon)
        synchronized(lock) { drillPayload = payload }
        recompute(dispatchNotifications = true)
    }

    fun upsertLocation(loc: MonitoredLocation): MonitoredLocation {
        val withRadar = if (loc.primaryRadar.isBlank()) {
            val nr = StormCollectors.nearestRadars(loc.lat, loc.lon, 1).firstOrNull()
            loc.copy(primaryRadar = nr?.id ?: "KSGF")
        } else loc
        val saved = db.upsertLocation(withRadar)
        forceRefresh()
        recompute(dispatchNotifications = false)
        return saved
    }

    fun deleteLocation(locId: String) {
        db.deleteLocation(locId)
        recompute(dispatchNotifications = false)
    }

    fun updateSettings(settings: AppSettings) {
        db.saveSettings(settings)
        forceRefresh()
        recompute(dispatchNotifications = false)
    }
}
