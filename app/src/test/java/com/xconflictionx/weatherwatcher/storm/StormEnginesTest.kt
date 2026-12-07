package com.xconflictionx.weatherwatcher.storm

import com.xconflictionx.weatherwatcher.storm.data.*
import com.xconflictionx.weatherwatcher.storm.engine.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class StormEnginesTest {

    @Test
    fun testEventMotionFromToDirection() {
        // 234DEG means FROM WSW -> moving TOWARD NE (54 deg)
        val now = Instant.parse("2026-12-06T01:49:00Z")
        val mot = StormCollectors.parseEventMotion(
            listOf("2026-12-06T01:39:00-00:00...storm...234DEG...33KT...37.47,-92.42"),
            now = now
        )
        assertNotNull(mot)
        assertEquals(234.0, mot!!.fromDeg, 0.1)
        assertEquals(54.0, mot.toDeg, 0.1)
        assertEquals("NE", mot.toCompass)
        assertEquals(10.0, mot.ageMin, 0.1)
        assertTrue(mot.lat > 37.47)
        assertTrue(mot.lon > -92.42)
    }

    @Test
    fun testCpaDirectHitVsPassingSouthVsReceding() {
        val homeLat = 35.4676
        val homeLon = -97.5164

        // 1) Direct hit: 20 mi SW moving NE (45 deg) at 40 mph -> CPA ~0 mi, ETA ~30 min
        val s1 = GeoMath.destinationPoint(homeLat, homeLon, 225.0, 20.0)
        val cpa1 = GeoMath.computeCpaAndEta(s1.lat, s1.lon, 45.0, 40.0, homeLat, homeLon)
        assertTrue(cpa1.approaching)
        assertTrue(cpa1.cpaMi < 0.6)
        assertEquals(30.0, cpa1.etaMin!!, 1.5)

        // 2) Passing well south: 15 mi SSW moving due East (90 deg) -> CPA ~14 mi S
        val s2 = GeoMath.destinationPoint(homeLat, homeLon, 200.0, 15.0)
        val cpa2 = GeoMath.computeCpaAndEta(s2.lat, s2.lon, 90.0, 35.0, homeLat, homeLon)
        assertTrue(cpa2.approaching)
        assertTrue(cpa2.cpaMi > 12.0)

        // 3) Moving away: 10 mi NE moving NE (45 deg)
        val s3 = GeoMath.destinationPoint(homeLat, homeLon, 45.0, 10.0)
        val cpa3 = GeoMath.computeCpaAndEta(s3.lat, s3.lon, 45.0, 35.0, homeLat, homeLon)
        assertFalse(cpa3.approaching)
        assertEquals("MOVING AWAY", cpa3.passingSide)
    }

    @Test
    fun testBeamHeightAt84Miles() {
        val bh = GeoMath.radarBeamHeightFt(84.2, 0.5, 1278.0)
        assertTrue("Beam height should be > 7000 ft, was $bh", bh > 7000)
        assertTrue("Beam height should be < 10500 ft, was $bh", bh < 10500)
    }

    @Test
    fun testMultiRadarDedup() {
        val c1 = NexradCell(
            cellKey = "KSGF-A1", radarId = "KSGF", nexrad = "SGF", stormId = "A1",
            lat = 36.20, lon = -92.50, valid = null,
            tvs = "NONE", hasTvs = false, meso = "4", mesoRank = 4, rotationScore = 54,
            maxDbz = 60.0, maxDbzHeightKft = 10.0, vil = 45.0, topKft = 42.0,
            hailIn = 1.0, posh = 50, poh = 80,
            fromDeg = 225.0, toDeg = 45.0, toCompass = "NE", speedKt = 30.4, speedMph = 35.0,
            radarRangeMi = 80.0, beamHeightFt = 8200
        )
        val c2 = c1.copy(
            cellKey = "KLZK-B2", radarId = "KLZK", nexrad = "LZK", stormId = "B2",
            lat = 36.22, lon = -92.48, tvs = "TVS", hasTvs = true, meso = "6", mesoRank = 6,
            rotationScore = 92, radarRangeMi = 100.0, beamHeightFt = 10800
        )
        val merged = StormFusionEngine.deduplicateNexradCells(listOf(c1, c2))
        assertEquals(1, merged.size)
        assertEquals("TVS", merged[0].tvs)
        assertEquals(2, merged[0].radarCount)
        assertEquals(8200, merged[0].beamHeightFt)
    }

    @Test
    fun testRvShelterTiersAndAntiFalseAlarm() {
        val loc = MonitoredLocation(
            id = "test-rv", name = "Test RV", lat = 35.4676, lon = -97.5164,
            shelterType = "rv", primaryRadar = "KTLX", alertRadiusMi = 60.0, earlyWarningRadiusMi = 90.0
        )

        // 1) Weak broad rotation (meso 2) approaching -> MUST stay Tier 0
        val s1 = GeoMath.destinationPoint(loc.lat, loc.lon, 225.0, 15.0)
        val weakCell = listOf(
            NexradCell(
                cellKey = "KSGF-W1", radarId = "KSGF", nexrad = "SGF", stormId = "W1",
                lat = s1.lat, lon = s1.lon, valid = null,
                tvs = "NONE", hasTvs = false, meso = "2", mesoRank = 2, rotationScore = 36,
                maxDbz = 52.0, maxDbzHeightKft = 8.0, vil = 20.0, topKft = 30.0,
                hailIn = 0.25, posh = 10, poh = 20,
                fromDeg = 225.0, toDeg = 45.0, toCompass = "NE", speedKt = 30.4, speedMph = 35.0,
                radarRangeMi = 80.0, beamHeightFt = 8200
            )
        )
        val fusedWeak = StormFusionEngine.fuseStormTracks(emptyList(), weakCell, emptyList())
        val assWeak = ThreatEngine.evaluateLocationThreat(
            loc, emptyList(), fusedWeak.likelyCores, fusedWeak.cells,
            emptyList(), emptyList(), SpcOutlooks(), emptyList()
        )
        assertEquals(0, assWeak.tier)
        assertTrue(assWeak.suppressedNoiseCount >= 1)

        // 2) Violent Tornado Emergency 30 mi SW moving NE @ 45 mph (~40 min ETA) -> Tier 4 EARLY UPGRADE
        val v = GeoMath.destinationPoint(loc.lat, loc.lon, 225.0, 30.0)
        val emAlert = listOf(
            NwsAlert(
                id = "em1", event = "Tornado Warning", category = "tornado_emergency",
                severity = "Extreme", urgency = "Immediate", certainty = "Observed",
                headline = "TORNADO EMERGENCY", areaDesc = "Test County", senderName = "NWS",
                sent = null, effective = null, expires = null, ends = null,
                description = "TORNADO EMERGENCY", instruction = "",
                tornadoDetection = "OBSERVED", tornadoDamageThreat = "CATASTROPHIC",
                tstormDamageThreat = null, maxWindMph = 160, maxHailIn = 2.75,
                isEmergency = true, isPds = true, isConfirmedTornado = true,
                motion = StormMotion(null, 1.0, 225.0, 45.0, "NE", 39.0, 45.0, v.lat, v.lon, v.lat, v.lon),
                centroid = v, geometry = null, isSeverePriority = true
            )
        )
        val fusedEm = StormFusionEngine.fuseStormTracks(emAlert, emptyList(), emptyList())
        val assEm = ThreatEngine.evaluateLocationThreat(
            loc, emAlert, fusedEm.likelyCores, fusedEm.cells,
            emptyList(), emptyList(), SpcOutlooks(), emptyList()
        )
        assertEquals(4, assEm.tier)
        assertTrue(assEm.isViolentThreat)
        assertTrue(assEm.shelterAdvice.contains("STILL HAVE TIME"))

        // 3) Severe Thunderstorm Warning with CONSIDERABLE tag must NOT be misclassified as EF2-EF3+ Tornado
        val svrBand = StormFusionEngine.classifyIntensityBand(
            isSevereWarning = true, isTornadoWarning = false,
            damageThreat = "CONSIDERABLE", windMph = 70, hailIn = 1.75, mesoRank = 3
        )
        assertEquals("severe_storm", svrBand.code)
        assertEquals(2, svrBand.severityRank)
    }
}
