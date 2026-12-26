package com.xconflictionx.weatherwatcher.storm.engine

import com.xconflictionx.weatherwatcher.storm.data.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.temporal.ChronoUnit

data class DrillPayload(
    val scenario: String,
    val alerts: List<NwsAlert>,
    val rawCells: List<NexradCell>,
    val lsrReports: List<LsrReport>,
    val spcWatches: List<SpcWatch>
)

/**
 * Built-in Drill / Test Simulator (strictly separated from live feeds)
 * matching xStormTracker's 3 scenarios: ef1_laundromat, ef5_emergency, passing_south.
 */
object DrillSimulator {

    private fun polyAround(lat0: Double, lon0: Double, bearingTo: Double, lengthMi: Double, widthMi: Double): GeoJsonGeometry {
        val p1 = GeoMath.destinationPoint(lat0, lon0, ((bearingTo - 90.0) + 360.0) % 360.0, widthMi * 0.45)
        val p2 = GeoMath.destinationPoint(lat0, lon0, (bearingTo + 90.0) % 360.0, widthMi * 0.45)
        val tip = GeoMath.destinationPoint(lat0, lon0, bearingTo, lengthMi)
        val p3 = GeoMath.destinationPoint(tip.lat, tip.lon, (bearingTo + 90.0) % 360.0, widthMi)
        val p4 = GeoMath.destinationPoint(tip.lat, tip.lon, ((bearingTo - 90.0) + 360.0) % 360.0, widthMi)

        val pts = listOf(p1, p2, p3, p4, p1)
        val ring = pts.map { doubleArrayOf(GeoMath.roundTo(it.lon, 5), GeoMath.roundTo(it.lat, 5)) }
        val ringJson = JSONArray().apply {
            for (pt in ring) put(JSONArray().put(pt[0]).put(pt[1]))
        }
        val raw = JSONObject().apply {
            put("type", "Polygon")
            put("coordinates", JSONArray().put(ringJson))
        }.toString()
        return GeoJsonGeometry("Polygon", listOf(listOf(ring)), raw)
    }

