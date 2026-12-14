package com.xconflictionx.weatherwatcher.storm.engine

import com.xconflictionx.weatherwatcher.storm.data.*
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class TierMeta(
    val name: String,
    val badge: String,
    val colorHex: String,
    val bgHex: String
)

/**
 * Exact 1:1 port of xStormTracker backend/tracking/threat_engine.py:
 * RV-Aware & Anti-False-Alarm Threat Assessment Engine.
 */
object ThreatEngine {

    val TIER_META: Map<Int, TierMeta> = mapOf(
        0 to TierMeta("ALL CLEAR", "ALL CLEAR", "#22C55E", "#0E2918"),
        1 to TierMeta("MONITOR / HEADS UP", "HEADS UP", "#38BDF8", "#0C4A6E"),
        2 to TierMeta("LEAVE RV -> STURDY BUILDING", "PREPARE / MOVE", "#F38020", "#2B1B0E"),
        3 to TierMeta("TAKE SHELTER NOW", "SHELTER NOW", "#EF4444", "#331417"),
        4 to TierMeta("VIOLENT TORNADO — UPGRADE SHELTER", "EXTREME / EF3-EF5 RISK", "#FF00CC", "#4C0519")
    )

    fun shelterAdvice(
        tier: Int,
        shelterType: String,
        etaMin: Double?,
        isViolent: Boolean,
        isWindOnly: Boolean,
        winterOnly: Boolean = false
    ): String {
        val isRv = shelterType == "rv"
        val isUnderground = shelterType == "underground"

        if (tier == 0) {
            return "No immediate severe storm threat to this location. Normal activity."
        }
        if (tier == 1) {
            if (winterOnly) {
                return "Winter weather / thermal boundary active — closely watching radar, surface temperatures, " +
                    "and upstream SW airmass for any transition to severe storms. No shelter alarm needed right now."
            }
            return if (isRv) {
                "Stay weather-aware. Charge phone/power bank, keep keys and shoes ready, and watch the live track. " +
                    "No need to leave the RV yet unless storms tighten or shift onto your track."
            } else {
                "Monitor incoming weather and active watches. No immediate shelter action required."
            }
        }
        if (tier == 2) {
            val etaStr = if (etaMin != null && etaMin > 0) " (~${etaMin.roundToInt()} min ETA)" else ""
            if (isRv) {
                return if (isWindOnly) {
                    "RV WIND/HAIL HAZARD$etaStr: Straight-line winds 60+ mph or large hail can overturn/damage an RV. " +
                        "Move inside a sturdy site-built building (laundromat / brick structure) before the leading edge arrives."
                } else {
                    "LEAVE RV FOR STURDY BUILDING$etaStr: Approaching rotation/EF0-EF1 threat. " +
                        "A sturdy site-built building interior (like the laundromat/restroom away from windows) is good protection for this level."
                }
            }
            return "Severe storm approaching$etaStr. Move indoors away from windows and monitor for tornado intensification."
        }
        if (tier == 3) {
            val etaStr = if (etaMin != null && etaMin > 0) " (~${etaMin.roundToInt()} min ETA)" else " — IMMINENT"
            return when {
                isRv -> "LEAVE RV IMMEDIATELY$etaStr: Do NOT ride this out in an RV. " +
                    "Get inside a sturdy site-built building (interior hallway/restroom/laundromat away from glass) or dedicated storm shelter NOW."
                isUnderground -> "MOVE TO UNDERGROUND SHELTER NOW$etaStr. Stay sheltered until the core passes."
                else -> "TAKE SHELTER NOW$etaStr: Move to the lowest interior room away from windows (bathroom/closet/hallway). Cover head/neck."
            }
        }

        // Tier 4 — Violent / PDS / Considerable / Catastrophic / EF3-EF5 signals
        if (isUnderground) {
            return "EXTREME TORNADO THREAT: Get into your underground shelter / FEMA safe room immediately and stay there until all clear."
        }
        if (etaMin != null && etaMin >= 20.0) {
            return "VIOLENT TORNADO POTENTIAL (~${etaMin.roundToInt()} min away — EF3-EF5 / PDS / Emergency signals): " +
                "Neither an RV NOR a basic above-ground building/laundromat is reliable against a direct violent tornado hit. " +
                "You STILL HAVE TIME: move NOW to an underground storm shelter/basement/FEMA safe room, " +
                "OR relocate perpendicular out of the projected path cone while roads are clear."
        }
        return "EXTREME IMMINENT TORNADO THREAT (< 20 min / OVERHEAD): DO NOT try to outrun this in a vehicle right now! " +
            "Get into the lowest, most reinforced underground or interior concrete shelter you can reach IMMEDIATELY."
    }

