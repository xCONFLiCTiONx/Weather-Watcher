package com.xconflictionx.weatherwatcher.storm.engine

import com.xconflictionx.weatherwatcher.storm.data.*
import kotlin.math.max

data class FusedStormResult(
    val cells: List<NexradCell>,
    val likelyCores: List<LikelyCore>
)

/**
 * Exact 1:1 port of xStormTracker backend/tracking/storm_engine.py:
 * Multi-radar storm cell deduplication and Likely Tornado Core estimation engine.
 */
object StormFusionEngine {

    fun deduplicateNexradCells(cells: List<NexradCell>, clusterRadiusMi: Double = 8.5): List<NexradCell> {
        if (cells.isEmpty()) return emptyList()

        val ordered = cells.sortedWith(
            compareByDescending<NexradCell> {
                when (it.tvs) {
                    "TVS" -> 2
                    "ETVS" -> 1
                    else -> 0
                }
            }
                .thenByDescending { it.mesoRank }
                .thenByDescending { it.maxDbz }
                .thenBy { it.beamHeightFt }
        )

        val clusters = mutableListOf<NexradCell>()
        for (cell in ordered) {
            val matchIdx = clusters.indexOfFirst { cl ->
                GeoMath.haversineMi(cl.lat, cl.lon, cell.lat, cell.lon) <= clusterRadiusMi
            }
            if (matchIdx == -1) {
                clusters.add(cell.copy(radarsTracking = listOf(cell.radarId), radarCount = 1))
            } else {
                var m = clusters[matchIdx]
                val radars = if (cell.radarId !in m.radarsTracking) m.radarsTracking + cell.radarId else m.radarsTracking
                var lat = m.lat
                var lon = m.lon
                var beamHeightFt = m.beamHeightFt
                var radarRangeMi = m.radarRangeMi
                var radarId = m.radarId

                if (cell.beamHeightFt + 1500 < m.beamHeightFt && cell.maxDbz >= m.maxDbz - 8.0) {
                    lat = cell.lat
                    lon = cell.lon
                    beamHeightFt = cell.beamHeightFt
                    radarRangeMi = cell.radarRangeMi
                    radarId = cell.radarId
                }

                val tvs = if (cell.tvs == "TVS" || (cell.tvs == "ETVS" && m.tvs == "NONE")) cell.tvs else m.tvs
                val hasTvs = m.hasTvs || tvs == "TVS" || tvs == "ETVS"
                val mesoRank = if (cell.mesoRank > m.mesoRank) cell.mesoRank else m.mesoRank
                val meso = if (cell.mesoRank > m.mesoRank) cell.meso else m.meso

                val useCellMotion = m.toDeg == null && cell.toDeg != null
                clusters[matchIdx] = m.copy(
                    lat = lat,
                    lon = lon,
                    beamHeightFt = beamHeightFt,
                    radarRangeMi = radarRangeMi,
                    radarId = radarId,
                    radarsTracking = radars,
                    radarCount = radars.size,
                    tvs = tvs,
                    hasTvs = hasTvs,
                    meso = meso,
                    mesoRank = mesoRank,
                    rotationScore = max(m.rotationScore, cell.rotationScore),
                    maxDbz = max(m.maxDbz, cell.maxDbz),
                    vil = max(m.vil, cell.vil),
                    topKft = max(m.topKft, cell.topKft),
                    hailIn = max(m.hailIn, cell.hailIn),
                    posh = max(m.posh, cell.posh),
                    toDeg = if (useCellMotion) cell.toDeg else m.toDeg,
                    fromDeg = if (useCellMotion) cell.fromDeg else m.fromDeg,
                    toCompass = if (useCellMotion) cell.toCompass else m.toCompass,
                    speedMph = if (useCellMotion) cell.speedMph else m.speedMph,
                    speedKt = if (useCellMotion) cell.speedKt else m.speedKt
                )
            }
        }
        return clusters
    }

