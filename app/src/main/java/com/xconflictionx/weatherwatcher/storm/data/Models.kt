package com.xconflictionx.weatherwatcher.storm.data

import org.json.JSONArray
import org.json.JSONObject

data class GeoPoint(val lat: Double, val lon: Double)

/**
 * Lightweight GeoJSON Polygon / MultiPolygon holder.
 * Each ring is a list of [lon, lat] pairs (GeoJSON standard order).
 */
data class GeoJsonGeometry(
    val type: String, // "Polygon" or "MultiPolygon"
    val polygons: List<List<List<DoubleArray>>>, // polygons -> rings -> [lon, lat]
    val rawJson: String
)

data class ShelterProfile(
    val id: String,
    val label: String,
    val windThresholdMph: Int,
    val description: String
)

object StormConstants {
    const val USER_AGENT = "xStormTracker-Android/1.0 (Standalone NOAA/NEXRAD Severe Weather Client)"

    const val POLL_NWS_MS = 45_000L
    const val POLL_NEXRAD_MS = 45_000L
    const val POLL_LSR_MS = 60_000L
    const val POLL_SPC_WATCH_MS = 120_000L
    const val POLL_SPC_OUTLOOK_MS = 600_000L
    const val POLL_LOCAL_WX_MS = 300_000L
    const val POLL_SURFACE_MS = 300_000L

    val DEFAULT_NWS_STATES = listOf("AR", "MO", "OK", "TN", "KS", "TX", "LA", "MS", "KY", "IL")

    val SHELTER_PROFILES: Map<String, ShelterProfile> = linkedMapOf(
        "rv" to ShelterProfile(
            id = "rv",
            label = "RV / Mobile Home",
            windThresholdMph = 58,
            description = "Vulnerable to 60+ mph straight-line winds and any tornado (EF0+). Leave for sturdy building before arrival."
        ),
        "house" to ShelterProfile(
            id = "house",
            label = "Standard Site-Built House / Laundromat",
            windThresholdMph = 75,
            description = "Interior room protects well against EF0-EF1 and most EF2; upgrade to underground or leave path early for EF3-EF5 / PDS / Tornado Emergency."
        ),
        "sturdy_brick" to ShelterProfile(
            id = "sturdy_brick",
            label = "Reinforced Brick / Concrete Building",
            windThresholdMph = 85,
            description = "Strong protection for severe wind and EF0-EF2; seek underground safe room for violent EF4-EF5 Tornado Emergencies."
        ),
        "underground" to ShelterProfile(
            id = "underground",
            label = "Underground Shelter / Basement / FEMA Safe Room",
            windThresholdMph = 150,
            description = "Highest available protection against violent tornadoes."
        )
    )

    val REGIONAL_RADARS: List<RadarSite> = listOf(
        RadarSite("KSGF", "SGF", "Springfield, MO", 37.235, -93.400, 1278),
        RadarSite("KLZK", "LZK", "Little Rock, AR", 34.836, -92.262, 568),
        RadarSite("KSRX", "SRX", "Fort Smith / Western AR", 35.290, -94.362, 640),
        RadarSite("KNQA", "NQA", "Memphis / Millington, TN", 35.345, -89.873, 282),
        RadarSite("KINX", "INX", "Tulsa, OK", 36.175, -95.564, 668),
        RadarSite("KLSX", "LSX", "St. Louis, MO", 38.699, -90.683, 608),
        RadarSite("KPAH", "PAH", "Paducah, KY", 37.068, -88.772, 392),
        RadarSite("KEAX", "EAX", "Kansas City / Pleasant Hill, MO", 38.810, -94.264, 995),
        RadarSite("KSHV", "SHV", "Shreveport, LA", 32.451, -93.841, 273),
        RadarSite("KTLX", "TLX", "Oklahoma City / Norman, OK", 35.333, -97.278, 1213),
        RadarSite("KICT", "ICT", "Wichita, KS", 37.655, -97.443, 1335),
        RadarSite("KGWX", "GWX", "Columbus AFB, MS", 33.897, -88.329, 476),
        RadarSite("KJAN", "JAN", "Jackson, MS", 32.318, -90.080, 300),
        RadarSite("KFWS", "FWS", "Dallas / Fort Worth, TX", 32.573, -97.303, 683),
        RadarSite("KOHX", "OHX", "Nashville, TN", 36.247, -86.563, 579),
        RadarSite("KHTX", "HTX", "Huntsville, AL", 34.931, -86.084, 1760)
    )
}

