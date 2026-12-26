package com.xconflictionx.weatherwatcher.storm.engine

import com.xconflictionx.weatherwatcher.storm.data.*
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Regional & CONUS surface METAR observations collector and upstream thermal-contrast analyzer.
 *
 * Uses NOAA AviationWeather.gov METAR JSON API in a single lightweight HTTP request to populate
 * live city temperatures across the map view and analyze warm-sector / warm-front temperature
 * contrasts upstream (SW / S) of monitored locations.
 */
object SurfaceCollector {

    private const val METAR_API_URL = "https://aviationweather.gov/api/data/metar"
    private const val OPEN_METEO_URL = "https://api.open-meteo.com/v1/forecast"
    private const val SNOW_CACHE_TTL_MS = 900_000L // 15 minutes

    private data class SnowInfo(
        val snowDepthIn: Double,
        val snowExpectedIn: Double,
        val snowingModel: Boolean
    )

    @Volatile private var snowCache: Map<String, SnowInfo> = emptyMap()
    @Volatile private var snowCacheTsMs: Long = 0L

    data class StationMeta(val id: String, val city: String, val state: String, val priority: Int)

    val SURFACE_STATIONS: List<StationMeta> = listOf(
        // Priority 1: Major CONUS spacing (~300-600 mi apart for clean zoomed-out views)
        StationMeta("KDFW", "Dallas", "TX", 1),
        StationMeta("KIAH", "Houston", "TX", 1),
        StationMeta("KELP", "El Paso", "TX", 1),
        StationMeta("KOKC", "Oklahoma City", "OK", 1),
        StationMeta("KMCI", "Kansas City", "MO", 1),
        StationMeta("KSTL", "St. Louis", "MO", 1),
        StationMeta("KMEM", "Memphis", "TN", 1),
        StationMeta("KMSY", "New Orleans", "LA", 1),
        StationMeta("KATL", "Atlanta", "GA", 1),
        StationMeta("KMIA", "Miami", "FL", 1),
        StationMeta("KCLT", "Charlotte", "NC", 1),
        StationMeta("KDCA", "Washington", "DC", 1),
        StationMeta("KJFK", "New York", "NY", 1),
        StationMeta("KBOS", "Boston", "MA", 1),
        StationMeta("KORD", "Chicago", "IL", 1),
        StationMeta("KDTW", "Detroit", "MI", 1),
        StationMeta("KMSP", "Minneapolis", "MN", 1),
        StationMeta("KOMA", "Omaha", "NE", 1),
        StationMeta("KFAR", "Fargo", "ND", 1),
        StationMeta("KDEN", "Denver", "CO", 1),
        StationMeta("KBIL", "Billings", "MT", 1),
        StationMeta("KABQ", "Albuquerque", "NM", 1),
        StationMeta("KPHX", "Phoenix", "AZ", 1),
        StationMeta("KSLC", "Salt Lake City", "UT", 1),
        StationMeta("KLAX", "Los Angeles", "CA", 1),
        StationMeta("KSFO", "San Francisco", "CA", 1),
        StationMeta("KSEA", "Seattle", "WA", 1),
        StationMeta("KBOI", "Boise", "ID", 1),
        // Priority 2: Ozarks / AR / MO / OK / TX / KS / LA / MS / TN / KY regional corridor
        StationMeta("KBPK", "Mountain Home", "AR", 2),
        StationMeta("KHRO", "Harrison", "AR", 2),
        StationMeta("KFYV", "Fayetteville", "AR", 2),
        StationMeta("KFSM", "Fort Smith", "AR", 2),
        StationMeta("KLIT", "Little Rock", "AR", 2),
        StationMeta("KJBR", "Jonesboro", "AR", 2),
        StationMeta("KTXK", "Texarkana", "AR", 2),
        StationMeta("KSGF", "Springfield", "MO", 2),
        StationMeta("KJLN", "Joplin", "MO", 2),
        StationMeta("KCOU", "Columbia", "MO", 2),
        StationMeta("KCGI", "Cape Girardeau", "MO", 2),
        StationMeta("KTUL", "Tulsa", "OK", 2),
        StationMeta("KLAW", "Lawton", "OK", 2),
        StationMeta("KICT", "Wichita", "KS", 2),
        StationMeta("KDDC", "Dodge City", "KS", 2),
        StationMeta("KTOP", "Topeka", "KS", 2),
        StationMeta("KAMA", "Amarillo", "TX", 2),
        StationMeta("KLBB", "Lubbock", "TX", 2),
        StationMeta("KMAF", "Midland", "TX", 2),
        StationMeta("KABI", "Abilene", "TX", 2),
        StationMeta("KAUS", "Austin", "TX", 2),
        StationMeta("KSAT", "San Antonio", "TX", 2),
        StationMeta("KTYR", "Tyler", "TX", 2),
        StationMeta("KSHV", "Shreveport", "LA", 2),
        StationMeta("KMLU", "Monroe", "LA", 2),
        StationMeta("KJAN", "Jackson", "MS", 2),
        StationMeta("KTUP", "Tupelo", "MS", 2),
        StationMeta("KMOB", "Mobile", "AL", 2),
        StationMeta("KBHM", "Birmingham", "AL", 2),
        StationMeta("KHSV", "Huntsville", "AL", 2),
        StationMeta("KBNA", "Nashville", "TN", 2),
        StationMeta("KTYS", "Knoxville", "TN", 2),
        StationMeta("KPAH", "Paducah", "KY", 2),
        StationMeta("KSDF", "Louisville", "KY", 2),
        StationMeta("KIND", "Indianapolis", "IN", 2),
        StationMeta("KDSM", "Des Moines", "IA", 2),
        StationMeta("KLAS", "Las Vegas", "NV", 2),
        StationMeta("KPDX", "Portland", "OR", 2),
        StationMeta("KRAP", "Rapid City", "SD", 2),
        StationMeta("KMCO", "Orlando", "FL", 2),
        StationMeta("KPIT", "Pittsburgh", "PA", 2),
        StationMeta("KBUF", "Buffalo", "NY", 2)
    )

