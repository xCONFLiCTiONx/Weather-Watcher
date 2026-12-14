package com.xconflictionx.weatherwatcher.storm.engine

import com.xconflictionx.weatherwatcher.storm.data.*
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Local-Area Meteorologist Evaluator & Strict Severe Alert Gate.
 * Exact 1:1 port of xStormTracker backend/tracking/meteorologist.py.
 */
object MeteorologistEngine {

    private val QUALIFYING_OUTLOOKS = setOf("SLGT", "ENH", "MDT", "HIGH", "SLIGHT", "ENHANCED", "MODERATE")
    private val QUALIFYING_TORN_PROBS = setOf("5%", "10%", "15%", "30%", "45%", "60%", "0.05", "0.10", "0.15", "0.30", "0.45", "0.60")
    private val UTC_DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC)

    private fun outlookIsSevere(label: String?): Boolean {
        if (label.isNullOrBlank()) return false
        val up = label.uppercase().trim()
        return QUALIFYING_OUTLOOKS.any { it in up }
    }

    private fun tornProbIsSevere(label: String?, isSig: Boolean): Boolean {
        if (isSig) return true
        if (label.isNullOrBlank()) return false
        val up = label.uppercase().trim()
        return QUALIFYING_TORN_PROBS.any { it in up }
    }

    fun evaluateMeteorologistInsight(
        location: MonitoredLocation,
        alerts: List<NwsAlert>,
        likelyCores: List<LikelyCore>,
        cells: List<NexradCell>,
        spcWatches: List<SpcWatch>,
        spcMcds: List<SpcMcd>,
        spcOutlooks: SpcOutlooks,
        lsrReports: List<LsrReport>,
        cellPersistence: Map<String, Int> = emptyMap(),
        cellTrends: Map<String, String> = emptyMap(),
        localWeather: LocalWeather? = null,
        surfaceObs: List<SurfaceObservation> = emptyList()
    ): MeteorologistInsight {
        val lat = location.lat
        val lon = location.lon
        val alertRadius = location.alertRadiusMi
        val earlyRadius = location.earlyWarningRadiusMi
        val nowInstant = Instant.now()
        val todayUtc = UTC_DATE_FMT.format(nowInstant)

        val qualifyingTriggers = mutableListOf<QualifyingTrigger>()
        val watchedLocalStorms = mutableListOf<WatchedLocalStorm>()
        val filteredReasons = mutableListOf<String>()

        // 1) Environment & SPC Severe Outlook / Watch Check (at exact pin)
        var spcCat: String? = null
        var spcTorn: String? = null
        var spcHail: String? = null
        var spcWind: String? = null
        var spcSigTorn = false

        for (f in spcOutlooks.cat) {
            if (GeoMath.pointInGeoJson(lat, lon, f.geometry)) {
                spcCat = f.label2.ifBlank { f.label }
            }
        }
        for (f in spcOutlooks.torn) {
            if (GeoMath.pointInGeoJson(lat, lon, f.geometry)) {
                if (f.isSignificant) spcSigTorn = true else spcTorn = f.label2.ifBlank { f.label }
            }
        }
        for (f in spcOutlooks.hail) {
            if (GeoMath.pointInGeoJson(lat, lon, f.geometry) && !f.isSignificant) {
                spcHail = f.label2.ifBlank { f.label }
            }
        }
        for (f in spcOutlooks.wind) {
            if (GeoMath.pointInGeoJson(lat, lon, f.geometry) && !f.isSignificant) {
                spcWind = f.label2.ifBlank { f.label }
            }
        }

        val localWatches = spcWatches.filter { GeoMath.pointInGeoJson(lat, lon, it.geometry) }
        val localMcds = spcMcds.filter { GeoMath.pointInGeoJson(lat, lon, it.geometry) }

        // 1b) Winter Weather Advisories & Upstream Thermal Contrast (Silent Close-Watch — NEVER triggers push alerts)
        val locZones = setOfNotNull(
            localWeather?.zoneUrl?.ifBlank { null },
            localWeather?.countyUrl?.ifBlank { null }
        )
        val watchedWinterAlerts = mutableListOf<WatchedWinterAlert>()
        for (al in alerts) {
            if (al.category !in setOf("winter_warning", "winter_watch", "winter_advisory", "cold_advisory")) continue
            val geom = al.geometry
            val insideW = (locZones.isNotEmpty() && al.affectedZones.any { it in locZones }) ||
                (geom != null && GeoMath.pointInGeoJson(lat, lon, geom))
            val distW = if (insideW) 0.0 else {
                (if (geom != null) GeoMath.minDistanceToGeometryMi(lat, lon, geom) else null)
                    ?: al.centroid?.let { GeoMath.haversineMi(lat, lon, it.lat, it.lon) }
            }
            if (insideW || (distW != null && distW <= earlyRadius)) {
                watchedWinterAlerts.add(
                    WatchedWinterAlert(
                        id = al.id,
                        event = al.event,
                        category = al.category,
                        headline = al.headline.ifBlank { al.event },
                        areaDesc = al.areaDesc,
                        expires = al.expires,
                        inArea = insideW,
                        distanceMi = distW?.let { GeoMath.roundTo(it, 1) } ?: 0.0
                    )
                )
            }
        }
        watchedWinterAlerts.sortWith(compareBy<WatchedWinterAlert>({ if (it.inArea) 0 else 1 }, { it.distanceMi }))

        val localWinterActive = watchedWinterAlerts.any { it.inArea }
        val thermalContrast = SurfaceCollector.analyzeThermalContrast(
            lat = lat,
            lon = lon,
            localWeather = localWeather,
            surfaceObs = surfaceObs,
            winterAdvisoryActive = localWinterActive
        )
        val closeWatchMode = watchedWinterAlerts.isNotEmpty() || thermalContrast.baroclinicWatch

        for (w in localWatches) {
            if (w.type in setOf("TOR", "SVR")) {
                qualifyingTriggers.add(
                    QualifyingTrigger(
                        kind = "severe_outlook",
                        tier = 2,
                        episodeKey = "watch:${location.id}:${w.type}:${w.number}",
                        title = "${w.label} in Your Area",
                        summary = "${location.name} is inside ${w.label}. Severe storms capable of tornadoes, damaging wind, or hail are possible.",
                        action = "Keep a close eye on live radar and have your shelter plan ready."
                    )
                )
            }
        }

        if (outlookIsSevere(spcCat) || tornProbIsSevere(spcTorn, spcSigTorn)) {
            val catTxt = spcCat ?: "Severe"
            val tornPart = buildString {
                if (!spcTorn.isNullOrBlank() || spcSigTorn) {
                    append("Tornado Risk: ")
                    append(spcTorn ?: "")
                    if (spcSigTorn) append(" (HATCHED EF2-5)")
                }
            }.trim()
            val paren = if (tornPart.isNotEmpty()) " ($tornPart)" else ""
            qualifyingTriggers.add(
                QualifyingTrigger(
                    kind = "severe_outlook",
                    tier = 2,
                    episodeKey = "outlook:${location.id}:$catTxt:${spcTorn ?: "0"}:$todayUtc",
                    title = "SPC Severe Outlook ($catTxt) — ${location.name}",
                    summary = "Your area is under an SPC Day 1 $catTxt severe weather outlook$paren.",
                    action = "Stay weather-aware today; severe storms, large hail, or tornadoes are possible in your area."
                )
            )
        }

        // 2) Official NWS Severe/Tornado Warnings in or approaching your area
        for (al in alerts) {
            val cat = al.category
            if (cat !in setOf("tornado_emergency", "tornado_warning", "severe_warning")) continue
            val geom = al.geometry
            val inside = geom != null && GeoMath.pointInGeoJson(lat, lon, geom)
            val mot = al.motion
            val cpa = mot?.let { GeoMath.computeCpaAndEta(it.lat, it.lon, it.toDeg, it.speedMph, lat, lon) }

            if (!inside) {
                val maxR = if ("tornado" in cat) earlyRadius else alertRadius
                if (cpa == null || cpa.distanceMi > maxR) continue
                if (!cpa.approaching || cpa.cpaMi > 8.0) continue
            }

            when (cat) {
                "tornado_emergency" -> {
                    val etaTxt = cpa?.etaMin?.let { " (ETA ~${it.roundToInt()} min)" } ?: ""
                    qualifyingTriggers.add(
                        QualifyingTrigger(
                            kind = "tornado",
                            tier = 4,
                            episodeKey = "nws:${location.id}:${al.id}",
                            title = "TORNADO EMERGENCY — ${location.name}",
                            summary = "${al.headline}$etaTxt",
                            action = "VIOLENT TORNADO THREAT: Move immediately to underground shelter / FEMA safe room or relocate out of path if >20m away."
                        )
                    )
                }
                "tornado_warning" -> {
                    val trigTier = if (al.isPds || al.tornadoDamageThreat in setOf("CONSIDERABLE", "CATASTROPHIC")) 4 else 3
                    val det = al.tornadoDetection ?: "RADAR INDICATED"
                    val locSummary = if (inside) {
                        "Inside warning polygon"
                    } else {
                        "Approaching ${cpa!!.distanceMi} mi ${cpa.bearingFromTargetCompass}, ETA ~${(cpa.etaMin ?: 0.0).roundToInt()}m"
                    }
                    qualifyingTriggers.add(
                        QualifyingTrigger(
                            kind = "tornado",
                            tier = trigTier,
                            episodeKey = "nws:${location.id}:${al.id}",
                            title = "TORNADO WARNING ($det) — ${location.name}",
                            summary = "$locSummary.",
                            action = "Leave RV/mobile home immediately and take shelter in a sturdy interior building."
                        )
                    )
                }
                "severe_warning" -> {
                    val hail = al.maxHailIn ?: 0.0
                    val wind = al.maxWindMph ?: 60
                    val kind = if (hail >= 1.0 && wind < 70) "hail" else "severe_storm"
                    val trigTier = if (wind >= 80 || al.tstormDamageThreat == "DESTRUCTIVE") 3 else 2
                    val locSummary = if (inside) {
                        "Inside warning polygon"
                    } else {
                        "Approaching ${cpa!!.distanceMi} mi ${cpa.bearingFromTargetCompass}, ETA ~${(cpa.etaMin ?: 0.0).roundToInt()}m"
                    }
                    qualifyingTriggers.add(
                        QualifyingTrigger(
                            kind = kind,
                            tier = trigTier,
                            episodeKey = "nws:${location.id}:${al.id}",
                            title = "SEVERE THUNDERSTORM WARNING ($wind mph / $hail\" hail) — ${location.name}",
                            summary = "$locSummary.",
                            action = "Move inside a sturdy site-built building before wind/hail arrives."
                        )
                    )
                }
            }
        }

        // 3) Local NEXRAD Storm Cell Deep Meteorologist Inspection
        for (c in cells) {
            val dist = GeoMath.haversineMi(lat, lon, c.lat, c.lon)
            if (dist > earlyRadius) continue

            val cpa = GeoMath.computeCpaAndEta(c.lat, c.lon, c.toDeg, c.speedMph, lat, lon)
            val ck = c.cellKey
            val scans = cellPersistence[ck] ?: 1
            val trend = cellTrends[ck] ?: "steady"
            val multiRadar = c.radarCount >= 2
            val persistent = scans >= 2 || multiRadar

            val hasTorSig = (c.hasTvs || c.mesoRank >= 5) && c.maxDbz >= 55.0 && c.vil >= 35.0
            val hasHailSig = c.hailIn >= 1.0 && c.posh >= 60 && c.vil >= 42.0 && c.maxDbz >= 58.0
            val hasWindSig = c.maxDbz >= 62.0 && c.vil >= 50.0 && c.speedMph >= 40.0

            val watchCandidate = hasTorSig || hasHailSig || hasWindSig ||
                c.mesoRank >= (if (closeWatchMode) 2 else 3) ||
                c.maxDbz >= (if (closeWatchMode) 44.0 else 55.0) ||
                c.hailIn >= (if (closeWatchMode) 0.5 else 0.75)
            if (!watchCandidate) continue

            val hitBand = max(5.0, 4.5 + dist * 0.08)
            val approachingUs = cpa.approaching && cpa.cpaMi <= hitBand && (cpa.etaMin == null || cpa.etaMin <= 60.0)

            var verdict = "WATCHING"
            var decisionDetail = ""
            var alertKind: String? = null

            when {
                !cpa.approaching -> {
                    verdict = "FILTERED — MOVING AWAY"
                    decisionDetail = "Moving away (${"%.1f".format(dist)} mi ${cpa.bearingFromTargetCompass})"
                    filteredReasons.add("$ck: moving away")
                }
                cpa.cpaMi > hitBand -> {
                    verdict = "WATCHING — PASSING ${cpa.passingSide}"
                    decisionDetail = "Projected miss by ~${"%.1f".format(cpa.cpaMi)} mi ${cpa.passingSide}"
                    filteredReasons.add("$ck: passing ${"%.1f".format(cpa.cpaMi)} mi ${cpa.passingSide}")
                }
                !(hasTorSig || hasHailSig || hasWindSig) -> {
                    if (closeWatchMode && approachingUs) {
                        verdict = "CLOSE WATCH — WINTER/FRONTAL"
                        decisionDetail = "Monitoring developing band closely (${c.maxDbz.roundToInt()} dBZ, VIL ${c.vil.roundToInt()}, Meso ${c.meso}) — no alert"
                    } else {
                        verdict = "FILTERED — BELOW SEVERE"
                        decisionDetail = "Below severe thresholds (${c.maxDbz.roundToInt()} dBZ, VIL ${c.vil.roundToInt()}, Hail ${c.hailIn}\")"
                    }
                }
                trend == "weakening" -> {
                    verdict = "FILTERED — WEAKENING"
                    decisionDetail = "Storm core losing reflectivity/rotation across scans"
                    filteredReasons.add("$ck: weakening trend")
                }
                !persistent -> {
                    verdict = "VERIFYING — 1ST SCAN"
                    decisionDetail = "Waiting for 2nd consecutive radar scan to rule out radar artifact"
                    filteredReasons.add("$ck: awaiting 2nd scan")
                }
                else -> {
                    val etaTxt = cpa.etaMin?.let { "~${it.roundToInt()} min" } ?: "imminent"
                    when {
                        hasTorSig -> {
                            verdict = "ALERT — ROTATION / TORNADO"
                            alertKind = "tornado"
                            val sigLbl = if (c.hasTvs) "TVS" else "Meso ${c.meso}"
                            decisionDetail = "Persistent $sigLbl + ${c.maxDbz.roundToInt()} dBZ heading for you ($etaTxt)"
                            qualifyingTriggers.add(
                                QualifyingTrigger(
                                    kind = "tornado",
                                    tier = if (c.hasTvs) 3 else 2,
                                    episodeKey = "cell-tor:${location.id}:$ck",
                                    title = "ROTATING STORM / $sigLbl — ${location.name}",
                                    summary = "Cell $ck (${"%.1f".format(dist)} mi ${cpa.bearingFromTargetCompass}, ${c.maxDbz.roundToInt()} dBZ, VIL ${c.vil.roundToInt()}) tracking toward you (CPA ${"%.1f".format(cpa.cpaMi)} mi, ETA $etaTxt).",
                                    action = "Confirmed on multiple scans — prepare to leave RV and move to sturdy interior shelter."
                                )
                            )
                        }
                        hasHailSig -> {
                            verdict = "ALERT — SEVERE HAIL"
                            alertKind = "hail"
                            decisionDetail = "${c.hailIn}\" hail (${c.posh}% POSH, VIL ${c.vil.roundToInt()}) approaching ($etaTxt)"
                            qualifyingTriggers.add(
                                QualifyingTrigger(
                                    kind = "hail",
                                    tier = 2,
                                    episodeKey = "cell-hail:${location.id}:$ck",
                                    title = "SEVERE HAIL (${c.hailIn}\") APPROACHING — ${location.name}",
                                    summary = "Cell $ck (${"%.1f".format(dist)} mi ${cpa.bearingFromTargetCompass}, ${c.posh}% POSH, ${c.maxDbz.roundToInt()} dBZ) tracking toward you (ETA $etaTxt).",
                                    action = "Move inside sturdy shelter and protect vehicles/RV skylights before hail core arrives."
                                )
                            )
                        }
                        hasWindSig -> {
                            verdict = "ALERT — SEVERE WIND CORE"
                            alertKind = "severe_storm"
                            decisionDetail = "Fast severe core (${c.maxDbz.roundToInt()} dBZ, VIL ${c.vil.roundToInt()}, ${c.speedMph} mph) approaching ($etaTxt)"
                            qualifyingTriggers.add(
                                QualifyingTrigger(
                                    kind = "severe_storm",
                                    tier = 2,
                                    episodeKey = "cell-wind:${location.id}:$ck",
                                    title = "SEVERE STORM CORE APPROACHING — ${location.name}",
                                    summary = "Fast intense core $ck (${"%.1f".format(dist)} mi ${cpa.bearingFromTargetCompass}, moving ${c.toCompass} @ ${c.speedMph} mph, ETA $etaTxt).",
                                    action = "Damaging wind gust potential — move inside a sturdy building before arrival."
                                )
                            )
                        }
                    }
                }
            }

            watchedLocalStorms.add(
                WatchedLocalStorm(
                    cellKey = ck,
                    radarId = c.radarId,
                    radarCount = c.radarCount,
                    distanceMi = GeoMath.roundTo(dist, 1),
                    bearing = cpa.bearingFromTargetCompass,
                    cpaMi = cpa.cpaMi,
                    etaMin = cpa.etaMin,
                    approaching = cpa.approaching,
                    passingSide = cpa.passingSide,
                    toCompass = c.toCompass,
                    speedMph = c.speedMph,
                    maxDbz = c.maxDbz,
                    vil = c.vil,
                    topKft = c.topKft,
                    hailIn = c.hailIn,
                    posh = c.posh,
                    tvs = c.tvs,
                    meso = c.meso,
                    mesoRank = c.mesoRank,
                    beamHeightFt = c.beamHeightFt,
                    scans = scans,
                    trend = trend,
                    verdict = verdict,
                    detail = decisionDetail,
                    alertKind = alertKind,
                    lat = c.lat,
                    lon = c.lon
                )
            )
        }

        // 4) Local Confirmed Severe Spotter Reports (within 25 mi, < 20 min old)
        for (r in lsrReports) {
            val ageMin = r.ageMin ?: continue
            if (ageMin > 20.0) continue
            val d = GeoMath.haversineMi(lat, lon, r.lat, r.lon)
            if (d > 25.0) continue
            when (r.category) {
                "tornado" -> {
                    qualifyingTriggers.add(
                        QualifyingTrigger(
                            kind = "tornado",
                            tier = 3,
                            episodeKey = "lsr-tor:${location.id}:${r.id}",
                            title = "CONFIRMED TORNADO ${"%.1f".format(d)} mi AWAY — ${location.name}",
                            summary = "Spotter tornado report ${ageMin.roundToInt()}m ago near ${r.city}: ${r.remark.ifBlank { "Confirmed tornado" }}.",
                            action = "Take shelter immediately in a sturdy interior building."
                        )
                    )
                }
                "hail" -> {
                    val mag = r.magnitude?.toDoubleOrNull() ?: 0.0
                    if (mag >= 1.0 && d <= 18.0) {
                        qualifyingTriggers.add(
                            QualifyingTrigger(
                                kind = "hail",
                                tier = 2,
                                episodeKey = "lsr-hail:${location.id}:${r.id}",
                                title = "CONFIRMED $mag\" HAIL ${"%.1f".format(d)} mi AWAY — ${location.name}",
                                summary = "Spotter reported $mag\" hail ${ageMin.roundToInt()}m ago near ${r.city}.",
                                action = "Severe hail reported nearby — move indoors away from windows."
                            )
                        )
                    }
                }
            }
        }

        watchedLocalStorms.sortWith(
            compareBy<WatchedLocalStorm>(
                { if (it.alertKind != null) 0 else if (it.approaching) 1 else 2 },
                { it.cpaMi },
                { it.distanceMi }
            )
        )
        qualifyingTriggers.sortByDescending { it.tier }

        val posture: String
        val postureLevel: Int
        when {
            qualifyingTriggers.any { it.kind == "tornado" } -> {
                posture = "TORNADO WARNING"
                postureLevel = if (qualifyingTriggers.any { it.tier >= 4 }) 4 else 3
            }
            qualifyingTriggers.any { it.kind in setOf("severe_storm", "hail") } -> {
                posture = "SEVERE STORM / HAIL WARNING"
                postureLevel = 2
            }
            qualifyingTriggers.any { it.kind == "severe_outlook" } -> {
                posture = "SEVERE OUTLOOK / WATCH"
                postureLevel = 1
            }
            closeWatchMode -> {
                posture = when {
                    thermalContrast.baroclinicWatch && watchedWinterAlerts.isNotEmpty() ->
                        "CLOSE WATCH — WINTER ADVISORY & WARM-FRONT CONTRAST"
                    watchedWinterAlerts.isNotEmpty() ->
                        "CLOSE WATCH — WINTER WEATHER ADVISORY (SILENT MONITOR)"
                    else ->
                        "CLOSE WATCH — UPSTREAM SW THERMAL CONTRAST"
                }
                postureLevel = 1
            }
            else -> {
                posture = "QUIET — NO SEVERE THREAT IN YOUR AREA"
                postureLevel = 0
            }
        }

        return MeteorologistInsight(
            locationId = location.id,
            locationName = location.name,
            alertRadiusMi = alertRadius,
            earlyWarningRadiusMi = earlyRadius,
            posture = posture,
            postureLevel = postureLevel,
            closeWatchMode = closeWatchMode,
            qualifyingTriggers = qualifyingTriggers,
            watchedWinterAlerts = watchedWinterAlerts.take(8),
            thermalContrast = thermalContrast,
            watchedLocalStorms = watchedLocalStorms.take(25),
            filteredCount = filteredReasons.size,
            environment = MeteorologistEnvironment(
                spcCategorical = spcCat ?: "None / General",
                spcTornado = spcTorn ?: "None",
                spcSigTornado = spcSigTorn,
                spcHail = spcHail ?: "None",
                spcWind = spcWind ?: "None",
                activeWatches = localWatches.map { it.label },
                activeMcds = localMcds.map { "MD #${it.number}: ${it.concerning}" },
                currentWx = localWeather?.current
            ),
            evaluatedAt = nowInstant.toString()
        )
    }
}