data class RadarSite(
    val id: String,
    val iem: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val elevFt: Int,
    val distanceMi: Double? = null,
    val beamHeightFt: Int? = null
)

data class MonitoredLocation(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val shelterType: String = "rv",
    val primaryRadar: String = "KSGF",
    val alertRadiusMi: Double = 60.0,
    val earlyWarningRadiusMi: Double = 90.0,
    val notes: String = "",
    val isPrimary: Boolean = false,
    val enabled: Boolean = true
)

data class AppSettings(
    val coverageMode: String = "regional", // "regional" or "us"
    val nwsStates: List<String> = StormConstants.DEFAULT_NWS_STATES,
    val minAlertTier: Int = 2,
    val quietBroadRotation: Boolean = true,
    val backgroundMonitorEnabled: Boolean = true,
    val followGpsEnabled: Boolean = true,
    val soundEnabled: Boolean = true
)

data class StormMotion(
    val observedAt: String?,
    val ageMin: Double,
    val fromDeg: Double,
    val toDeg: Double,
    val toCompass: String,
    val speedKt: Double,
    val speedMph: Double,
    val obsLat: Double,
    val obsLon: Double,
    val lat: Double,
    val lon: Double,
    val linePoints: List<GeoPoint> = emptyList(),
    val raw: String = ""
)

data class NwsAlert(
    val id: String,
    val event: String,
    val category: String,
    val severity: String,
    val urgency: String,
    val certainty: String,
    val headline: String,
    val areaDesc: String,
    val senderName: String,
    val sent: String?,
    val effective: String?,
    val expires: String?,
    val ends: String?,
    val description: String,
    val instruction: String,
    val tornadoDetection: String?,
    val tornadoDamageThreat: String?,
    val tstormDamageThreat: String?,
    val maxWindMph: Int?,
    val maxHailIn: Double?,
    val isEmergency: Boolean,
    val isPds: Boolean,
    val isConfirmedTornado: Boolean,
    val motion: StormMotion?,
    val centroid: GeoPoint?,
    val geometry: GeoJsonGeometry?,
    val isSeverePriority: Boolean,
    val isWinter: Boolean = false,
    val affectedZones: List<String> = emptyList(),
    val ugcCodes: List<String> = emptyList()
)

data class IntensityBand(
    val code: String,
    val label: String,
    val short: String,
    val severityRank: Int,
    val colorHex: String,
    val shelterClass: String
)

data class ForecastTrackPoint(
    val minutes: Int,
    val lat: Double,
    val lon: Double,
    val radiusMi: Double
)

data class ForecastCone(
    val track: List<ForecastTrackPoint>,
    val cone: List<GeoPoint>
)

data class NexradCell(
    val cellKey: String,
    val radarId: String,
    val nexrad: String,
    val stormId: String,
    val lat: Double,
    val lon: Double,
    val valid: String?,
    val tvs: String,
    val hasTvs: Boolean,
    val meso: String,
    val mesoRank: Int,
    val rotationScore: Int,
    val maxDbz: Double,
    val maxDbzHeightKft: Double,
    val vil: Double,
    val topKft: Double,
    val hailIn: Double,
    val posh: Int,
    val poh: Int,
    val fromDeg: Double?,
    val toDeg: Double?,
    val toCompass: String,
    val speedKt: Double,
    val speedMph: Double,
    val radarRangeMi: Double,
    val beamHeightFt: Int,
    val radarsTracking: List<String> = listOf(radarId),
    val radarCount: Int = 1,
    val trail: List<GeoPoint> = emptyList(),
    val forecastTrack: List<ForecastTrackPoint> = emptyList(),
    val forecastCone: List<GeoPoint> = emptyList(),
    val intensity: IntensityBand? = null
)