    fun classifyIntensityBand(
        isEmergency: Boolean = false,
        isPds: Boolean = false,
        damageThreat: String? = null,
        confirmed: Boolean = false,
        hasTvs: Boolean = false,
        mesoRank: Int = 0,
        windMph: Int? = null,
        hailIn: Double? = null,
        isTornadoWarning: Boolean = false,
        isSevereWarning: Boolean = false
    ): IntensityBand {
        val dmg = (damageThreat ?: "").uppercase()
        if (isEmergency || (isTornadoWarning && dmg == "CATASTROPHIC")) {
            return IntensityBand(
                code = "violent_emergency",
                label = "VIOLENT TORNADO EMERGENCY (EF4-EF5 Potential)",
                short = "EF4-EF5 Risk",
                severityRank = 5,
                colorHex = "#FF00CC",
                shelterClass = "underground_or_relocate"
            )
        }
        if ((isTornadoWarning && (isPds || dmg == "CONSIDERABLE")) || (confirmed && (hasTvs || mesoRank >= 6))) {
            return IntensityBand(
                code = "strong_considerable",
                label = "STRONG / CONSIDERABLE TORNADO (EF2-EF3+ Potential)",
                short = "EF2-EF3+ Risk",
                severityRank = 4,
                colorHex = "#FF1744",
                shelterClass = "underground_preferred"
            )
        }
        if (confirmed || isTornadoWarning) {
            return IntensityBand(
                code = "tornado_standard",
                label = if (confirmed) "CONFIRMED TORNADO" else "RADAR-INDICATED TORNADO (EF0-EF2 Typical)",
                short = if (confirmed) "Confirmed TOR" else "EF0-EF2 Risk",
                severityRank = 3,
                colorHex = "#FF3D00",
                shelterClass = "sturdy_building"
            )
        }
        if (hasTvs || mesoRank >= 5) {
            return IntensityBand(
                code = "tight_rotation",
                label = if (isSevereWarning) "TIGHT RADAR ROTATION / TVS (Monitor Closely)" else "TIGHT RADAR ROTATION / TVS (Unwarned Spinup Watch)",
                short = "Tight Rotation",
                severityRank = if (hasTvs) 3 else 2,
                colorHex = "#FF6D00",
                shelterClass = "sturdy_building_ready"
            )
        }
        if (isSevereWarning || (windMph != null && windMph >= 60) || (hailIn != null && hailIn >= 1.0)) {
            val dest = (windMph ?: 0) >= 80 || dmg == "DESTRUCTIVE"
            val cons = dmg == "CONSIDERABLE" || (windMph ?: 0) >= 70 || (hailIn ?: 0.0) >= 1.75
            return IntensityBand(
                code = if (dest) "destructive_wind" else "severe_storm",
                label = when {
                    dest -> "DESTRUCTIVE SEVERE STORM (${windMph ?: 80}+ mph Wind)"
                    cons -> "CONSIDERABLE SEVERE STORM (${windMph ?: 70} mph / ${hailIn ?: 1.75}\" Hail)"
                    else -> "SEVERE STORM CORE (RV-Hazardous Wind/Hail)"
                },
                short = when {
                    dest -> "${windMph ?: 80}+ mph Wind"
                    cons -> "Severe+ Hail/Wind"
                    else -> "Severe Core"
                },
                severityRank = if (dest) 3 else 2,
                colorHex = if (dest) "#FF8F00" else "#FFAB00",
                shelterClass = "sturdy_building"
            )
        }
        if (mesoRank >= 3) {
            return IntensityBand(
                code = "moderate_rotation",
                label = "MODERATE MESOCYCLONE (Meso $mesoRank — Monitor)",
                short = "Meso $mesoRank",
                severityRank = 1,
                colorHex = "#FFD600",
                shelterClass = "monitor"
            )
        }
        return IntensityBand(
            code = "broad_rotation",
            label = "WEAK / BROAD ROTATION OR ORDINARY CELL",
            short = "Weak/Broad",
            severityRank = 0,
            colorHex = "#29B6F6",
            shelterClass = "monitor"
        )
    }