    private val STATION_META_MAP = SURFACE_STATIONS.associateBy { it.id }
    private val WINTRY_TOKENS = listOf("SN", "FZRA", "FZDZ", "PL", "SG", "IC", "BLSN", "DRSN", "GS")
    private val WINTRY_LOCAL_WORDS = listOf("snow", "sleet", "freezing", "ice", "wintry", "flurr", "blizzard")

    /**
     * Decode METAR wxString into (humanLabel, isWintry, isThunder).
     */
    fun decodeMetarWx(wxRaw: String?): Triple<String, Boolean, Boolean> {
        if (wxRaw.isNullOrBlank()) return Triple("", false, false)
        val up = wxRaw.uppercase()
        val parts = mutableListOf<String>()
        val isWintry = WINTRY_TOKENS.any { it in up }
        val isThunder = "TS" in up

        if ("TS" in up) parts.add("T-Storm")
        if ("FZRA" in up) {
            parts.add("Freezing Rain")
        } else if ("FZDZ" in up) {
            parts.add("Freezing Drizzle")
        }
        if ("PL" in up || "IC" in up) parts.add("Sleet/Ice")
        if ("BLSN" in up) {
            parts.add("Blowing Snow")
        } else if ("SN" in up) {
            parts.add("Snow")
        }
        if ("RA" in up && "FZRA" !in up) {
            parts.add("Rain")
        } else if ("DZ" in up && "FZDZ" !in up) {
            parts.add("Drizzle")
        }
        if ("GR" in up) parts.add("Hail")
        if (("FG" in up || "BR" in up) && parts.isEmpty()) {
            parts.add("Fog/Mist")
        }

        val label = if (parts.isNotEmpty()) parts.joinToString(" / ") else wxRaw.trim()
        return Triple(label, isWintry, isThunder)
    }

    private fun cToF(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val c = obj.optDouble(key, Double.NaN)
        if (c.isNaN()) return null
        return GeoMath.roundTo(c * 9.0 / 5.0 + 32.0, 1)
    }