data class LsrReport(
    val id: String,
    val typeCode: String,
    val typeName: String,
    val category: String,
    val magnitude: String?,
    val unit: String,
    val city: String,
    val county: String,
    val state: String,
    val source: String,
    val remark: String,
    val valid: String?,
    val ageMin: Double?,
    val lat: Double,
    val lon: Double,
    val distanceMi: Double? = null
)

data class SpcWatch(
    val number: String,
    val type: String, // TOR or SVR
    val label: String,
    val isPds: Boolean,
    val issue: String?,
    val expire: String?,
    val maxHailIn: String?,
    val maxWindKt: String?,
    val geometry: GeoJsonGeometry?
)

data class SpcMcd(
    val id: String,
    val number: String,
    val concerning: String,
    val watchProb: String,
    val validStart: String?,
    val validEnd: String?,
    val url: String,
    val geometry: GeoJsonGeometry?
)

data class SpcOutlookFeature(
    val label: String,
    val label2: String,
    val dn: Int?,
    val fill: String,
    val stroke: String,
    val isSignificant: Boolean,
    val geometry: GeoJsonGeometry?
)

data class SpcOutlooks(
    val cat: List<SpcOutlookFeature> = emptyList(),
    val torn: List<SpcOutlookFeature> = emptyList(),
    val hail: List<SpcOutlookFeature> = emptyList(),
    val wind: List<SpcOutlookFeature> = emptyList()
)

data class CurrentConditions(
    val stationId: String,
    val stationName: String,
    val timestamp: String?,
    val text: String,
    val tempF: Double?,
    val dewpointF: Double?,
    val humidityPct: Int?,
    val windMph: Double?,
    val gustMph: Double?,
    val windDirDeg: Double?,
    val windDirCompass: String,
    val pressureInhg: Double?
)

data class ForecastPeriod(
    val name: String,
    val temp: Int?,
    val unit: String,
    val wind: String,
    val shortForecast: String,
    val detailedForecast: String,
    val isDaytime: Boolean
)

data class LocalWeather(
    val city: String,
    val state: String,
    val wfo: String,
    val radarStation: String,
    val current: CurrentConditions?,
    val forecastPeriods: List<ForecastPeriod>,
    val countyUrl: String = "",
    val zoneUrl: String = ""
)

data class SurfaceObservation(
    val id: String,
    val city: String,
    val state: String,
    val priority: Int,
    val lat: Double,
    val lon: Double,
    val tempF: Double,
    val dewpointF: Double?,
    val windMph: Double?,
    val gustMph: Double?,
    val windDirDeg: Double?,
    val windDirCompass: String,
    val wx: String,
    val wxRaw: String,
    val isWintry: Boolean,
    val isThunder: Boolean,
    val observedAt: String?
)

data class UpstreamStation(
    val id: String,
    val city: String,
    val state: String,
    val lat: Double,
    val lon: Double,
    val distanceMi: Double,
    val bearingCompass: String,
    val tempF: Double,
    val dewpointF: Double?,
    val windMph: Double?,
    val windDirCompass: String,
    val wx: String,
    val isThunder: Boolean,
    val deltaF: Double?
)

data class ThermalContrast(
    val localTempF: Double? = null,
    val localDewpointF: Double? = null,
    val localWxText: String = "",
    val localIsWintry: Boolean = false,
    val warmestSw: UpstreamStation? = null,
    val warmSectorDeltaF: Double? = null,
    val baroclinicWatch: Boolean = false,
    val level: String = "normal",
    val summary: String = "No unusual warm-sector temperature contrast detected SW/S of your location.",
    val upstreamSw: List<UpstreamStation> = emptyList()
)