    fun fuseStormTracks(
        alerts: List<NwsAlert>,
        rawCells: List<NexradCell>,
        lsrReports: List<LsrReport>,
        trails: Map<String, List<GeoPoint>> = emptyMap()
    ): FusedStormResult {
        val cells = deduplicateNexradCells(rawCells).map { c ->
            val cone = GeoMath.buildForecastCone(c.lat, c.lon, c.toDeg, c.speedMph, baseRadiusMi = 2.0, spreadDeg = 14.0)
            c.copy(
                trail = trails[c.cellKey] ?: emptyList(),
                forecastTrack = cone.track,
                forecastCone = cone.cone,
                intensity = classifyIntensityBand(hasTvs = c.hasTvs, mesoRank = c.mesoRank, hailIn = c.hailIn)
            )
        }

        val likelyCores = mutableListOf<LikelyCore>()
        val usedCellKeys = mutableSetOf<String>()

        val recentTorLsrs = lsrReports.filter {
            (it.category == "tornado" || it.category == "funnel") && it.ageMin != null && it.ageMin <= 25.0
        }

        for (al in alerts) {
            if (al.category !in setOf("tornado_emergency", "tornado_warning", "severe_warning")) continue
            val isTor = al.category == "tornado_emergency" || al.category == "tornado_warning"
            val geom = al.geometry
            val motion = al.motion

            var bestCell: NexradCell? = null
            var bestScore = -1.0
            for (c in cells) {
                val inPoly = geom != null && GeoMath.pointInGeoJson(c.lat, c.lon, geom)
                val distMot = if (motion != null) GeoMath.haversineMi(motion.lat, motion.lon, c.lat, c.lon) else 999.0
                if (!inPoly && distMot > 15.0) continue
                val sc = c.rotationScore + (if (inPoly) 40.0 else 0.0) + max(0.0, 20.0 - distMot)
                if (sc > bestScore) {
                    bestScore = sc
                    bestCell = c
                }
            }

            var matchedLsr: LsrReport? = null
            for (r in recentTorLsrs) {
                val inPoly = geom != null && GeoMath.pointInGeoJson(r.lat, r.lon, geom)
                val distM = if (motion != null) GeoMath.haversineMi(motion.lat, motion.lon, r.lat, r.lon) else 999.0
                if (inPoly || distM <= 10.0) {
                    matchedLsr = r
                    break
                }
            }

            val toDeg: Double? = motion?.toDeg ?: bestCell?.toDeg
            val speedMph: Double? = motion?.speedMph ?: bestCell?.speedMph
            val beamFt: Int? = bestCell?.beamHeightFt

            val lat: Double
            val lon: Double
            val sourceBasis: String
            val confidence: String
            val coreRadiusMi: Double

            if (matchedLsr != null && matchedLsr.category == "tornado" && (matchedLsr.ageMin ?: 0.0) <= 15.0) {
                val age = matchedLsr.ageMin ?: 0.0
                val pt = if (toDeg != null && speedMph != null) {
                    GeoMath.destinationPoint(matchedLsr.lat, matchedLsr.lon, toDeg, speedMph * (age / 60.0))
                } else {
                    GeoPoint(matchedLsr.lat, matchedLsr.lon)
                }
                lat = pt.lat
                lon = pt.lon
                sourceBasis = "Confirmed Spotter Tornado (${age.toInt()}m ago, extrapolated)"
                confidence = "CONFIRMED"
                coreRadiusMi = GeoMath.roundTo(1.2 + age * 0.14, 1)
            } else if (bestCell != null && (bestCell.hasTvs || bestCell.mesoRank >= 4)) {
                lat = bestCell.lat
                lon = bestCell.lon
                sourceBasis = "NEXRAD ${bestCell.radarId} ${if (bestCell.hasTvs) "TVS" else "Meso ${bestCell.meso}"}" +
                    if (motion != null) " + NWS Core" else ""
                confidence = if (al.isConfirmedTornado) "CONFIRMED" else "HIGH"
                coreRadiusMi = if (bestCell.hasTvs) 1.8 else 2.4
                usedCellKeys.add(bestCell.cellKey)
            } else if (motion != null) {
                lat = motion.lat
                lon = motion.lon
                val age = motion.ageMin
                sourceBasis = "NWS Storm Core Vector (${age.toInt()}m old, extrapolated)"
                confidence = if (al.isConfirmedTornado) "CONFIRMED" else "HIGH"
                coreRadiusMi = GeoMath.roundTo(1.8 + age * 0.14, 1)
                if (bestCell != null) usedCellKeys.add(bestCell.cellKey)
            } else if (bestCell != null) {
                lat = bestCell.lat
                lon = bestCell.lon
                sourceBasis = "NEXRAD ${bestCell.radarId} Storm Centroid"
                confidence = "MODERATE"
                coreRadiusMi = 3.0
                usedCellKeys.add(bestCell.cellKey)
            } else if (al.centroid != null) {
                lat = al.centroid.lat
                lon = al.centroid.lon
                sourceBasis = "NWS Warning Polygon Center"
                confidence = "MODERATE"
                coreRadiusMi = 4.5
            } else {
                continue
            }

            val intensity = classifyIntensityBand(
                isEmergency = al.isEmergency,
                isPds = al.isPds,
                damageThreat = al.tornadoDamageThreat ?: al.tstormDamageThreat,
                confirmed = al.isConfirmedTornado || (matchedLsr != null && matchedLsr.category == "tornado"),
                hasTvs = bestCell?.hasTvs == true,
                mesoRank = bestCell?.mesoRank ?: 0,
                windMph = al.maxWindMph,
                hailIn = al.maxHailIn ?: bestCell?.hailIn,
                isTornadoWarning = isTor,
                isSevereWarning = al.category == "severe_warning"
            )

            val cone = GeoMath.buildForecastCone(
                lat, lon, toDeg, speedMph,
                baseRadiusMi = coreRadiusMi,
                spreadDeg = if (isTor) 13.0 else 16.0
            )

            likelyCores.add(
                LikelyCore(
                    coreId = if (al.id.isNotEmpty()) "warn-${al.id.takeLast(16)}" else "warn-${likelyCores.size}",
                    kind = if (isTor) "tornado_core" else "severe_core",
                    title = al.event,
                    alertId = al.id,
                    category = al.category,
                    lat = GeoMath.roundTo(lat, 5),
                    lon = GeoMath.roundTo(lon, 5),
                    coreRadiusMi = coreRadiusMi,
                    confidence = confidence,
                    sourceBasis = sourceBasis,
                    toDeg = toDeg,
                    toCompass = GeoMath.degToCompass(toDeg),
                    speedMph = speedMph,
                    isConfirmed = al.isConfirmedTornado || (matchedLsr != null && matchedLsr.category == "tornado"),
                    isEmergency = al.isEmergency,
                    isPds = al.isPds,
                    tornadoDetection = al.tornadoDetection,
                    damageThreat = al.tornadoDamageThreat ?: al.tstormDamageThreat,
                    maxWindMph = al.maxWindMph,
                    maxHailIn = al.maxHailIn ?: bestCell?.hailIn,
                    tvs = bestCell?.tvs ?: "NONE",
                    meso = bestCell?.meso ?: "NONE",
                    mesoRank = bestCell?.mesoRank ?: 0,
                    maxDbz = bestCell?.maxDbz,
                    vil = bestCell?.vil,
                    radarId = bestCell?.radarId,
                    radarsTracking = bestCell?.radarsTracking ?: emptyList(),
                    beamHeightFt = beamFt,
                    intensity = intensity,
                    forecastTrack = cone.track,
                    forecastCone = cone.cone,
                    trail = bestCell?.trail ?: emptyList(),
                    expires = al.expires,
                    areaDesc = al.areaDesc,
                    linePoints = motion?.linePoints ?: emptyList()
                )
            )
        }

        // Elevate unwarned NEXRAD cells with TVS or strong Mesocyclone (mesoRank >= 4)
        for (c in cells) {
            if (c.cellKey in usedCellKeys) continue
            if (!c.hasTvs && c.mesoRank < 4) continue
            val intensity = classifyIntensityBand(hasTvs = c.hasTvs, mesoRank = c.mesoRank, hailIn = c.hailIn)
            likelyCores.add(
                LikelyCore(
                    coreId = "cell-${c.cellKey}",
                    kind = "unwarned_rotation",
                    title = "Unwarned ${if (c.hasTvs) "TVS" else "Mesocyclone"} (${c.cellKey})",
                    alertId = null,
                    category = "unwarned_rotation",
                    lat = c.lat,
                    lon = c.lon,
                    coreRadiusMi = if (c.hasTvs) 2.2 else 3.0,
                    confidence = if (c.hasTvs) "HIGH" else "MODERATE",
                    sourceBasis = "NEXRAD ${c.radarId} ${if (c.hasTvs) "TVS" else "Meso ${c.meso}"} (Beam ${"%,d".format(c.beamHeightFt)} ft)",
                    toDeg = c.toDeg,
                    toCompass = c.toCompass,
                    speedMph = c.speedMph,
                    isConfirmed = false,
                    isEmergency = false,
                    isPds = false,
                    tornadoDetection = null,
                    damageThreat = null,
                    maxWindMph = null,
                    maxHailIn = c.hailIn,
                    tvs = c.tvs,
                    meso = c.meso,
                    mesoRank = c.mesoRank,
                    maxDbz = c.maxDbz,
                    vil = c.vil,
                    radarId = c.radarId,
                    radarsTracking = c.radarsTracking,
                    beamHeightFt = c.beamHeightFt,
                    intensity = intensity,
                    forecastTrack = c.forecastTrack,
                    forecastCone = c.forecastCone,
                    trail = c.trail,
                    expires = null,
                    areaDesc = ""
                )
            )
        }

        likelyCores.sortWith(
            compareByDescending<LikelyCore> { it.intensity.severityRank }
                .thenByDescending { if (it.isConfirmed) 1 else 0 }
                .thenByDescending { it.mesoRank }
        )

        return FusedStormResult(cells = cells, likelyCores = likelyCores)
    }
}