    private fun ktToMph(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val kt = obj.optDouble(key, Double.NaN)
        if (kt.isNaN()) return null
        return GeoMath.roundTo(kt * GeoMath.KNOTS_TO_MPH, 1)
    }

    fun fetchSurfaceObservations(): List<SurfaceObservation> {
        val ids = SURFACE_STATIONS.joinToString(",") { it.id }
        val url = "$METAR_API_URL?ids=$ids&format=json"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", StormConstants.USER_AGENT)
            .header("Accept", "application/json, */*;q=0.8")
            .build()
        val rawBody = StormCollectors.httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code} from $url")
            }
            resp.body?.string() ?: "[]"
        }

        val arr = try {
            JSONArray(rawBody)
        } catch (_: Exception) {
            return emptyList()
        }

        val seen = HashSet<String>()
        val obs = mutableListOf<SurfaceObservation>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val icao = item.optString("icaoId", "").uppercase().trim()
            if (icao.isEmpty() || !seen.add(icao)) continue

            val lat = if (item.isNull("lat")) Double.NaN else item.optDouble("lat", Double.NaN)
            val lon = if (item.isNull("lon")) Double.NaN else item.optDouble("lon", Double.NaN)
            val tempF = cToF(item, "temp")
            if (lat.isNaN() || lon.isNaN() || tempF == null) continue

            val meta = STATION_META_MAP[icao]
            val wdirRaw = if (item.has("wdir") && !item.isNull("wdir")) item.opt("wdir") else null
            val wdirDeg: Double? = when (wdirRaw) {
                is Number -> ((wdirRaw.toDouble() % 360.0) + 360.0) % 360.0
                else -> wdirRaw?.toString()?.toDoubleOrNull()?.let { ((it % 360.0) + 360.0) % 360.0 }
            }
            val wdirCompass = when {
                wdirDeg != null -> GeoMath.degToCompass(wdirDeg)
                wdirRaw?.toString() == "VRB" -> "VRB"
                else -> "—"
            }

            val wxRaw = item.optString("wxString", "").trim()
            val (wxLabel, isWintry, isThunder) = decodeMetarWx(wxRaw)
            val fallbackCity = item.optString("name", icao).split(",").firstOrNull()?.split("/")?.firstOrNull()?.trim().orEmpty()
            val observedAt = item.optString("reportTime").ifBlank { item.optString("obsTime").ifBlank { null } }

            obs.add(
                SurfaceObservation(
                    id = icao,
                    city = meta?.city ?: fallbackCity.ifEmpty { icao },
                    state = meta?.state ?: "",
                    priority = meta?.priority ?: 2,
                    lat = GeoMath.roundTo(lat, 4),
                    lon = GeoMath.roundTo(lon, 4),
                    tempF = tempF,
                    dewpointF = cToF(item, "dewp"),
                    windMph = ktToMph(item, "wspd"),
                    gustMph = ktToMph(item, "wgst"),
                    windDirDeg = wdirDeg,
                    windDirCompass = wdirCompass,
                    wx = wxLabel,
                    wxRaw = wxRaw,
                    isWintry = isWintry,
                    isThunder = isThunder,
                    observedAt = observedAt
                )
            )
        }

        obs.sortWith(compareBy<SurfaceObservation>({ it.priority }, { it.city }))
        return enrichSnowOutlook(obs)
    }

    private fun enrichSnowOutlook(obs: List<SurfaceObservation>): List<SurfaceObservation> {
        if (obs.isEmpty()) return obs
        val nowMs = System.currentTimeMillis()
        if (snowCache.isEmpty() || (nowMs - snowCacheTsMs) >= SNOW_CACHE_TTL_MS) {
            try {
                val lats = obs.joinToString(",") { "%.4f".format(java.util.Locale.US, it.lat) }
                val lons = obs.joinToString(",") { "%.4f".format(java.util.Locale.US, it.lon) }
                val url = "$OPEN_METEO_URL?latitude=$lats&longitude=$lons&current=snow_depth,snowfall&daily=snowfall_sum&forecast_days=2&timezone=auto"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", StormConstants.USER_AGENT)
                    .header("Accept", "application/json")
                    .build()
                val body = StormCollectors.httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) null else resp.body?.string()
                }
                if (!body.isNullOrBlank()) {
                    val items = mutableListOf<JSONObject>()
                    val trimmed = body.trim()
                    if (trimmed.startsWith("[")) {
                        val arr = JSONArray(trimmed)
                        for (i in 0 until arr.length()) {
                            arr.optJSONObject(i)?.let { items.add(it) }
                        }
                    } else if (trimmed.startsWith("{")) {
                        items.add(JSONObject(trimmed))
                    }
                    if (items.size == obs.size) {
                        val fresh = HashMap<String, SnowInfo>(obs.size)
                        for (i in obs.indices) {
                            val st = obs[i]
                            val entry = items[i]
                            val cur = entry.optJSONObject("current")
                            val daily = entry.optJSONObject("daily")
                            val depthM = if (cur != null && cur.has("snow_depth") && !cur.isNull("snow_depth")) cur.optDouble("snow_depth", 0.0) else 0.0
                            val fallCm = if (cur != null && cur.has("snowfall") && !cur.isNull("snowfall")) cur.optDouble("snowfall", 0.0) else 0.0
                            val dailyArr = daily?.optJSONArray("snowfall_sum")
                            var expCm = 0.0
                            if (dailyArr != null) {
                                for (d in 0 until minOf(2, dailyArr.length())) {
                                    if (!dailyArr.isNull(d)) expCm += dailyArr.optDouble(d, 0.0)
                                }
                            }
                            fresh[st.id] = SnowInfo(
                                snowDepthIn = GeoMath.roundTo(depthM * 39.3701, 1),
                                snowExpectedIn = GeoMath.roundTo(expCm / 2.54, 1),
                                snowingModel = fallCm > 0.0
                            )
                        }
                        if (fresh.isNotEmpty()) {
                            snowCache = fresh
                            snowCacheTsMs = nowMs
                        }
                    }
                }
            } catch (_: Exception) {
                // Keep previous snow cache or graceful nulls
            }
        }
        val cache = snowCache
        val snowTokens = listOf("SN", "BLSN", "DRSN", "SG")
        return obs.map { st ->
            val wxUp = st.wxRaw.uppercase()
            val metarSnow = snowTokens.any { it in wxUp }
            val info = cache[st.id]
            st.copy(
                isSnowing = metarSnow || (info?.snowingModel == true),
                snowDepthIn = info?.snowDepthIn,
                snowExpectedIn = info?.snowExpectedIn
            )
        }
    }

    /**
     * Compare local conditions against upstream SW / S surface stations (bearing 150-260 deg,
     * 65-480 mi away — the primary storm inflow / warm-sector corridor).
     */
    fun analyzeThermalContrast(
        lat: Double,
        lon: Double,
        localWeather: LocalWeather?,
        surfaceObs: List<SurfaceObservation>,
        winterAdvisoryActive: Boolean = false
    ): ThermalContrast {
        val cur = localWeather?.current
        var localTempF = cur?.tempF
        var localDewF = cur?.dewpointF
        var localText = cur?.text.orEmpty()

        var nearestLocal: SurfaceObservation? = null
        var nearestDist = 9999.0
        for (st in surfaceObs) {
            val d = GeoMath.haversineMi(lat, lon, st.lat, st.lon)
            if (d < nearestDist) {
                nearestDist = d
                nearestLocal = st
            }
        }

        if (localTempF == null && nearestLocal != null && nearestDist <= 50.0) {
            localTempF = nearestLocal.tempF
            if (localDewF == null) localDewF = nearestLocal.dewpointF
            if (localText.isBlank() && nearestLocal.wx.isNotBlank()) localText = nearestLocal.wx
        }

        val txtLow = localText.lowercase()
        val localIsWintry = WINTRY_LOCAL_WORDS.any { it in txtLow } ||
            (nearestLocal != null && nearestDist <= 40.0 && nearestLocal.isWintry) ||
            (localTempF != null && localTempF <= 34.0 && winterAdvisoryActive)

        val upstreamSw = mutableListOf<UpstreamStation>()
        for (st in surfaceObs) {
            val d = GeoMath.haversineMi(lat, lon, st.lat, st.lon)
            if (d < 65.0 || d > 480.0) continue
            val brg = GeoMath.initialBearingDeg(lat, lon, st.lat, st.lon)
            if (brg in 150.0..260.0) {
                val delta = localTempF?.let { GeoMath.roundTo(st.tempF - it, 1) }
                upstreamSw.add(
                    UpstreamStation(
                        id = st.id,
                        city = st.city,
                        state = st.state,
                        lat = st.lat,
                        lon = st.lon,
                        distanceMi = d.roundToInt().toDouble(),
                        bearingCompass = GeoMath.degToCompass(brg),
                        tempF = st.tempF,
                        dewpointF = st.dewpointF,
                        windMph = st.windMph,
                        windDirCompass = st.windDirCompass,
                        wx = st.wx,
                        isThunder = st.isThunder,
                        deltaF = delta
                    )
                )
            }
        }

        upstreamSw.sortBy { it.distanceMi }

        val warmest = upstreamSw.maxByOrNull { it.tempF }
        val deltaF = warmest?.deltaF

        var baroclinicWatch = false
        var level = "normal"
        var summary = "No unusual warm-sector temperature contrast detected SW/S of your location."

        if (warmest != null && localTempF != null && deltaF != null) {
            val warmDew = warmest.dewpointF ?: 0.0
            val coldLocal = localTempF <= 39.0 || localIsWintry || winterAdvisoryActive
            when {
                coldLocal && deltaF >= 15.0 && warmest.tempF >= 55.0 -> {
                    baroclinicWatch = true
                    level = if (warmest.tempF >= 62.0 && warmDew >= 54.0) "elevated" else "watch"
                    val locCond = if (localText.isNotBlank()) " ($localText)" else ""
                    val dewStr = warmest.dewpointF?.let { ", dewpoint ${it.roundToInt()}°F" } ?: ""
                    summary = "Sharp warm-front thermal contrast: ${localTempF.roundToInt()}°F$locCond locally vs " +
                        "${warmest.tempF.roundToInt()}°F$dewStr ${warmest.distanceMi.roundToInt()} mi ${warmest.bearingCompass} " +
                        "in ${warmest.city}, ${warmest.state} (+${deltaF.roundToInt()}°F warmer upstream). " +
                        "Closely watching for warm-sector lift, frontal transition, or severe/tornado development."
                }
                deltaF >= 20.0 && warmDew >= 55.0 -> {
                    baroclinicWatch = true
                    level = "watch"
                    summary = "Strong SW/S warm-moist gradient: ${warmest.tempF.roundToInt()}°F (dewpoint ${warmDew.roundToInt()}°F) " +
                        "${warmest.distanceMi.roundToInt()} mi ${warmest.bearingCompass} in ${warmest.city}, ${warmest.state} " +
                        "(+${deltaF.roundToInt()}°F warmer than local ${localTempF.roundToInt()}°F). Monitoring approaching boundary closely."
                }
                deltaF >= 10.0 -> {
                    summary = "Warmer air ${warmest.distanceMi.roundToInt()} mi ${warmest.bearingCompass} in ${warmest.city}, " +
                        "${warmest.state} (${warmest.tempF.roundToInt()}°F, +${deltaF.roundToInt()}°F vs local ${localTempF.roundToInt()}°F)."
                }
                else -> {
                    summary = "Upstream SW/S temps near or cooler than local (${warmest.city}, ${warmest.state} " +
                        "${warmest.tempF.roundToInt()}°F vs local ${localTempF.roundToInt()}°F)."
                }
            }
        }

        return ThermalContrast(
            localTempF = localTempF,
            localDewpointF = localDewF,
            localWxText = localText,
            localIsWintry = localIsWintry,
            warmestSw = warmest,
            warmSectorDeltaF = deltaF,
            baroclinicWatch = baroclinicWatch,
            level = level,
            summary = summary,
            upstreamSw = upstreamSw.take(6)
        )
    }
}