    fun evaluateLocationThreat(
        location: MonitoredLocation,
        alerts: List<NwsAlert>,
        likelyCores: List<LikelyCore>,
        cells: List<NexradCell>,
        spcWatches: List<SpcWatch>,
        spcMcds: List<SpcMcd>,
        spcOutlooks: SpcOutlooks,
        lsrReports: List<LsrReport>,
        quietBroadRotation: Boolean = true,
        localWeather: LocalWeather? = null,
        surfaceObs: List<SurfaceObservation> = emptyList()
    ): LocationAssessment {
        val lat = location.lat
        val lon = location.lon
        val shelterType = location.shelterType.ifBlank { "rv" }
        val alertRadius = location.alertRadiusMi
        val earlyRadius = location.earlyWarningRadiusMi

        var tier = 0
        var isViolentThreat = false
        var isWindOnly = true
        var primaryEta: Double? = null
        val reasons = mutableListOf<String>()
        val threats = mutableListOf<ThreatEntry>()
        val passingStorms = mutableListOf<ThreatEntry>()
        var suppressedNoiseCount = 0

        // 1) SPC Watches, MCDs, Outlooks
        val activeWatches = mutableListOf<SpcWatch>()
        for (w in spcWatches) {
            if (GeoMath.pointInGeoJson(lat, lon, w.geometry)) {
                activeWatches.add(w)
                if (w.type == "TOR") {
                    tier = max(tier, 1)
                    reasons.add(
                        "Inside ${if (w.isPds) "PDS " else ""}${w.label}" +
                            if (w.isPds) " (HIGH violent tornado environment)" else ""
                    )
                } else if (w.type == "SVR") {
                    tier = max(tier, 1)
                    reasons.add("Inside ${w.label}")
                }
            }
        }

        val activeMcds = spcMcds.filter { GeoMath.pointInGeoJson(lat, lon, it.geometry) }
        if (activeMcds.isNotEmpty()) {
            tier = max(tier, 1)
            reasons.add("Inside SPC Mesoscale Discussion #${activeMcds[0].number} (${activeMcds[0].concerning})")
        }

        var spcCat: String? = null
        var spcTorn: String? = null
        var spcSigTorn = false
        for (f in spcOutlooks.cat) {
            if (GeoMath.pointInGeoJson(lat, lon, f.geometry)) {
                spcCat = f.label2.ifBlank { f.label }
            }
        }
        for (f in spcOutlooks.torn) {
            if (GeoMath.pointInGeoJson(lat, lon, f.geometry)) {
                val lbl = f.label2.ifBlank { f.label }
                if (f.isSignificant) spcSigTorn = true else spcTorn = lbl
            }
        }

        // 2) Official NWS Alerts containing or near location
        val insideWarnings = mutableListOf<NwsAlert>()
        for (al in alerts) {
            if (al.category !in setOf(
                    "tornado_emergency", "tornado_warning", "severe_warning",
                    "flash_flood_warning", "tornado_watch", "severe_watch"
                )
            ) continue
            val geom = al.geometry
            val inside = geom != null && GeoMath.pointInGeoJson(lat, lon, geom)
            val distPoly = if (inside) 0.0 else GeoMath.minDistanceToGeometryMi(lat, lon, geom)
            if (!inside && (distPoly == null || distPoly > 25.0)) continue

            val mot = al.motion
            val cpaInfo = if (mot != null) {
                GeoMath.computeCpaAndEta(mot.lat, mot.lon, mot.toDeg, mot.speedMph, lat, lon)
            } else null

            if (inside) {
                insideWarnings.add(al)
                val alreadyPassed = cpaInfo != null && !cpaInfo.approaching && cpaInfo.distanceMi > 4.0
                when (al.category) {
                    "tornado_emergency" -> {
                        tier = max(tier, 4)
                        isViolentThreat = true
                        isWindOnly = false
                        cpaInfo?.etaMin?.let { eta -> primaryEta = primaryEta?.let { min(it, eta) } ?: eta }
                        reasons.add(0, "INSIDE TORNADO EMERGENCY (${al.headline})")
                    }
                    "tornado_warning" -> {
                        isWindOnly = false
                        val newT = when {
                            al.isPds || al.tornadoDamageThreat in setOf("CONSIDERABLE", "CATASTROPHIC") -> {
                                isViolentThreat = true
                                if (alreadyPassed) 3 else 4
                            }
                            alreadyPassed -> 2
                            else -> 3
                        }
                        tier = max(tier, newT)
                        if (cpaInfo != null && cpaInfo.approaching && cpaInfo.etaMin != null) {
                            primaryEta = primaryEta?.let { min(it, cpaInfo.etaMin) } ?: cpaInfo.etaMin
                        }
                        if (alreadyPassed) {
                            reasons.add(
                                "Inside Tornado Warning polygon, though reported storm core appears ${cpaInfo!!.distanceMi} mi away moving away — stay cautious until warning expires"
                            )
                        } else {
                            val det = al.tornadoDetection ?: "RADAR INDICATED"
                            val dmg = if (!al.tornadoDamageThreat.isNullOrBlank()) " / ${al.tornadoDamageThreat}" else ""
                            reasons.add(0, "INSIDE TORNADO WARNING ($det$dmg)")
                        }
                    }
                    "severe_warning" -> {
                        val wind = al.maxWindMph ?: 60
                        if (!alreadyPassed) {
                            if (wind >= 80 || al.tstormDamageThreat == "DESTRUCTIVE") {
                                tier = max(tier, if (shelterType == "rv") 3 else 2)
                                reasons.add("INSIDE DESTRUCTIVE Severe T-Storm Warning ($wind mph gusts)")
                            } else {
                                tier = max(tier, if (shelterType == "rv") 2 else 1)
                                reasons.add("INSIDE Severe T-Storm Warning ($wind mph gusts — RV unsafe)")
                            }
                        } else {
                            tier = max(tier, 1)
                        }
                    }
                    "flash_flood_warning" -> {
                        tier = max(tier, if (shelterType == "rv") 2 else 1)
                        reasons.add("INSIDE Flash Flood Warning — avoid low-lying RV park/creek crossings")
                    }
                    "tornado_watch", "severe_watch" -> {
                        tier = max(tier, 1)
                    }
                }
            }
        }

        // 2b) Track Winter Weather Advisories / Watches / Warnings (Close-Watch, NO alarm spam!)
        val locZones = setOfNotNull(
            localWeather?.zoneUrl?.ifBlank { null },
            localWeather?.countyUrl?.ifBlank { null }
        )
        val localWinterAlerts = mutableListOf<WinterAlertSummary>()
        val nearbyWinterAlerts = mutableListOf<WinterAlertSummary>()
        for (al in alerts) {
            if (al.category !in setOf("winter_warning", "winter_watch", "winter_advisory", "cold_advisory")) continue
            val geom = al.geometry
            val insideW = (locZones.isNotEmpty() && al.affectedZones.any { it in locZones }) ||
                (geom != null && GeoMath.pointInGeoJson(lat, lon, geom))
            if (insideW) {
                localWinterAlerts.add(
                    WinterAlertSummary(
                        id = al.id,
                        event = al.event,
                        category = al.category,
                        headline = al.headline.ifBlank { al.event },
                        areaDesc = al.areaDesc,
                        expires = al.expires
                    )
                )
            } else {
                val distW = (if (geom != null) GeoMath.minDistanceToGeometryMi(lat, lon, geom) else null)
                    ?: al.centroid?.let { GeoMath.haversineMi(lat, lon, it.lat, it.lon) }
                if (distW != null && distW <= earlyRadius) {
                    nearbyWinterAlerts.add(
                        WinterAlertSummary(
                            id = al.id,
                            event = al.event,
                            category = al.category,
                            headline = al.headline.ifBlank { al.event },
                            areaDesc = al.areaDesc,
                            expires = al.expires,
                            distanceMi = GeoMath.roundTo(distW, 1)
                        )
                    )
                }
            }
        }

        val thermalContrast = SurfaceCollector.analyzeThermalContrast(
            lat = lat,
            lon = lon,
            localWeather = localWeather,
            surfaceObs = surfaceObs,
            winterAdvisoryActive = localWinterAlerts.isNotEmpty()
        )

        val hadSevereTier = tier > 0
        if (localWinterAlerts.isNotEmpty()) {
            tier = max(tier, 1)
            for (wa in localWinterAlerts.take(2)) {
                reasons.add("${wa.event} active for your area — watching weather closely (silent monitor)")
            }
        }
        if (thermalContrast.baroclinicWatch) {
            tier = max(tier, 1)
            reasons.add(thermalContrast.summary)
        }

        // 3) Evaluate every Likely Tornado / Severe Core by CPA & ETA
        for (core in likelyCores) {
            val cpa = GeoMath.computeCpaAndEta(core.lat, core.lon, core.toDeg, core.speedMph, lat, lon)
            val dist = cpa.distanceMi
            if (dist > earlyRadius) continue

            val sevRank = core.intensity.severityRank
            val cpaMi = cpa.cpaMi
            val etaMin = cpa.etaMin
            val approaching = cpa.approaching

            val hitBandMi = max(core.coreRadiusMi + 2.5, 4.5 + dist * 0.08)
            val nearBandMi = hitBandMi + 5.0

            fun makeEntry(verdict: String) = ThreatEntry(
                coreId = core.coreId,
                title = core.title,
                kind = core.kind,
                intensity = core.intensity,
                confidence = core.confidence,
                sourceBasis = core.sourceBasis,
                lat = core.lat,
                lon = core.lon,
                distanceMi = dist,
                bearingCompass = cpa.bearingFromTargetCompass,
                cpaMi = cpaMi,
                etaMin = etaMin,
                approaching = approaching,
                passingSide = cpa.passingSide,
                toCompass = core.toCompass,
                speedMph = core.speedMph,
                tvs = core.tvs,
                meso = core.meso,
                mesoRank = core.mesoRank,
                maxWindMph = core.maxWindMph,
                maxHailIn = core.maxHailIn,
                beamHeightFt = core.beamHeightFt,
                verdict = verdict
            )

            if (!approaching) {
                passingStorms.add(makeEntry("MOVING AWAY (${"%.1f".format(dist)} mi ${cpa.bearingFromTargetCompass})"))
                suppressedNoiseCount += 1
                continue
            }

            if (cpaMi > nearBandMi) {
                passingStorms.add(makeEntry("PASSING ${cpa.passingSide} (~${"%.1f".format(cpaMi)} mi miss — Monitor)"))
                if (sevRank >= 4 && dist <= alertRadius) {
                    tier = max(tier, 1)
                } else {
                    suppressedNoiseCount += 1
                }
                continue
            }

            val onDirectTrack = cpaMi <= hitBandMi
            var coreTier = 1
            var verdict = "MONITOR"

            when {
                sevRank >= 4 -> {
                    isViolentThreat = true
                    isWindOnly = false
                    if (onDirectTrack && (etaMin == null || etaMin <= 65.0)) {
                        coreTier = 4
                        verdict = "DIRECT VIOLENT TRACK — CPA ${"%.1f".format(cpaMi)} mi in ~${(etaMin ?: 0.0).roundToInt()} min"
                        reasons.add(
                            0,
                            "${core.intensity.short}: ${"%.1f".format(dist)} mi ${cpa.bearingFromTargetCompass}, moving ${core.toCompass} at ${core.speedMph} mph -> CPA ${"%.1f".format(cpaMi)} mi (${cpa.passingSide}) in ~${(etaMin ?: 0.0).roundToInt()} min"
                        )
                    } else if (etaMin != null && etaMin <= 75.0) {
                        coreTier = if (shelterType == "rv") 2 else 1
                        verdict = "NEARBY VIOLENT CORE — CPA ${"%.1f".format(cpaMi)} mi ${cpa.passingSide} (~${etaMin.roundToInt()}m)"
                        reasons.add(
                            "Strong tornado core passing close (${"%.1f".format(cpaMi)} mi ${cpa.passingSide}) in ~${etaMin.roundToInt()} min — watch for slight turn"
                        )
                    }
                }
                sevRank == 3 -> {
                    if (core.kind != "severe_core") isWindOnly = false
                    if (onDirectTrack && (etaMin == null || etaMin <= 22.0)) {
                        coreTier = 3
                        verdict = "DIRECT TRACK — SHELTER NOW (CPA ${"%.1f".format(cpaMi)} mi, ETA ~${(etaMin ?: 0.0).roundToInt()}m)"
                        reasons.add(
                            0,
                            "${core.title} (${core.sourceBasis}): ${"%.1f".format(dist)} mi ${cpa.bearingFromTargetCompass} -> CPA ${"%.1f".format(cpaMi)} mi in ~${(etaMin ?: 0.0).roundToInt()} min"
                        )
                    } else if (onDirectTrack && etaMin != null && etaMin <= 45.0) {
                        coreTier = 2
                        verdict = "APPROACHING — PREPARE/MOVE (CPA ${"%.1f".format(cpaMi)} mi, ETA ~${etaMin.roundToInt()}m)"
                        reasons.add(
                            "${core.title} tracking toward you: ${"%.1f".format(dist)} mi ${cpa.bearingFromTargetCompass}, ETA ~${etaMin.roundToInt()} min"
                        )
                    } else {
                        coreTier = 1
                        verdict = "UPSTREAM TRACK (ETA ~${(etaMin ?: 0.0).roundToInt()}m)"
                    }
                }
                sevRank == 2 -> {
                    if (onDirectTrack && (etaMin == null || etaMin <= 30.0)) {
                        coreTier = if (shelterType == "rv") 2 else 1
                        verdict = "APPROACHING SEVERE CORE (CPA ${"%.1f".format(cpaMi)} mi, ETA ~${(etaMin ?: 0.0).roundToInt()}m)"
                        reasons.add(
                            "Severe storm core (${"%.1f".format(dist)} mi ${cpa.bearingFromTargetCompass}) approaching in ~${(etaMin ?: 0.0).roundToInt()} min"
                        )
                    } else if (onDirectTrack && etaMin != null && etaMin <= 55.0) {
                        coreTier = 1
                        verdict = "DISTANT APPROACHING (ETA ~${etaMin.roundToInt()}m)"
                    }
                }
                else -> {
                    suppressedNoiseCount += 1
                    passingStorms.add(makeEntry("WEAK ROTATION — FILTERED"))
                    continue
                }
            }

            if (coreTier >= 2 && etaMin != null) {
                primaryEta = primaryEta?.let { min(it, etaMin) } ?: etaMin
            }
            tier = max(tier, coreTier)
            threats.add(makeEntry(verdict))
        }

        // 4) Count suppressed broad/weak NEXRAD cells within alertRadius
        for (c in cells) {
            if (c.mesoRank in 1..3 && !c.hasTvs) {
                if (GeoMath.haversineMi(lat, lon, c.lat, c.lon) <= alertRadius) {
                    suppressedNoiseCount += 1
                }
            }
        }

        // 5) Check very recent confirmed Tornado LSRs within 25 mi
        val nearbyTorLsrs = mutableListOf<LsrReport>()
        for (r in lsrReports) {
            if (r.category == "tornado" && r.ageMin != null && r.ageMin <= 20.0) {
                val d = GeoMath.haversineMi(lat, lon, r.lat, r.lon)
                if (d <= 25.0) {
                    nearbyTorLsrs.add(r.copy(distanceMi = GeoMath.roundTo(d, 1)))
                    if (d <= 12.0) {
                        tier = max(tier, 3)
                        isWindOnly = false
                        reasons.add(
                            0,
                            "CONFIRMED TORNADO REPORT ${"%.1f".format(d)} mi away (${r.ageMin.toInt()}m ago): ${r.remark.ifBlank { r.city }}"
                        )
                    }
                }
            }
        }

        val dedupReasons = reasons.distinct().take(8)
        threats.sortWith(compareByDescending<ThreatEntry> { it.intensity.severityRank }.thenBy { it.cpaMi })
        passingStorms.sortBy { it.distanceMi }

        val meta = TIER_META[tier] ?: TIER_META[0]!!
        val winterOnly = tier == 1 &&
            !hadSevereTier &&
            threats.isEmpty() &&
            activeWatches.isEmpty() &&
            activeMcds.isEmpty() &&
            (localWinterAlerts.isNotEmpty() || thermalContrast.baroclinicWatch)
        val advice = shelterAdvice(tier, shelterType, primaryEta, isViolentThreat, isWindOnly, winterOnly = winterOnly)

        return LocationAssessment(
            locationId = location.id,
            locationName = location.name,
            lat = lat,
            lon = lon,
            shelterType = shelterType,
            shelterLabel = StormConstants.SHELTER_PROFILES[shelterType]?.label ?: shelterType,
            primaryRadar = location.primaryRadar,
            tier = tier,
            statusLabel = if (winterOnly) "WINTER / FRONTAL CLOSE WATCH" else meta.name,
            badge = if (winterOnly) "CLOSE WATCH" else meta.badge,
            colorHex = meta.colorHex,
            bgHex = meta.bgHex,
            isViolentThreat = isViolentThreat,
            primaryEtaMin = primaryEta?.let { GeoMath.roundTo(it, 1) },
            shelterAdvice = advice,
            reasons = dedupReasons,
            activeThreats = threats.take(10),
            passingStorms = passingStorms.take(8),
            insideWarningCount = insideWarnings.size,
            insideWarnings = insideWarnings.map { InsideWarningSummary(it.id, it.event, it.category, it.expires) },
            activeWatches = activeWatches.map { it.label },
            activeMcds = activeMcds.map { "MD #${it.number}: ${it.concerning}" },
            spcOutlook = SpcLocationSummary(spcCat, spcTorn, spcSigTorn),
            nearbyTornadoReports = nearbyTorLsrs.take(5),
            suppressedNoiseCount = suppressedNoiseCount,
            winterWatch = WinterWatchSummary(
                active = localWinterAlerts.isNotEmpty() || nearbyWinterAlerts.isNotEmpty() || thermalContrast.baroclinicWatch,
                localAlerts = localWinterAlerts.take(6),
                nearbyAlerts = nearbyWinterAlerts.take(6)
            ),
            thermalContrast = thermalContrast,
            isSilentCloseWatch = winterOnly
        )
    }
}