data class LikelyCore(
    val coreId: String,
    val kind: String, // "tornado_core", "severe_core", "unwarned_rotation"
    val title: String,
    val alertId: String?,
    val category: String,
    val lat: Double,
    val lon: Double,
    val coreRadiusMi: Double,
    val confidence: String,
    val sourceBasis: String,
    val toDeg: Double?,
    val toCompass: String,
    val speedMph: Double?,
    val isConfirmed: Boolean,
    val isEmergency: Boolean,
    val isPds: Boolean,
    val tornadoDetection: String?,
    val damageThreat: String?,
    val maxWindMph: Int?,
    val maxHailIn: Double?,
    val tvs: String,
    val meso: String,
    val mesoRank: Int,
    val maxDbz: Double?,
    val vil: Double?,
    val radarId: String?,
    val radarsTracking: List<String>,
    val beamHeightFt: Int?,
    val intensity: IntensityBand,
    val forecastTrack: List<ForecastTrackPoint>,
    val forecastCone: List<GeoPoint>,
    val trail: List<GeoPoint>,
    val expires: String?,
    val areaDesc: String,
    val linePoints: List<GeoPoint> = emptyList()
)

data class ThreatEntry(
    val coreId: String,
    val title: String,
    val kind: String,
    val intensity: IntensityBand,
    val confidence: String,
    val sourceBasis: String,
    val lat: Double,
    val lon: Double,
    val distanceMi: Double,
    val bearingCompass: String,
    val cpaMi: Double,
    val etaMin: Double?,
    val approaching: Boolean,
    val passingSide: String,
    val toCompass: String,
    val speedMph: Double?,
    val tvs: String,
    val meso: String,
    val mesoRank: Int,
    val maxWindMph: Int?,
    val maxHailIn: Double?,
    val beamHeightFt: Int?,
    val verdict: String
)

data class SpcLocationSummary(
    val categorical: String?,
    val tornado: String?,
    val significantTornado: Boolean
)

data class InsideWarningSummary(
    val id: String,
    val event: String,
    val category: String,
    val expires: String?
)

data class WinterAlertSummary(
    val id: String,
    val event: String,
    val category: String,
    val headline: String,
    val areaDesc: String,
    val expires: String?,
    val distanceMi: Double? = null
)

data class WinterWatchSummary(
    val active: Boolean = false,
    val localAlerts: List<WinterAlertSummary> = emptyList(),
    val nearbyAlerts: List<WinterAlertSummary> = emptyList()
)

data class QualifyingTrigger(
    val kind: String,
    val tier: Int,
    val episodeKey: String,
    val title: String,
    val summary: String,
    val action: String
)

data class WatchedWinterAlert(
    val id: String,
    val event: String,
    val category: String,
    val headline: String,
    val areaDesc: String,
    val expires: String?,
    val inArea: Boolean,
    val distanceMi: Double
)

data class WatchedLocalStorm(
    val cellKey: String,
    val radarId: String,
    val radarCount: Int,
    val distanceMi: Double,
    val bearing: String,
    val cpaMi: Double,
    val etaMin: Double?,
    val approaching: Boolean,
    val passingSide: String,
    val toCompass: String,
    val speedMph: Double,
    val maxDbz: Double,
    val vil: Double,
    val topKft: Double,
    val hailIn: Double,
    val posh: Int,
    val tvs: String,
    val meso: String,
    val mesoRank: Int,
    val beamHeightFt: Int,
    val scans: Int,
    val trend: String,
    val verdict: String,
    val detail: String,
    val alertKind: String?,
    val lat: Double,
    val lon: Double
)

data class MeteorologistEnvironment(
    val spcCategorical: String,
    val spcTornado: String,
    val spcSigTornado: Boolean,
    val spcHail: String,
    val spcWind: String,
    val activeWatches: List<String>,
    val activeMcds: List<String>,
    val currentWx: CurrentConditions?
)

data class MeteorologistInsight(
    val locationId: String,
    val locationName: String,
    val alertRadiusMi: Double,
    val earlyWarningRadiusMi: Double,
    val posture: String,
    val postureLevel: Int,
    val closeWatchMode: Boolean,
    val qualifyingTriggers: List<QualifyingTrigger>,
    val watchedWinterAlerts: List<WatchedWinterAlert>,
    val thermalContrast: ThermalContrast,
    val watchedLocalStorms: List<WatchedLocalStorm>,
    val filteredCount: Int,
    val environment: MeteorologistEnvironment,
    val evaluatedAt: String
)

