package com.xconflictionx.weatherwatcher.storm.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.xconflictionx.weatherwatcher.WeatherWatcherApp
import com.xconflictionx.weatherwatcher.storm.data.*
import com.xconflictionx.weatherwatcher.storm.engine.StormCollectors
import com.xconflictionx.weatherwatcher.storm.service.GpsStatus
import com.xconflictionx.weatherwatcher.storm.service.LiveLocationTracker
import com.xconflictionx.weatherwatcher.storm.service.StormMonitorService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ActiveSheet { NONE, LAYERS, INFO, INSIGHTS }
enum class InfoTab(val label: String) {
    STORMS("Storms"),
    WARNINGS("Warnings"),
    WEATHER("Weather"),
    LOCATIONS("Locations")
}

data class StormUiState(
    val selectedLocId: String? = null,
    val selectedCoreId: String? = null,
    val radarProduct: RadarProduct = RadarProduct.CONUS_LOOP,
    val radarSite: String = "KSGF",
    val radarOpacity: Float = 0.78f,
    val basemap: BasemapStyle = BasemapStyle.ESRI_SAT,
    val overlays: OverlayVisibility = OverlayVisibility(),
    val frameIdx: Int = 10,
    val playing: Boolean = false,
    val activeSheet: ActiveSheet = ActiveSheet.NONE,
    val activeTab: InfoTab = InfoTab.STORMS,
    val pickMapMode: Boolean = false,
    val cameraTarget: CameraTarget? = null,
    val refreshSeq: Int = 0,
    val geocodeQuery: String = "",
    val geocodeResults: List<GeocodeResult> = emptyList(),
    val geocodeLoading: Boolean = false,
    val editLocId: String = "",
    val editLocName: String = "",
    val editLocLat: String = "",
    val editLocLon: String = "",
    val editLocShelter: String = "house",
    val editLocRadar: String = "",
    val editLocPrimary: Boolean = true,
    val statusBanner: String? = null
)

class StormViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as WeatherWatcherApp
    private val radarPrefs = application.getSharedPreferences("storm_radar_prefs", Context.MODE_PRIVATE)
    val stormState: StateFlow<StormState> = app.stormEngine.state
    val gpsStatus: StateFlow<GpsStatus> = app.stormLocationTracker.gpsStatus

    private val _ui = MutableStateFlow(loadSavedUiState())
    val ui: StateFlow<StormUiState> = _ui.asStateFlow()

    val overlayPayloadJson: StateFlow<String> = combine(
        stormState,
        _ui.map { it.selectedLocId to it.selectedCoreId }.distinctUntilChanged()
    ) { st, (locId, coreId) ->
        MapJsonSerializer.buildOverlayPayload(st, locId, coreId)
    }.flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "{}")

    private var playJob: Job? = null
    private var centeredOnce = false
    private val hasSavedRadarSite = radarPrefs.contains("radar_site")

    companion object {
        val LOOP_LABELS = listOf("-50m", "-45m", "-40m", "-35m", "-30m", "-25m", "-20m", "-15m", "-10m", "-5m", "LIVE")
    }

    private fun loadSavedUiState(): StormUiState {
        val defaults = OverlayVisibility()
        val savedProductCode = radarPrefs.getString("radar_product", null)
        val product = RadarProduct.entries.firstOrNull { it.code == savedProductCode } ?: RadarProduct.CONUS_LOOP
        val savedBasemapCode = radarPrefs.getString("basemap", null)
        val basemap = BasemapStyle.entries.firstOrNull { it.code == savedBasemapCode } ?: BasemapStyle.ESRI_SAT
        val savedSite = radarPrefs.getString("radar_site", null)?.ifBlank { null } ?: "KSGF"
        val savedOpacity = radarPrefs.getFloat("radar_opacity", 0.78f).coerceIn(0.2f, 1.0f)
        val overlays = OverlayVisibility(
            warnings = radarPrefs.getBoolean("ov_warnings", defaults.warnings),
            tornadoes = radarPrefs.getBoolean("ov_tornadoes", defaults.tornadoes),
            temps = radarPrefs.getBoolean("ov_temps", defaults.temps),
            winter = radarPrefs.getBoolean("ov_winter", defaults.winter),
            severeCores = radarPrefs.getBoolean("ov_severe_cores", defaults.severeCores),
            cells = radarPrefs.getBoolean("ov_cells", defaults.cells),
            watches = radarPrefs.getBoolean("ov_watches", defaults.watches),
            lsr = radarPrefs.getBoolean("ov_lsr", defaults.lsr),
            outlookTorn = radarPrefs.getBoolean("ov_outlook_torn", defaults.outlookTorn),
            rings = radarPrefs.getBoolean("ov_rings", defaults.rings),
            radars = radarPrefs.getBoolean("ov_radars", defaults.radars)
        )
        return StormUiState(
            radarProduct = product,
            radarSite = savedSite,
            radarOpacity = savedOpacity,
            basemap = basemap,
            overlays = overlays
        )
    }

    private fun persistRadarUi(state: StormUiState) {
        val ov = state.overlays
        radarPrefs.edit()
            .putString("radar_product", state.radarProduct.code)
            .putString("radar_site", state.radarSite)
            .putFloat("radar_opacity", state.radarOpacity)
            .putString("basemap", state.basemap.code)
            .putBoolean("ov_warnings", ov.warnings)
            .putBoolean("ov_tornadoes", ov.tornadoes)
            .putBoolean("ov_temps", ov.temps)
            .putBoolean("ov_winter", ov.winter)
            .putBoolean("ov_severe_cores", ov.severeCores)
            .putBoolean("ov_cells", ov.cells)
            .putBoolean("ov_watches", ov.watches)
            .putBoolean("ov_lsr", ov.lsr)
            .putBoolean("ov_outlook_torn", ov.outlookTorn)
            .putBoolean("ov_rings", ov.rings)
            .putBoolean("ov_radars", ov.radars)
            .apply()
    }

    init {
        app.stormEngine.startLoop()
        viewModelScope.launch {
            stormState.collect { st ->
                val locs = st.locations
                val curSel = _ui.value.selectedLocId
                val prim = locs.firstOrNull { it.isPrimary } ?: locs.firstOrNull()
                if (prim != null) {
                    val lastCam = _ui.value.cameraTarget
                    val primMoved = lastCam != null &&
                        (kotlin.math.abs(lastCam.lat - prim.lat) > 0.02 || kotlin.math.abs(lastCam.lon - prim.lon) > 0.02)
                    if (curSel == null || locs.none { it.id == curSel } || (prim.id == "ww-primary" && (!centeredOnce || primMoved))) {
                        _ui.update {
                            it.copy(
                                selectedLocId = prim.id,
                                radarSite = prim.primaryRadar.ifBlank { it.radarSite },
                                cameraTarget = CameraTarget(prim.lat, prim.lon, 8)
                            )
                        }
                        centeredOnce = true
                    }
                }
            }
        }
    }

    fun startBackgroundMonitorIfEnabled() {
        val s = app.stormDb.getSettings()
        if (s.followGpsEnabled && app.stormLocationTracker.hasAnyLocationPermission()) {
            app.stormLocationTracker.start()
        } else {
            app.stormLocationTracker.refreshPermissionStatus()
        }
        if (s.backgroundMonitorEnabled) {
            try {
                StormMonitorService.start(app)
            } catch (_: Exception) {
            }
        }
    }

    fun onLocationPermissionResult() {
        app.stormLocationTracker.refreshPermissionStatus()
        if (app.stormDb.getSettings().followGpsEnabled && app.stormLocationTracker.hasAnyLocationPermission()) {
            app.stormLocationTracker.start()
            if (app.stormDb.getSettings().backgroundMonitorEnabled) {
                try {
                    StormMonitorService.start(app)
                } catch (_: Exception) {
                }
            }
            showBanner("Accurate GPS active — following your live location.")
        }
    }

    fun toggleSheet(sheet: ActiveSheet) {
        _ui.update { it.copy(activeSheet = if (it.activeSheet == sheet) ActiveSheet.NONE else sheet) }
    }

    fun openSheet(sheet: ActiveSheet) {
        _ui.update { it.copy(activeSheet = sheet) }
    }

    fun closeSheets() {
        _ui.update { it.copy(activeSheet = ActiveSheet.NONE) }
    }

    fun selectTab(tab: InfoTab) {
        _ui.update { it.copy(activeTab = tab) }
    }

    fun selectLocation(locId: String) {
        val loc = stormState.value.locations.firstOrNull { it.id == locId } ?: return
        _ui.update {
            it.copy(
                selectedLocId = loc.id,
                radarSite = loc.primaryRadar.ifBlank { it.radarSite },
                cameraTarget = CameraTarget(loc.lat, loc.lon, 8)
            )
        }
    }

    fun centerOnSelectedLocation() {
        val loc = stormState.value.locations.firstOrNull { it.id == _ui.value.selectedLocId }
            ?: stormState.value.locations.firstOrNull()
        if (loc != null) {
            _ui.update { it.copy(cameraTarget = CameraTarget(loc.lat, loc.lon, 9)) }
        } else {
            _ui.update { it.copy(activeSheet = ActiveSheet.INFO, activeTab = InfoTab.LOCATIONS) }
            showBanner("Add a location or tap GPS to monitor your spot.")
        }
    }

    fun zoomTo(lat: Double, lon: Double, coreId: String? = null) {
        _ui.update {
            it.copy(
                selectedCoreId = coreId ?: it.selectedCoreId,
                cameraTarget = CameraTarget(lat, lon, 9),
                activeSheet = ActiveSheet.NONE
            )
        }
    }

    fun setRadarProduct(product: RadarProduct) {
        if (product != RadarProduct.CONUS_LOOP) stopPlayback()
        _ui.update { it.copy(radarProduct = product).also(::persistRadarUi) }
    }

    fun setRadarSite(siteId: String) {
        _ui.update { it.copy(radarSite = siteId.uppercase()).also(::persistRadarUi) }
    }

    fun switchRadarToVelocity(siteId: String) {
        stopPlayback()
        _ui.update {
            it.copy(
                radarSite = siteId.uppercase(),
                radarProduct = RadarProduct.SITE_BVEL,
                activeSheet = ActiveSheet.NONE
            ).also(::persistRadarUi)
        }
        showBanner("$siteId Base Velocity — look for tight red/green couplets.")
    }

    fun setRadarOpacity(opacity: Float) {
        _ui.update { it.copy(radarOpacity = opacity.coerceIn(0.2f, 1.0f)).also(::persistRadarUi) }
    }

    fun setBasemap(style: BasemapStyle) {
        _ui.update { it.copy(basemap = style).also(::persistRadarUi) }
    }

    fun updateOverlays(transform: (OverlayVisibility) -> OverlayVisibility) {
        _ui.update { it.copy(overlays = transform(it.overlays)).also(::persistRadarUi) }
    }

    fun setFrame(idx: Int) {
        stopPlayback()
        _ui.update { it.copy(frameIdx = idx.coerceIn(0, LOOP_LABELS.lastIndex)) }
    }

    fun togglePlayback() {
        if (_ui.value.radarProduct != RadarProduct.CONUS_LOOP) return
        if (_ui.value.playing) {
            stopPlayback()
        } else {
            _ui.update { it.copy(playing = true) }
            playJob?.cancel()
            playJob = viewModelScope.launch {
                while (isActive) {
                    delay(650L)
                    _ui.update { it.copy(frameIdx = (it.frameIdx + 1) % LOOP_LABELS.size) }
                }
            }
        }
    }

    private fun stopPlayback() {
        playJob?.cancel()
        playJob = null
        _ui.update { it.copy(playing = false) }
    }

    fun forceRefresh() {
        app.stormEngine.forceRefresh()
        _ui.update { it.copy(refreshSeq = it.refreshSeq + 1) }
        showBanner("Syncing live NOAA/NWS & NEXRAD feeds...")
    }

    // --- Location Editing / GPS / Geocode ---
    fun updateGeocodeQuery(q: String) {
        _ui.update { it.copy(geocodeQuery = q) }
    }

    fun searchGeocode() {
        val q = _ui.value.geocodeQuery.trim()
        if (q.length < 2) return
        viewModelScope.launch {
            _ui.update { it.copy(geocodeLoading = true) }
            val results = withContext(Dispatchers.IO) {
                try {
                    StormCollectors.searchGeocode(q)
                } catch (_: Exception) {
                    emptyList()
                }
            }
            _ui.update { it.copy(geocodeResults = results, geocodeLoading = false) }
            if (results.isEmpty()) showBanner("No matching US locations found.")
        }
    }

    fun applyGeocodeResult(r: GeocodeResult) {
        val shortName = r.displayName.split(",").firstOrNull()?.trim().orEmpty()
        _ui.update {
            it.copy(
                editLocName = it.editLocName.ifBlank { shortName },
                editLocLat = "%.5f".format(r.lat),
                editLocLon = "%.5f".format(r.lon),
                editLocRadar = r.primaryRadar,
                geocodeResults = emptyList(),
                cameraTarget = CameraTarget(r.lat, r.lon, 10)
            )
        }
    }

    fun applyGpsCoordinates(lat: Double, lon: Double) {
        viewModelScope.launch(Dispatchers.IO) {
            val nr = StormCollectors.nearestRadars(lat, lon, 1).firstOrNull()
            withContext(Dispatchers.Main) {
                _ui.update {
                    it.copy(
                        editLocName = it.editLocName.ifBlank { "My Location" },
                        editLocLat = "%.5f".format(lat),
                        editLocLon = "%.5f".format(lon),
                        editLocRadar = nr?.id ?: it.editLocRadar,
                        cameraTarget = CameraTarget(lat, lon, 10),
                        activeSheet = ActiveSheet.INFO,
                        activeTab = InfoTab.LOCATIONS
                    )
                }
                showBanner("GPS locked (${nr?.id ?: "auto"} radar). Tap Save Location.")
            }
        }
    }

    fun startPickOnMap() {
        _ui.update { it.copy(pickMapMode = true, activeSheet = ActiveSheet.NONE) }
        showBanner("Tap anywhere on the radar map to set pin coordinates.")
    }

    fun onMapPicked(lat: Double, lon: Double) {
        viewModelScope.launch(Dispatchers.IO) {
            val nr = StormCollectors.nearestRadars(lat, lon, 1).firstOrNull()
            withContext(Dispatchers.Main) {
                _ui.update {
                    it.copy(
                        pickMapMode = false,
                        editLocLat = "%.5f".format(lat),
                        editLocLon = "%.5f".format(lon),
                        editLocRadar = nr?.id ?: "",
                        activeSheet = ActiveSheet.INFO,
                        activeTab = InfoTab.LOCATIONS
                    )
                }
                showBanner("Pin picked! Enter a name and tap Save Location.")
            }
        }
    }

    fun editLocation(loc: MonitoredLocation) {
        _ui.update {
            it.copy(
                editLocId = loc.id,
                editLocName = loc.name,
                editLocLat = "%.5f".format(loc.lat),
                editLocLon = "%.5f".format(loc.lon),
                editLocShelter = loc.shelterType,
                editLocRadar = loc.primaryRadar,
                editLocPrimary = loc.isPrimary
            )
        }
    }

    fun updateEditFields(
        name: String? = null,
        lat: String? = null,
        lon: String? = null,
        shelter: String? = null,
        radar: String? = null,
        primary: Boolean? = null
    ) {
        _ui.update {
            it.copy(
                editLocName = name ?: it.editLocName,
                editLocLat = lat ?: it.editLocLat,
                editLocLon = lon ?: it.editLocLon,
                editLocShelter = shelter ?: it.editLocShelter,
                editLocRadar = radar ?: it.editLocRadar,
                editLocPrimary = primary ?: it.editLocPrimary
            )
        }
    }

    fun saveEditedLocation() {
        val u = _ui.value
        val name = u.editLocName.trim()
        val lat = u.editLocLat.trim().toDoubleOrNull()
        val lon = u.editLocLon.trim().toDoubleOrNull()
        if (name.isEmpty() || lat == null || lon == null) {
            showBanner("Please enter a name and valid latitude / longitude.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val saved = app.stormEngine.upsertLocation(
                MonitoredLocation(
                    id = u.editLocId,
                    name = name,
                    lat = lat,
                    lon = lon,
                    shelterType = u.editLocShelter,
                    primaryRadar = u.editLocRadar.trim().uppercase(),
                    isPrimary = u.editLocPrimary
                )
            )
            withContext(Dispatchers.Main) {
                _ui.update {
                    it.copy(
                        selectedLocId = saved.id,
                        radarSite = saved.primaryRadar,
                        cameraTarget = CameraTarget(saved.lat, saved.lon, 9),
                        editLocId = "",
                        editLocName = "",
                        editLocLat = "",
                        editLocLon = "",
                        editLocRadar = "",
                        editLocPrimary = false
                    )
                }
                showBanner("Saved ${saved.name} (${saved.primaryRadar})")
            }
        }
    }

    fun deleteLocation(locId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            app.stormEngine.deleteLocation(locId)
            withContext(Dispatchers.Main) {
                showBanner("Location removed.")
            }
        }
    }

    // --- Settings & Drill ---
    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(stormState.value.settings)
        viewModelScope.launch(Dispatchers.IO) {
            app.stormEngine.updateSettings(updated)
            withContext(Dispatchers.Main) {
                if (updated.followGpsEnabled && app.stormLocationTracker.hasAnyLocationPermission()) {
                    app.stormLocationTracker.start()
                } else if (!updated.followGpsEnabled) {
                    app.stormLocationTracker.stop()
                }
                if (updated.backgroundMonitorEnabled) {
                    try {
                        StormMonitorService.start(app)
                    } catch (_: Exception) {
                    }
                } else {
                    StormMonitorService.stop(app)
                }
            }
        }
    }

    fun triggerDrill(scenario: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            app.stormEngine.setDrill(scenario)
            withContext(Dispatchers.Main) {
                if (scenario == null || scenario == "clear") {
                    showBanner("Drill cleared — back to live NOAA/NEXRAD feeds.")
                } else {
                    showBanner("Drill active: $scenario")
                }
            }
        }
    }

    fun sendTestNotification() {
        app.stormNotifier.sendTestNotification()
        showBanner("Test alert sent to phone (and paired watch).")
    }

    fun showBanner(msg: String) {
        _ui.update { it.copy(statusBanner = msg) }
        viewModelScope.launch {
            delay(3600L)
            _ui.update { if (it.statusBanner == msg) it.copy(statusBanner = null) else it }
        }
    }
}