    fun buildDrill(scenario: String, centerLat: Double, centerLon: Double): DrillPayload {
        val now = Instant.now()
        val nowIso = now.toString()
        val expIso = now.plus(45, ChronoUnit.MINUTES).toString()

        return when (scenario) {
            "ef1_laundromat" -> {
                val s = GeoMath.destinationPoint(centerLat, centerLon, 240.0, 14.0)
                val toDeg = 60.0
                DrillPayload(
                    scenario = scenario,
                    alerts = listOf(
                        NwsAlert(
                            id = "drill-tor-ef1",
                            event = "Tornado Warning",
                            category = "tornado_warning",
                            severity = "Extreme",
                            urgency = "Immediate",
                            certainty = "Observed",
                            headline = "[DRILL] Tornado Warning — Radar-Indicated Rotation Approaching",
                            areaDesc = "Local Storm Corridor (DRILL)",
                            senderName = "NWS (SIMULATED DRILL)",
                            sent = nowIso, effective = nowIso, expires = expIso, ends = expIso,
                            description = "[SIMULATED DRILL] Radar indicated tornado moving ENE at 38 mph. Quarter size hail.",
                            instruction = "Move to an interior room on the lowest floor of a sturdy site-built building.",
                            tornadoDetection = "RADAR INDICATED",
                            tornadoDamageThreat = null,
                            tstormDamageThreat = null,
                            maxWindMph = 70, maxHailIn = 1.0,
                            isEmergency = false, isPds = false, isConfirmedTornado = false,
                            motion = StormMotion(nowIso, 1.0, 240.0, toDeg, "ENE", 33.0, 38.0, s.lat, s.lon, s.lat, s.lon, emptyList(), "DRILL"),
                            centroid = s,
                            geometry = polyAround(s.lat, s.lon, toDeg, 26.0, 6.0),
                            isSeverePriority = true
                        )
                    ),
                    rawCells = listOf(
                        NexradCell(
                            cellKey = "KSGF-D1", radarId = "KSGF", nexrad = "SGF", stormId = "D1",
                            lat = s.lat, lon = s.lon, valid = nowIso,
                            tvs = "NONE", hasTvs = false, meso = "5", mesoRank = 5, rotationScore = 68,
                            maxDbz = 63.0, maxDbzHeightKft = 11.0, vil = 48.0, topKft = 44.0,
                            hailIn = 1.0, posh = 60, poh = 90,
                            fromDeg = 240.0, toDeg = toDeg, toCompass = "ENE",
                            speedKt = 33.0, speedMph = 38.0, radarRangeMi = 76.0, beamHeightFt = 7800
                        )
                    ),
                    lsrReports = emptyList(),
                    spcWatches = emptyList()
                )
            }
            "ef5_emergency" -> {
                val s = GeoMath.destinationPoint(centerLat, centerLon, 225.0, 26.0)
                val toDeg = 45.0
                DrillPayload(
                    scenario = scenario,
                    alerts = listOf(
                        NwsAlert(
                            id = "drill-tor-ef5",
                            event = "Tornado Warning",
                            category = "tornado_emergency",
                            severity = "Extreme",
                            urgency = "Immediate",
                            certainty = "Observed",
                            headline = "[DRILL] TORNADO EMERGENCY — Confirmed Large Violent Wedge Moving NE @ 45 mph",
                            areaDesc = "Local Storm Corridor (DRILL)",
                            senderName = "NWS (SIMULATED DRILL)",
                            sent = nowIso, effective = nowIso, expires = expIso, ends = expIso,
                            description = "[SIMULATED DRILL] TORNADO EMERGENCY. CONFIRMED LARGE AND EXTREMELY DANGEROUS TORNADO with debris ball moving NE at 45 mph. CATASTROPHIC damage threat.",
                            instruction = "Underground shelter or FEMA safe room required.",
                            tornadoDetection = "OBSERVED",
                            tornadoDamageThreat = "CATASTROPHIC",
                            tstormDamageThreat = null,
                            maxWindMph = 150, maxHailIn = 2.75,
                            isEmergency = true, isPds = true, isConfirmedTornado = true,
                            motion = StormMotion(nowIso, 1.0, 225.0, toDeg, "NE", 39.0, 45.0, s.lat, s.lon, s.lat, s.lon, emptyList(), "DRILL"),
                            centroid = s,
                            geometry = polyAround(s.lat, s.lon, toDeg, 38.0, 7.5),
                            isSeverePriority = true
                        )
                    ),
                    rawCells = listOf(
                        NexradCell(
                            cellKey = "KSGF-X9", radarId = "KSGF", nexrad = "SGF", stormId = "X9",
                            lat = s.lat, lon = s.lon, valid = nowIso,
                            tvs = "TVS", hasTvs = true, meso = "9", mesoRank = 9, rotationScore = 99,
                            maxDbz = 71.0, maxDbzHeightKft = 14.0, vil = 76.0, topKft = 58.0,
                            hailIn = 2.75, posh = 100, poh = 100,
                            fromDeg = 225.0, toDeg = toDeg, toCompass = "NE",
                            speedKt = 39.0, speedMph = 45.0, radarRangeMi = 82.0, beamHeightFt = 8500
                        )
                    ),
                    lsrReports = listOf(
                        LsrReport(
                            id = "drill-lsr-1", typeCode = "T", typeName = "Tornado", category = "tornado",
                            magnitude = null, unit = "", city = "Upstream Spotter (DRILL)", county = "County",
                            state = "US", source = "Trained Spotter (DRILL)",
                            remark = "[SIMULATED DRILL] Large violent wedge tornado on the ground with debris cloud.",
                            valid = nowIso, ageMin = 2.0, lat = s.lat, lon = s.lon
                        )
                    ),
                    spcWatches = emptyList()
                )
            }
            else -> {
                // passing_south anti-false-alarm test
                val s = GeoMath.destinationPoint(centerLat, centerLon, 200.0, 15.0)
                val toDeg = 90.0
                DrillPayload(
                    scenario = "passing_south",
                    alerts = listOf(
                        NwsAlert(
                            id = "drill-passing-south",
                            event = "Tornado Warning",
                            category = "tornado_warning",
                            severity = "Extreme",
                            urgency = "Immediate",
                            certainty = "Observed",
                            headline = "[DRILL] Tornado Warning 15 mi South — Moving East (Passing Well South)",
                            areaDesc = "South Corridor (DRILL)",
                            senderName = "NWS (SIMULATED DRILL)",
                            sent = nowIso, effective = nowIso, expires = expIso, ends = expIso,
                            description = "[SIMULATED DRILL] Storm moving due east at 35 mph, well south of your pin.",
                            instruction = "Take shelter inside warning area.",
                            tornadoDetection = "RADAR INDICATED",
                            tornadoDamageThreat = null,
                            tstormDamageThreat = null,
                            maxWindMph = 65, maxHailIn = 1.0,
                            isEmergency = false, isPds = false, isConfirmedTornado = false,
                            motion = StormMotion(nowIso, 1.0, 270.0, toDeg, "E", 30.0, 35.0, s.lat, s.lon, s.lat, s.lon, emptyList(), "DRILL"),
                            centroid = s,
                            geometry = polyAround(s.lat, s.lon, toDeg, 25.0, 5.0),
                            isSeverePriority = true
                        )
                    ),
                    rawCells = emptyList(),
                    lsrReports = emptyList(),
                    spcWatches = emptyList()
                )
            }
        }
    }
}