data class LocationAssessment(
    val locationId: String,
    val locationName: String,
    val lat: Double,
    val lon: Double,
    val shelterType: String,
    val shelterLabel: String,
    val primaryRadar: String,
    val tier: Int,
    val statusLabel: String,
    val badge: String,
    val colorHex: String,
    val bgHex: String,
    val isViolentThreat: Boolean,
    val primaryEtaMin: Double?,
    val shelterAdvice: String,
    val reasons: List<String>,
    val activeThreats: List<ThreatEntry>,
    val passingStorms: List<ThreatEntry>,
    val insideWarningCount: Int,
    val insideWarnings: List<InsideWarningSummary>,
    val activeWatches: List<String>,
    val activeMcds: List<String>,
    val spcOutlook: SpcLocationSummary,
    val nearbyTornadoReports: List<LsrReport>,
    val suppressedNoiseCount: Int,
    val winterWatch: WinterWatchSummary = WinterWatchSummary(),
    val thermalContrast: ThermalContrast = ThermalContrast(),
    val isSilentCloseWatch: Boolean = false
)

data class AlertLogEntry(
    val id: Long,
    val eventKey: String,
    val locationId: String,
    val locationName: String,
    val tier: Int,
    val title: String,
    val body: String,
    val actionText: String,
    val source: String,
    val createdAt: String
)

data class FeedStatus(
    val ok: Boolean = false,
    val lastOkIso: String? = null,
    val lastAttemptIso: String? = null,
    val error: String? = "Initializing",
    val count: Int = 0
)

data class EngineHealth(
    val ok: Boolean = false,
    val degraded: Boolean = false,
    val degradedFeeds: List<String> = emptyList(),
    val lastRecomputeIso: String? = null,
    val maxTier: Int = 0,
    val trackedCells: Int = 0,
    val likelyCores: Int = 0,
    val activeAlerts: Int = 0,
    val drillActive: String? = null,
    val feeds: Map<String, FeedStatus> = emptyMap()
)

data class GeocodeResult(
    val displayName: String,
    val lat: Double,
    val lon: Double,
    val primaryRadar: String,
    val radarDistanceMi: Double?
)

enum class RadarProduct(val code: String, val label: String, val isSingleSite: Boolean = false) {
    CONUS_LOOP("conus_loop", "Reflectivity Loop", false),
    MRMS_CREF("mrms_cref", "MRMS Multi-Radar", false),
    SITE_BVEL("site_bvel", "Velocity (Couplets)", true),
    SITE_SRV("site_srv", "Storm-Rel Velocity", true),
    SITE_BDHC("site_bdhc", "Debris / Hail", true),
    SITE_BREF("site_bref", "HD Single-Site", true),
    MRMS_TOPS("mrms_tops", "Echo Tops", false),
    MRMS_PTYPE("mrms_ptype", "Precip Type", false)
}

enum class BasemapStyle(val code: String, val label: String) {
    ESRI_DARK("esri_dark", "Dark + Roads"),
    OSM_DARK("osm_dark", "Dark Streets"),
    ESRI_SAT("esri_sat", "Satellite"),
    OSM_LIGHT("osm_light", "Light Map")
}

data class OverlayVisibility(
    val warnings: Boolean = true,
    val tornadoes: Boolean = true,
    val temps: Boolean = true,
    val winter: Boolean = true,
    val severeCores: Boolean = false,
    val cells: Boolean = false,
    val watches: Boolean = false,
    val lsr: Boolean = false,
    val outlookTorn: Boolean = false,
    val rings: Boolean = false,
    val radars: Boolean = false
)

