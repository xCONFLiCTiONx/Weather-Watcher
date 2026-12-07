package com.xconflictionx.weatherwatcher.storm.engine

import com.xconflictionx.weatherwatcher.storm.data.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Direct standalone collectors for NOAA/NWS, IEM NEXRAD Level III, IEM LSR, NOAA SPC, and Nominatim.
 * Zero dependency on xServer — runs directly over cellular or Wi-Fi from the Android device.
 */
object StormCollectors {

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private fun fetchString(url: String, accept: String = "application/geo+json, application/json;q=0.9, */*;q=0.8"): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", StormConstants.USER_AGENT)
            .header("Accept", accept)
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code} from $url")
            }
            return resp.body?.string() ?: ""
        }
    }

    private fun fetchJsonObject(url: String): JSONObject = JSONObject(fetchString(url))
    private fun fetchJsonArray(url: String): JSONArray = JSONArray(fetchString(url))

    // --- NWS Collector ---
    private const val NWS_ALERTS_BASE = "https://api.weather.gov/alerts/active"
    private val MOTION_RE = Regex(
        """(?<ts>[\dT:\-+Z]+)\.\.\.(?<kind>[a-zA-Z]+)\.\.\.(?<deg>\d{1,3})DEG\.\.\.(?<kt>\d{1,3})KT\.\.\.(?<coords>.+)""",
        RegexOption.IGNORE_CASE
    )
    private val COORD_PAIR_RE = Regex("""(-?\d+\.\d+)\s*,\s*(-?\d+\.\d+)""")
    private val MPH_RE = Regex("""(\d{2,3})\s*MPH""", RegexOption.IGNORE_CASE)
    private val DESC_WIND_RE = Regex("""(\d{2,3})\s*mph\s+(?:wind|gust)""", RegexOption.IGNORE_CASE)
    private val HAIL_RE = Regex("""(\d+(?:\.\d+)?)\s*(?:INCH|IN|")""", RegexOption.IGNORE_CASE)

    private val SEVERE_EVENTS = setOf(
        "Tornado Emergency",
        "Tornado Warning",
        "Severe Thunderstorm Warning",
        "Flash Flood Warning",
        "Extreme Wind Warning",
        "Tornado Watch",
        "Severe Thunderstorm Watch",
        "Special Weather Statement",
        "Special Marine Warning",
        "Flood Warning",
        "Winter Storm Warning",
        "Ice Storm Warning",
        "Blizzard Warning",
        "High Wind Warning"
    )

    private val CATEGORY_ORDER = mapOf(
        "tornado_emergency" to 0,
        "tornado_warning" to 1,
        "severe_warning" to 2,
        "flash_flood_warning" to 3,
        "tornado_watch" to 4,
        "severe_watch" to 5,
        "special_weather" to 6,
        "other_warning" to 7,
        "other_watch" to 8,
        "advisory" to 9
    )

    fun parseIsoInstant(value: String?): Instant? {
        if (value.isNullOrBlank()) return null
        return try {
            OffsetDateTime.parse(value.trim()).toInstant()
        } catch (_: Exception) {
            try {
                Instant.parse(value.trim())
            } catch (_: Exception) {
                null
            }
        }
    }

    fun parseEventMotion(motionList: List<String>?, now: Instant = Instant.now()): StormMotion? {
        if (motionList.isNullOrEmpty()) return null
        for (raw in motionList) {
            val m = MOTION_RE.find(raw.trim()) ?: continue
            val tsStr = m.groups[1]?.value
            val degStr = m.groups[3]?.value ?: continue
            val ktStr = m.groups[4]?.value ?: continue
            val coordsStr = m.groups[5]?.value ?: continue

            val obsInstant = parseIsoInstant(tsStr)
            val fromDeg = degStr.toDouble() % 360.0
            val toDeg = (fromDeg + 180.0) % 360.0
            val kt = ktStr.toDouble()
            val mph = GeoMath.roundTo(kt * GeoMath.KNOTS_TO_MPH, 1)

            val pairs = COORD_PAIR_RE.findAll(coordsStr).map {
                GeoPoint(it.groupValues[1].toDouble(), it.groupValues[2].toDouble())
            }.toList()
            if (pairs.isEmpty()) continue

            val lat0 = pairs.sumOf { it.lat } / pairs.size
            val lon0 = pairs.sumOf { it.lon } / pairs.size
            val ageMin = if (obsInstant != null) {
                val mins = Duration.between(obsInstant, now).seconds / 60.0
                max(0.0, min(45.0, mins))
            } else 0.0

            val extCenter = GeoMath.destinationPoint(lat0, lon0, toDeg, mph * (ageMin / 60.0))
            val extPairs = if (pairs.size > 1) {
                pairs.map {
                    val p = GeoMath.destinationPoint(it.lat, it.lon, toDeg, mph * (ageMin / 60.0))
                    GeoPoint(GeoMath.roundTo(p.lat, 5), GeoMath.roundTo(p.lon, 5))
                }
            } else emptyList()

            return StormMotion(
                observedAt = obsInstant?.toString(),
                ageMin = GeoMath.roundTo(ageMin, 1),
                fromDeg = GeoMath.roundTo(fromDeg, 1),
                toDeg = GeoMath.roundTo(toDeg, 1),
                toCompass = GeoMath.degToCompass(toDeg),
                speedKt = GeoMath.roundTo(kt, 1),
                speedMph = mph,
                obsLat = GeoMath.roundTo(lat0, 5),
                obsLon = GeoMath.roundTo(lon0, 5),
                lat = GeoMath.roundTo(extCenter.lat, 5),
                lon = GeoMath.roundTo(extCenter.lon, 5),
                linePoints = extPairs,
                raw = raw
            )
        }
        return null
    }

    private fun firstParam(params: JSONObject?, key: String): String {
        if (params == null || !params.has(key)) return ""
        val v = params.opt(key) ?: return ""
        return when (v) {
            is JSONArray -> if (v.length() > 0) v.optString(0, "").trim() else ""
            is String -> v.trim()
            else -> v.toString().trim()
        }
    }

    private fun stringListParam(params: JSONObject?, key: String): List<String>? {
        if (params == null || !params.has(key)) return null
        val arr = params.optJSONArray(key) ?: return null
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            arr.optString(i)?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        }
        return out
    }

    private fun parseWindMph(params: JSONObject?, desc: String): Int? {
        val raw = firstParam(params, "maxWindGust")
        if (raw.isNotEmpty()) {
            MPH_RE.find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        }
        if (desc.isNotEmpty()) {
            DESC_WIND_RE.find(desc)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        }
        return null
    }

    private fun parseHailIn(params: JSONObject?): Double? {
        val raw = firstParam(params, "maxHailSize")
        if (raw.isNotEmpty()) {
            raw.split(" ").firstOrNull()?.toDoubleOrNull()?.let { return it }
            HAIL_RE.find(raw)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.let { return it }
        }
        return null
    }

    fun fetchNwsAlerts(states: List<String>?, coverageMode: String = "regional"): List<NwsAlert> {
        var url = "$NWS_ALERTS_BASE?status=actual&message_type=alert,update"
        if (coverageMode != "us" && !states.isNullOrEmpty()) {
            val area = states.map { it.trim().uppercase() }.filter { it.length == 2 }.joinToString(",")
            if (area.isNotEmpty()) url += "&area=$area"
        }

        val data = fetchJsonObject(url)
        val features = data.optJSONArray("features") ?: return emptyList()
        val now = Instant.now()
        val alerts = mutableListOf<NwsAlert>()

        for (i in 0 until features.length()) {
            val feat = features.optJSONObject(i) ?: continue
            val props = feat.optJSONObject("properties") ?: continue
            val event = props.optString("event", "").trim()
            if (event.isEmpty()) continue

            val geom = GeoMath.parseGeoJsonGeometry(feat.optJSONObject("geometry"))
            val params = props.optJSONObject("parameters")
            val desc = props.optString("description", "")
            val headline = props.optString("headline", "").ifBlank { event }
            val instruction = props.optString("instruction", "")

            val tornadoDetection = firstParam(params, "tornadoDetection").uppercase().ifEmpty { null }
            val tornadoDamage = firstParam(params, "tornadoDamageThreat").uppercase().ifEmpty { null }
            val tstormDamage = firstParam(params, "thunderstormDamageThreat").uppercase().ifEmpty { null }
            val windMph = parseWindMph(params, desc)
            val hailIn = parseHailIn(params)

            val descUpper = desc.uppercase()
            val isEmergency = descUpper.contains("TORNADO EMERGENCY") ||
                headline.uppercase().contains("TORNADO EMERGENCY") ||
                tornadoDamage == "CATASTROPHIC"

            val isPds = descUpper.contains("PARTICULARLY DANGEROUS SITUATION") ||
                tornadoDamage == "CONSIDERABLE" ||
                tornadoDamage == "CATASTROPHIC" ||
                tstormDamage == "DESTRUCTIVE"

            val isConfirmedTornado = (event == "Tornado Warning" || event == "Tornado Emergency") && (
                tornadoDetection == "OBSERVED" ||
                    descUpper.contains("CONFIRMED TORNADO") ||
                    descUpper.contains("CONFIRMED LARGE AND EXTREMELY DANGEROUS TORNADO") ||
                    isEmergency
                )

            val motion = parseEventMotion(stringListParam(params, "eventMotionDescription"), now)
            val centroid = GeoMath.polygonCentroid(geom)

            val evLow = event.lowercase()
            val category = when {
                (evLow.contains("tornado") && evLow.contains("warning")) || isEmergency ->
                    if (isEmergency) "tornado_emergency" else "tornado_warning"
                evLow.contains("tornado") && evLow.contains("watch") -> "tornado_watch"
                evLow.contains("severe thunderstorm warning") -> "severe_warning"
                evLow.contains("severe thunderstorm watch") -> "severe_watch"
                evLow.contains("flash flood warning") -> "flash_flood_warning"
                evLow.contains("special weather statement") -> "special_weather"
                evLow.contains("warning") -> "other_warning"
                evLow.contains("watch") -> "other_watch"
                else -> "advisory"
            }

            val isPriority = event in SEVERE_EVENTS || category in setOf(
                "tornado_emergency", "tornado_warning", "severe_warning",
                "flash_flood_warning", "tornado_watch", "severe_watch"
            )

            alerts.add(
                NwsAlert(
                    id = props.optString("id").ifBlank { feat.optString("id", "al-$i") },
                    event = event,
                    category = category,
                    severity = props.optString("severity", "Unknown"),
                    urgency = props.optString("urgency", "Unknown"),
                    certainty = props.optString("certainty", "Unknown"),
                    headline = headline,
                    areaDesc = props.optString("areaDesc", ""),
                    senderName = props.optString("senderName", ""),
                    sent = props.optString("sent").ifBlank { null },
                    effective = props.optString("effective").ifBlank { null },
                    expires = props.optString("expires").ifBlank { null },
                    ends = props.optString("ends").ifBlank { props.optString("expires").ifBlank { null } },
                    description = desc,
                    instruction = instruction,
                    tornadoDetection = tornadoDetection,
                    tornadoDamageThreat = tornadoDamage,
                    tstormDamageThreat = tstormDamage,
                    maxWindMph = windMph,
                    maxHailIn = hailIn,
                    isEmergency = isEmergency,
                    isPds = isPds,
                    isConfirmedTornado = isConfirmedTornado,
                    motion = motion,
                    centroid = centroid,
                    geometry = geom,
                    isSeverePriority = isPriority
                )
            )
        }

        alerts.sortWith(compareBy<NwsAlert>({ CATEGORY_ORDER[it.category] ?: 99 }, { it.sent ?: "" }))
        return alerts
    }

    fun fetchLocalWeather(lat: Double, lon: Double): LocalWeather {
        val latS = "%.4f".format(lat)
        val lonS = "%.4f".format(lon)
        val pts = fetchJsonObject("https://api.weather.gov/points/$latS,$lonS")
        val p = pts.optJSONObject("properties") ?: JSONObject()
        val rel = p.optJSONObject("relativeLocation")?.optJSONObject("properties")

        var current: CurrentConditions? = null
        val stationsUrl = p.optString("observationStations", "")
        if (stationsUrl.isNotBlank()) {
            try {
                val st = fetchJsonObject(stationsUrl)
                val feats = st.optJSONArray("features")
                if (feats != null && feats.length() > 0) {
                    val sp = feats.getJSONObject(0).optJSONObject("properties")
                    val stationId = sp?.optString("stationIdentifier", "") ?: ""
                    val stationName = sp?.optString("name", stationId) ?: stationId
                    if (stationId.isNotEmpty()) {
                        val obs = fetchJsonObject("https://api.weather.gov/stations/$stationId/observations/latest")
                        val op = obs.optJSONObject("properties") ?: JSONObject()
                        fun numVal(key: String): Double? {
                            val sub = op.optJSONObject(key) ?: return null
                            return if (sub.isNull("value")) null else sub.optDouble("value").takeIf { !it.isNaN() }
                        }
                        val tempC = numVal("temperature")
                        val dewC = numVal("dewpoint")
                        val windKmh = numVal("windSpeed")
                        val gustKmh = numVal("windGust")
                        val windDir = numVal("windDirection")
                        val presPa = numVal("barometricPressure")
                        val rh = numVal("relativeHumidity")
                        current = CurrentConditions(
                            stationId = stationId,
                            stationName = stationName,
                            timestamp = op.optString("timestamp").ifBlank { null },
                            text = op.optString("textDescription", ""),
                            tempF = tempC?.let { GeoMath.roundTo(it * 9.0 / 5.0 + 32.0, 1) },
                            dewpointF = dewC?.let { GeoMath.roundTo(it * 9.0 / 5.0 + 32.0, 1) },
                            humidityPct = rh?.roundToInt(),
                            windMph = windKmh?.let { GeoMath.roundTo(it * 0.621371, 1) },
                            gustMph = gustKmh?.let { GeoMath.roundTo(it * 0.621371, 1) },
                            windDirDeg = windDir,
                            windDirCompass = GeoMath.degToCompass(windDir),
                            pressureInhg = presPa?.let { GeoMath.roundTo(it * 0.0002953, 2) }
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }

        val forecastPeriods = mutableListOf<ForecastPeriod>()
        val fcUrl = p.optString("forecast", "")
        if (fcUrl.isNotBlank()) {
            try {
                val fc = fetchJsonObject(fcUrl)
                val periods = fc.optJSONObject("properties")?.optJSONArray("periods")
                if (periods != null) {
                    val count = min(6, periods.length())
                    for (i in 0 until count) {
                        val per = periods.getJSONObject(i)
                        forecastPeriods.add(
                            ForecastPeriod(
                                name = per.optString("name", ""),
                                temp = if (per.isNull("temperature")) null else per.optInt("temperature"),
                                unit = per.optString("temperatureUnit", "F"),
                                wind = "${per.optString("windSpeed", "")} ${per.optString("windDirection", "")}".trim(),
                                shortForecast = per.optString("shortForecast", ""),
                                detailedForecast = per.optString("detailedForecast", ""),
                                isDaytime = per.optBoolean("isDaytime", true)
                            )
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }

        return LocalWeather(
            city = rel?.optString("city", "") ?: "",
            state = rel?.optString("state", "") ?: "",
            wfo = p.optString("cwa", ""),
            radarStation = p.optString("radarStation", ""),
            current = current,
            forecastPeriods = forecastPeriods
        )
    }

    // --- NEXRAD Collector ---
    private const val IEM_NEXRAD_ATTR_URL = "https://mesonet.agron.iastate.edu/geojson/nexrad_attr.geojson"
    private const val IEM_NEXRAD_SITES_URL = "https://mesonet.agron.iastate.edu/geojson/network/NEXRAD.geojson"

    private val regionalLookup: Map<String, RadarSite> = StormConstants.REGIONAL_RADARS.associateBy { it.iem }
    @Volatile
    private var allRadarsCache: Map<String, RadarSite> = emptyMap()

    fun loadRadarSites(): Map<String, RadarSite> {
        if (allRadarsCache.isNotEmpty()) return allRadarsCache
        try {
            val data = fetchJsonObject(IEM_NEXRAD_SITES_URL)
            val feats = data.optJSONArray("features")
            val sites = mutableMapOf<String, RadarSite>()
            if (feats != null) {
                for (i in 0 until feats.length()) {
                    val f = feats.optJSONObject(i) ?: continue
                    val coords = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                    if (coords.length() < 2) continue
                    val props = f.optJSONObject("properties") ?: JSONObject()
                    val sid = props.optString("sid", "").ifBlank { f.optString("id", "") }.uppercase()
                    if (sid.isEmpty()) continue
                    val elevM = props.optDouble("elevation", 300.0).let { if (it.isNaN()) 300.0 else it }
                    sites[sid] = RadarSite(
                        id = if (sid.length == 3) "K$sid" else sid,
                        iem = sid,
                        name = props.optString("sname", sid),
                        lat = coords.getDouble(1),
                        lon = coords.getDouble(0),
                        elevFt = (elevM * 3.28084).roundToInt()
                    )
                }
            }
            if (sites.isNotEmpty()) {
                allRadarsCache = sites
                return sites
            }
        } catch (_: Exception) {
        }
        return regionalLookup
    }

    fun nearestRadars(lat: Double, lon: Double, limit: Int = 6): List<RadarSite> {
        val sites = if (allRadarsCache.isNotEmpty()) allRadarsCache else regionalLookup
        return sites.values.map { r ->
            val d = GeoMath.haversineMi(lat, lon, r.lat, r.lon)
            val beamFt = GeoMath.radarBeamHeightFt(d, 0.5, r.elevFt.toDouble())
            r.copy(distanceMi = GeoMath.roundTo(d, 1), beamHeightFt = beamFt)
        }.sortedBy { it.distanceMi ?: Double.MAX_VALUE }.take(limit)
    }

    fun parseMesoRank(mesoVal: String?): Int {
        if (mesoVal.isNullOrBlank()) return 0
        val s = mesoVal.trim().uppercase()
        if (s == "NONE" || s == "NULL") return 0
        if (s == "MD") return 5
        if (s == "3D") return 3
        return s.toDoubleOrNull()?.toInt()?.coerceIn(0, 10) ?: 1
    }

    fun fetchNexradStormCells(centerLat: Double?, centerLon: Double?, maxDistanceMi: Double = 380.0): List<NexradCell> {
        val sites = loadRadarSites()
        val data = fetchJsonObject(IEM_NEXRAD_ATTR_URL)
        val features = data.optJSONArray("features") ?: return emptyList()
        val cells = mutableListOf<NexradCell>()

        for (i in 0 until features.length()) {
            val feat = features.optJSONObject(i) ?: continue
            val coords = feat.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            if (coords.length() < 2) continue
            val lon = coords.optDouble(0)
            val lat = coords.optDouble(1)
            if (lat.isNaN() || lon.isNaN()) continue
            if (centerLat != null && centerLon != null && maxDistanceMi > 0.0) {
                if (GeoMath.haversineMi(centerLat, centerLon, lat, lon) > maxDistanceMi) continue
            }

            val p = feat.optJSONObject("properties") ?: JSONObject()
            val nexrad = p.optString("nexrad", "").uppercase()
            val stormId = p.optString("storm_id", "").uppercase()
            val tvs = p.optString("tvs", "NONE").uppercase().ifBlank { "NONE" }
            val mesoRaw = p.optString("meso", "NONE").uppercase().ifBlank { "NONE" }
            val mesoRank = parseMesoRank(mesoRaw)

            val drct = if (p.isNull("drct")) null else p.optDouble("drct").takeIf { !it.isNaN() }
            val sknt = if (p.isNull("sknt")) null else p.optDouble("sknt").takeIf { !it.isNaN() }
            val fromDeg = if (drct != null && sknt != null && sknt > 0.0) drct % 360.0 else null
            val toDeg = fromDeg?.let { (it + 180.0) % 360.0 }
            val speedKt = sknt ?: 0.0
            val speedMph = GeoMath.roundTo(speedKt * GeoMath.KNOTS_TO_MPH, 1)

            val radarInfo = sites[nexrad] ?: regionalLookup[nexrad]
            val rangeNm = p.optDouble("range", 0.0).let { if (it.isNaN()) 0.0 else it }
            val rangeMi = when {
                rangeNm > 0.0 -> GeoMath.roundTo(rangeNm * 1.15078, 1)
                radarInfo != null -> GeoMath.roundTo(GeoMath.haversineMi(radarInfo.lat, radarInfo.lon, lat, lon), 1)
                else -> 60.0
            }
            val elevFt = radarInfo?.elevFt ?: 800
            val beamFt = GeoMath.radarBeamHeightFt(rangeMi, 0.5, elevFt.toDouble())

            val maxDbz = p.optDouble("max_dbz", 0.0).let { if (it.isNaN()) 0.0 else it }
            val vil = p.optDouble("vil", 0.0).let { if (it.isNaN()) 0.0 else it }
            val topKft = p.optDouble("top", 0.0).let { if (it.isNaN()) 0.0 else it }
            val hailIn = p.optDouble("max_size", 0.0).let { if (it.isNaN()) 0.0 else it }
            val posh = p.optInt("posh", 0)
            val poh = p.optInt("poh", 0)

            var rotScore = when {
                tvs == "TVS" -> 92
                tvs == "ETVS" -> 78
                mesoRank > 0 -> min(85, 18 + mesoRank * 9)
                else -> 0
            }
            if (maxDbz >= 60.0) rotScore += 5
            if (vil >= 50.0) rotScore += 4
            rotScore = min(100, rotScore)

            val radarId = if (nexrad.length == 3) "K$nexrad" else nexrad
            cells.add(
                NexradCell(
                    cellKey = "K$nexrad-$stormId",
                    radarId = radarId,
                    nexrad = nexrad,
                    stormId = stormId,
                    lat = GeoMath.roundTo(lat, 5),
                    lon = GeoMath.roundTo(lon, 5),
                    valid = p.optString("valid").ifBlank { null },
                    tvs = tvs,
                    hasTvs = tvs == "TVS" || tvs == "ETVS",
                    meso = mesoRaw,
                    mesoRank = mesoRank,
                    rotationScore = rotScore,
                    maxDbz = maxDbz,
                    maxDbzHeightKft = p.optDouble("max_dbz_height", 0.0).let { if (it.isNaN()) 0.0 else it },
                    vil = vil,
                    topKft = topKft,
                    hailIn = hailIn,
                    posh = posh,
                    poh = poh,
                    fromDeg = fromDeg?.let { GeoMath.roundTo(it, 1) },
                    toDeg = toDeg?.let { GeoMath.roundTo(it, 1) },
                    toCompass = GeoMath.degToCompass(toDeg),
                    speedKt = GeoMath.roundTo(speedKt, 1),
                    speedMph = speedMph,
                    radarRangeMi = rangeMi,
                    beamHeightFt = beamFt
                )
            )
        }
        return cells
    }

    // --- LSR Collector ---
    private const val IEM_LSR_URL = "https://mesonet.agron.iastate.edu/geojson/lsr.geojson?hours=6"
    private val LSR_TYPE_MAP = mapOf(
        "T" to ("Tornado" to "tornado"),
        "C" to ("Funnel Cloud" to "funnel"),
        "W" to ("Waterspout" to "funnel"),
        "D" to ("Tstm Wind Damage" to "wind"),
        "G" to ("Tstm Wind Gust" to "wind"),
        "H" to ("Hail" to "hail"),
        "F" to ("Flash Flood" to "flood"),
        "E" to ("Flood" to "flood"),
        "R" to ("Heavy Rain" to "rain")
    )
    private val LSR_PRIO = mapOf("tornado" to 0, "funnel" to 1, "wind" to 2, "hail" to 3, "flood" to 4)

    fun fetchLocalStormReports(centerLat: Double?, centerLon: Double?, maxDistanceMi: Double = 400.0): List<LsrReport> {
        val data = fetchJsonObject(IEM_LSR_URL)
        val features = data.optJSONArray("features") ?: return emptyList()
        val now = Instant.now()
        val reports = mutableListOf<LsrReport>()

        for (i in 0 until features.length()) {
            val feat = features.optJSONObject(i) ?: continue
            val coords = feat.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            if (coords.length() < 2) continue
            val lon = coords.optDouble(0)
            val lat = coords.optDouble(1)
            if (lat.isNaN() || lon.isNaN()) continue
            if (centerLat != null && centerLon != null && maxDistanceMi > 0.0) {
                if (GeoMath.haversineMi(centerLat, centerLon, lat, lon) > maxDistanceMi) continue
            }

            val p = feat.optJSONObject("properties") ?: JSONObject()
            val tcode = p.optString("type", "").uppercase()
            val pair = LSR_TYPE_MAP[tcode] ?: (p.optString("typetext", "Storm Report") to "other")
            val (tname, category) = pair
            if (category !in setOf("tornado", "funnel", "wind", "hail", "flood")) continue

            val validStr = p.optString("valid").ifBlank { null }
            val ageMin = parseIsoInstant(validStr)?.let { dt ->
                GeoMath.roundTo(max(0.0, Duration.between(dt, now).seconds / 60.0), 1)
            }
            val mag = if (p.isNull("magnitude")) null else p.optString("magnitude").ifBlank { null }

            reports.add(
                LsrReport(
                    id = "${p.optString("wfo", "")}-$tcode-$validStr-${"%.3f".format(lat)}-${"%.3f".format(lon)}",
                    typeCode = tcode,
                    typeName = tname,
                    category = category,
                    magnitude = mag,
                    unit = p.optString("unit", ""),
                    city = p.optString("city", ""),
                    county = p.optString("county", ""),
                    state = p.optString("state", ""),
                    source = p.optString("source", ""),
                    remark = p.optString("remark", ""),
                    valid = validStr,
                    ageMin = ageMin,
                    lat = GeoMath.roundTo(lat, 5),
                    lon = GeoMath.roundTo(lon, 5)
                )
            )
        }

        reports.sortWith(compareBy<LsrReport>({ LSR_PRIO[it.category] ?: 9 }, { it.ageMin ?: 9999.0 }))
        return reports.take(250)
    }

    // --- SPC Collector ---
    private const val IEM_SPC_WATCH_URL = "https://mesonet.agron.iastate.edu/json/spcwatch.py"
    private const val NOAA_SPC_MCD_URL =
        "https://mapservices.weather.noaa.gov/vector/rest/services/outlooks/spc_mesoscale_discussion/MapServer/0/query?where=1%3D1&outFields=*&f=geojson"

    fun fetchSpcWatches(): List<SpcWatch> {
        val data = fetchJsonObject(IEM_SPC_WATCH_URL)
        val features = data.optJSONArray("features") ?: return emptyList()
        val out = mutableListOf<SpcWatch>()
        for (i in 0 until features.length()) {
            val feat = features.optJSONObject(i) ?: continue
            val p = feat.optJSONObject("properties") ?: JSONObject()
            val wtype = p.optString("type", "").uppercase()
            val num = p.optString("number", "")
            val isPds = p.optBoolean("is_pds", false) || p.optString("label", "").uppercase().contains("PDS")
            val kindLabel = if (wtype == "TOR") "Tornado Watch" else "Severe Thunderstorm Watch"
            out.add(
                SpcWatch(
                    number = num,
                    type = wtype,
                    label = "${if (isPds) "PDS " else ""}$kindLabel #$num",
                    isPds = isPds,
                    issue = p.optString("issue").ifBlank { null },
                    expire = p.optString("expire").ifBlank { null },
                    maxHailIn = if (p.isNull("max_hail_size")) null else p.optString("max_hail_size"),
                    maxWindKt = if (p.isNull("max_wind_gust_knots")) null else p.optString("max_wind_gust_knots"),
                    geometry = GeoMath.parseGeoJsonGeometry(feat.optJSONObject("geometry"))
                )
            )
        }
        return out
    }

    fun fetchSpcMcds(): List<SpcMcd> {
        val data = fetchJsonObject(NOAA_SPC_MCD_URL)
        val features = data.optJSONArray("features") ?: return emptyList()
        val out = mutableListOf<SpcMcd>()
        for (i in 0 until features.length()) {
            val feat = features.optJSONObject(i) ?: continue
            val p = feat.optJSONObject("properties") ?: JSONObject()
            val num = p.optString("md_num").ifBlank { p.optString("name", "$i") }
            out.add(
                SpcMcd(
                    id = p.optString("objectid").ifBlank { num },
                    number = num,
                    concerning = p.optString("concerning").ifBlank { "Severe Weather Mesoscale Discussion" },
                    watchProb = p.optString("watch_prob", ""),
                    validStart = p.optString("valid_start").ifBlank { p.optString("issue").ifBlank { null } },
                    validEnd = p.optString("valid_end").ifBlank { p.optString("expire").ifBlank { null } },
                    url = p.optString("url", ""),
                    geometry = GeoMath.parseGeoJsonGeometry(feat.optJSONObject("geometry"))
                )
            )
        }
        return out
    }

    private fun fetchSpcOutlookLayer(url: String): List<SpcOutlookFeature> {
        return try {
            val gj = fetchJsonObject(url)
            val feats = gj.optJSONArray("features") ?: return emptyList()
            val out = mutableListOf<SpcOutlookFeature>()
            for (i in 0 until feats.length()) {
                val f = feats.optJSONObject(i) ?: continue
                val p = f.optJSONObject("properties") ?: JSONObject()
                val label = p.optString("LABEL").ifBlank { p.optString("LABEL2", "") }
                val label2 = p.optString("LABEL2").ifBlank { label }
                val dn = if (p.isNull("DN")) null else p.optInt("DN")
                val isSig = label.uppercase().contains("SIGN") || label.uppercase().startsWith("CIG")
                out.add(
                    SpcOutlookFeature(
                        label = label,
                        label2 = label2,
                        dn = dn,
                        fill = p.optString("fill", ""),
                        stroke = p.optString("stroke", ""),
                        isSignificant = isSig,
                        geometry = GeoMath.parseGeoJsonGeometry(f.optJSONObject("geometry"))
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun fetchSpcOutlooks(): SpcOutlooks {
        return SpcOutlooks(
            cat = fetchSpcOutlookLayer("https://www.spc.noaa.gov/products/outlook/day1otlk_cat.nolyr.geojson"),
            torn = fetchSpcOutlookLayer("https://www.spc.noaa.gov/products/outlook/day1otlk_torn.nolyr.geojson"),
            hail = fetchSpcOutlookLayer("https://www.spc.noaa.gov/products/outlook/day1otlk_hail.nolyr.geojson"),
            wind = fetchSpcOutlookLayer("https://www.spc.noaa.gov/products/outlook/day1otlk_wind.nolyr.geojson")
        )
    }

    // --- Geocode (Nominatim) ---
    fun searchGeocode(query: String): List<GeocodeResult> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val enc = URLEncoder.encode(q, "UTF-8")
        val isZip = q.matches(Regex("""\d{5}"""))
        val url = if (isZip) {
            "https://nominatim.openstreetmap.org/search?postalcode=$enc&country=US&format=json&limit=5"
        } else {
            "https://nominatim.openstreetmap.org/search?q=$enc&countrycodes=us&format=json&limit=5"
        }
        val arr = fetchJsonArray(url)
        val out = mutableListOf<GeocodeResult>()
        for (i in 0 until arr.length()) {
            val r = arr.optJSONObject(i) ?: continue
            val lat = r.optString("lat").toDoubleOrNull() ?: continue
            val lon = r.optString("lon").toDoubleOrNull() ?: continue
            val nr = nearestRadars(lat, lon, limit = 1).firstOrNull()
            out.add(
                GeocodeResult(
                    displayName = r.optString("display_name", ""),
                    lat = GeoMath.roundTo(lat, 5),
                    lon = GeoMath.roundTo(lon, 5),
                    primaryRadar = nr?.id ?: "KSGF",
                    radarDistanceMi = nr?.distanceMi
                )
            )
        }
        return out
    }
}