data class StormState(
    val health: EngineHealth = EngineHealth(),
    val drillActive: String? = null,
    val locations: List<MonitoredLocation> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val assessments: List<LocationAssessment> = emptyList(),
    val insights: List<MeteorologistInsight> = emptyList(),
    val likelyCores: List<LikelyCore> = emptyList(),
    val cells: List<NexradCell> = emptyList(),
    val alerts: List<NwsAlert> = emptyList(),
    val spcWatches: List<SpcWatch> = emptyList(),
    val spcMcds: List<SpcMcd> = emptyList(),
    val spcOutlooks: SpcOutlooks = SpcOutlooks(),
    val lsrReports: List<LsrReport> = emptyList(),
    val localWeather: Map<String, LocalWeather> = emptyMap(),
    val surfaceObs: List<SurfaceObservation> = emptyList(),
    val nearestRadars: List<RadarSite> = emptyList(),
    val regionalRadars: List<RadarSite> = StormConstants.REGIONAL_RADARS,
    val alertHistory: List<AlertLogEntry> = emptyList(),
    val updatedAtIso: String? = null
)

/**
 * Helper to serialize map overlays compactly for the Leaflet WebView bridge.
 */
object MapJsonSerializer {
    fun buildOverlayPayload(state: StormState, selectedLocId: String?, selectedCoreId: String?): String {
        val root = JSONObject()
        root.put("selectedLocId", selectedLocId ?: JSONObject.NULL)
        root.put("selectedCoreId", selectedCoreId ?: JSONObject.NULL)

        val locsArr = JSONArray()
        for (l in state.locations) {
            locsArr.put(JSONObject().apply {
                put("id", l.id)
                put("name", l.name)
                put("lat", l.lat)
                put("lon", l.lon)
                put("shelter_type", l.shelterType)
                put("primary_radar", l.primaryRadar)
            })
        }
        root.put("locations", locsArr)

        val alertCategories = setOf(
            "tornado_emergency", "tornado_warning", "severe_warning", "flash_flood_warning",
            "winter_warning", "winter_watch", "winter_advisory", "cold_advisory"
        )
        val alertsArr = JSONArray()
        for (a in state.alerts) {
            if (a.geometry == null) continue
            if (a.category !in alertCategories) continue
            val descSnippet = a.description.replace(Regex("""\s+"""), " ").trim().take(240)
            alertsArr.put(JSONObject().apply {
                put("id", a.id)
                put("event", a.event)
                put("category", a.category)
                put("is_winter", a.isWinter)
                put("area_desc", a.areaDesc)
                put("expires", a.expires ?: JSONObject.NULL)
                put("description", descSnippet)
                put("tornado_detection", a.tornadoDetection ?: JSONObject.NULL)
                put("tornado_damage_threat", a.tornadoDamageThreat ?: JSONObject.NULL)
                put("max_wind_mph", a.maxWindMph ?: JSONObject.NULL)
                put("max_hail_in", a.maxHailIn ?: JSONObject.NULL)
                put("geometry", JSONObject(a.geometry.rawJson))
            })
        }
        root.put("alerts", alertsArr)

        val coresArr = JSONArray()
        for (c in state.likelyCores) {
            coresArr.put(JSONObject().apply {
                put("core_id", c.coreId)
                put("kind", c.kind)
                put("title", c.title)
                put("lat", c.lat)
                put("lon", c.lon)
                put("core_radius_mi", c.coreRadiusMi)
                put("source_basis", c.sourceBasis)
                put("to_compass", c.toCompass)
                put("speed_mph", c.speedMph ?: JSONObject.NULL)
                put("tvs", c.tvs)
                put("beam_height_ft", c.beamHeightFt ?: JSONObject.NULL)
                put("intensity", JSONObject().apply {
                    put("label", c.intensity.label)
                    put("short", c.intensity.short)
                    put("color", c.intensity.colorHex)
                })
                val trackArr = JSONArray()
                for (pt in c.forecastTrack) {
                    trackArr.put(JSONObject().apply {
                        put("minutes", pt.minutes)
                        put("lat", pt.lat)
                        put("lon", pt.lon)
                    })
                }
                put("forecast_track", trackArr)
                val coneArr = JSONArray()
                for (pt in c.forecastCone) {
                    coneArr.put(JSONArray().put(pt.lat).put(pt.lon))
                }
                put("forecast_cone", coneArr)
            })
        }
        root.put("likely_cores", coresArr)

        val cellsArr = JSONArray()
        for (c in state.cells) {
            cellsArr.put(JSONObject().apply {
                put("cell_key", c.cellKey)
                put("lat", c.lat)
                put("lon", c.lon)
                put("tvs", c.tvs)
                put("has_tvs", c.hasTvs)
                put("meso", c.meso)
                put("meso_rank", c.mesoRank)
                put("max_dbz", c.maxDbz)
                put("hail_in", c.hailIn)
                put("to_compass", c.toCompass)
                put("speed_mph", c.speedMph)
                put("beam_height_ft", c.beamHeightFt)
            })
        }
        root.put("cells", cellsArr)

        val watchesArr = JSONArray()
        for (w in state.spcWatches) {
            if (w.geometry == null) continue
            watchesArr.put(JSONObject().apply {
                put("label", w.label)
                put("type", w.type)
                put("geometry", JSONObject(w.geometry.rawJson))
            })
        }
        root.put("spc_watches", watchesArr)

        val mcdsArr = JSONArray()
        for (m in state.spcMcds) {
            if (m.geometry == null) continue
            mcdsArr.put(JSONObject().apply {
                put("number", m.number)
                put("concerning", m.concerning)
                put("geometry", JSONObject(m.geometry.rawJson))
            })
        }
        root.put("spc_mcds", mcdsArr)

        val tornOutArr = JSONArray()
        for (f in state.spcOutlooks.torn) {
            if (f.geometry == null) continue
            tornOutArr.put(JSONObject().apply {
                put("label", f.label)
                put("label2", f.label2)
                put("fill", f.fill)
                put("stroke", f.stroke)
                put("is_significant", f.isSignificant)
                put("geometry", JSONObject(f.geometry.rawJson))
            })
        }
        root.put("spc_outlook_torn", tornOutArr)

        val lsrArr = JSONArray()
        for (r in state.lsrReports) {
            lsrArr.put(JSONObject().apply {
                put("type_name", r.typeName)
                put("category", r.category)
                put("city", r.city)
                put("state", r.state)
                put("remark", r.remark)
                put("age_min", r.ageMin ?: JSONObject.NULL)
                put("lat", r.lat)
                put("lon", r.lon)
            })
        }
        root.put("lsr_reports", lsrArr)

        val radarsArr = JSONArray()
        for (r in state.regionalRadars) {
            radarsArr.put(JSONObject().apply {
                put("id", r.id)
                put("name", r.name)
                put("lat", r.lat)
                put("lon", r.lon)
            })
        }
        root.put("regional_radars", radarsArr)

        val localWxObj = JSONObject()
        for ((locId, wx) in state.localWeather) {
            val cur = wx.current ?: continue
            localWxObj.put(
                locId,
                JSONObject().apply {
                    put(
                        "current",
                        JSONObject().apply {
                            put("temp_f", cur.tempF ?: JSONObject.NULL)
                            put("dewpoint_f", cur.dewpointF ?: JSONObject.NULL)
                            put("text", cur.text)
                            put("wind_mph", cur.windMph ?: JSONObject.NULL)
                            put("wind_dir_compass", cur.windDirCompass)
                        }
                    )
                }
            )
        }
        root.put("local_weather", localWxObj)

        val surfArr = JSONArray()
        for (s in state.surfaceObs) {
            surfArr.put(JSONObject().apply {
                put("id", s.id)
                put("city", s.city)
                put("state", s.state)
                put("priority", s.priority)
                put("lat", s.lat)
                put("lon", s.lon)
                put("temp_f", s.tempF)
                put("dewpoint_f", s.dewpointF ?: JSONObject.NULL)
                put("wind_mph", s.windMph ?: JSONObject.NULL)
                put("gust_mph", s.gustMph ?: JSONObject.NULL)
                put("wind_dir_compass", s.windDirCompass)
                put("wx", s.wx)
                put("is_wintry", s.isWintry)
                put("is_thunder", s.isThunder)
            })
        }
        root.put("surface_obs", surfArr)

        return root.toString()
    }
}
