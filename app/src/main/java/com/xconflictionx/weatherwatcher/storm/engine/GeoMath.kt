package com.xconflictionx.weatherwatcher.storm.engine

import com.xconflictionx.weatherwatcher.storm.data.ForecastCone
import com.xconflictionx.weatherwatcher.storm.data.ForecastTrackPoint
import com.xconflictionx.weatherwatcher.storm.data.GeoJsonGeometry
import com.xconflictionx.weatherwatcher.storm.data.GeoPoint
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

data class CpaResult(
    val distanceMi: Double,
    val bearingFromTargetDeg: Double,
    val bearingFromTargetCompass: String,
    val cpaMi: Double,
    val etaMin: Double?,
    val approaching: Boolean,
    val passingSide: String,
    val angleOffDeg: Double?
)

/**
 * Exact 1:1 port of xStormTracker backend/geo.py:
 * Spherical geodesy, storm track extrapolation, CPA/ETA, and GeoJSON polygon geometry.
 */
object GeoMath {
    const val EARTH_RADIUS_MI = 3958.7613
    const val EARTH_RADIUS_KM = 6371.0088
    const val KNOTS_TO_MPH = 1.15077945

    private val COMPASS_16 = arrayOf(
        "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
        "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"
    )

    fun roundTo(v: Double, decimals: Int): Double {
        val factor = 10.0.pow(decimals)
        return round(v * factor) / factor
    }

    fun degToCompass(deg: Double?): String {
        if (deg == null || deg.isNaN()) return "—"
        val norm = ((deg % 360.0) + 360.0) % 360.0
        val idx = (((norm + 11.25) / 22.5).toInt()) % 16
        return COMPASS_16[idx]
    }

    fun haversineMi(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val rlat1 = Math.toRadians(lat1)
        val rlon1 = Math.toRadians(lon1)
        val rlat2 = Math.toRadians(lat2)
        val rlon2 = Math.toRadians(lon2)
        val dlat = rlat2 - rlat1
        val dlon = rlon2 - rlon1
        val a = sin(dlat / 2.0).pow(2) + cos(rlat1) * cos(rlat2) * sin(dlon / 2.0).pow(2)
        return 2.0 * EARTH_RADIUS_MI * asin(min(1.0, sqrt(max(0.0, a))))
    }

    fun initialBearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val rlat1 = Math.toRadians(lat1)
        val rlat2 = Math.toRadians(lat2)
        val dlon = Math.toRadians(lon2 - lon1)
        val y = sin(dlon) * cos(rlat2)
        val x = cos(rlat1) * sin(rlat2) - sin(rlat1) * cos(rlat2) * cos(dlon)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    fun destinationPoint(lat: Double, lon: Double, bearingDeg: Double, distanceMi: Double): GeoPoint {
        if (distanceMi == 0.0) return GeoPoint(lat, lon)
        val ang = distanceMi / EARTH_RADIUS_MI
        val brng = Math.toRadians(bearingDeg)
        val rlat1 = Math.toRadians(lat)
        val rlon1 = Math.toRadians(lon)
        val rlat2 = asin(
            max(-1.0, min(1.0, sin(rlat1) * cos(ang) + cos(rlat1) * sin(ang) * cos(brng)))
        )
        val rlon2 = rlon1 + atan2(
            sin(brng) * sin(ang) * cos(rlat1),
            cos(ang) - sin(rlat1) * sin(rlat2)
        )
        val lon2 = (Math.toDegrees(rlon2) + 540.0) % 360.0 - 180.0
        return GeoPoint(Math.toDegrees(rlat2), lon2)
    }

    fun radarBeamHeightFt(rangeMi: Double, tiltDeg: Double = 0.5, radarElevFt: Double = 1000.0): Int {
        val rKm = rangeMi * 1.609344
        val reKm = EARTH_RADIUS_KM * (4.0 / 3.0)
        val el = Math.toRadians(tiltDeg)
        val hKm = sqrt(rKm * rKm + reKm * reKm + 2.0 * rKm * reKm * sin(el)) - reKm
        return round(hKm * 3280.84 + radarElevFt).toInt()
    }

    fun computeCpaAndEta(
        stormLat: Double,
        stormLon: Double,
        motionToDeg: Double?,
        speedMph: Double?,
        targetLat: Double,
        targetLon: Double,
        maxHorizonMin: Double = 120.0
    ): CpaResult {
        val distNow = haversineMi(targetLat, targetLon, stormLat, stormLon)
        val bearingFromTarget = initialBearingDeg(targetLat, targetLon, stormLat, stormLon)
        val bearingStormToTarget = initialBearingDeg(stormLat, stormLon, targetLat, targetLon)

        if (motionToDeg == null || speedMph == null || speedMph < 2.0) {
            return CpaResult(
                distanceMi = roundTo(distNow, 2),
                bearingFromTargetDeg = roundTo(bearingFromTarget, 1),
                bearingFromTargetCompass = degToCompass(bearingFromTarget),
                cpaMi = roundTo(distNow, 2),
                etaMin = null,
                approaching = distNow <= 10.0,
                passingSide = "STATIONARY",
                angleOffDeg = null
            )
        }

        val cosLat = cos(Math.toRadians(targetLat))
        val sx = (stormLon - targetLon) * 69.172 * cosLat
        val sy = (stormLat - targetLat) * 69.055

        val rad = Math.toRadians(motionToDeg)
        val vx = (speedMph / 60.0) * sin(rad)
        val vy = (speedMph / 60.0) * cos(rad)
        val v2 = vx * vx + vy * vy

        val dot = sx * vx + sy * vy
        val tCpa = if (v2 > 1e-9) -dot / v2 else 0.0

        val diff = ((motionToDeg - bearingStormToTarget + 540.0) % 360.0) - 180.0
        val angleOff = abs(diff)

        if (tCpa <= 0.0) {
            return CpaResult(
                distanceMi = roundTo(distNow, 2),
                bearingFromTargetDeg = roundTo(bearingFromTarget, 1),
                bearingFromTargetCompass = degToCompass(bearingFromTarget),
                cpaMi = roundTo(distNow, 2),
                etaMin = 0.0,
                approaching = false,
                passingSide = "MOVING AWAY",
                angleOffDeg = roundTo(angleOff, 1)
            )
        }

        val tClamped = min(tCpa, maxHorizonMin)
        val cx = sx + vx * tClamped
        val cy = sy + vy * tClamped
        val cpaMi = hypot(cx, cy)

        val cpaBearing = (Math.toDegrees(atan2(cx, cy)) + 360.0) % 360.0
        val cpaSide = if (cpaMi >= 1.0) degToCompass(cpaBearing) else "DIRECT OVERHEAD"

        return CpaResult(
            distanceMi = roundTo(distNow, 2),
            bearingFromTargetDeg = roundTo(bearingFromTarget, 1),
            bearingFromTargetCompass = degToCompass(bearingFromTarget),
            cpaMi = roundTo(cpaMi, 2),
            etaMin = roundTo(tCpa, 1),
            approaching = true,
            passingSide = cpaSide,
            angleOffDeg = roundTo(angleOff, 1)
        )
    }

    fun buildForecastCone(
        lat: Double,
        lon: Double,
        motionToDeg: Double?,
        speedMph: Double?,
        baseRadiusMi: Double = 2.0,
        spreadDeg: Double = 14.0,
        horizonsMin: IntArray = intArrayOf(15, 30, 45, 60)
    ): ForecastCone {
        if (motionToDeg == null || speedMph == null || speedMph < 3.0) {
            return ForecastCone(emptyList(), emptyList())
        }

        val track = mutableListOf<ForecastTrackPoint>()
        val leftEdge = mutableListOf<GeoPoint>()
        val rightEdge = mutableListOf<GeoPoint>()

        val startLeft = destinationPoint(lat, lon, ((motionToDeg - 90.0) + 360.0) % 360.0, baseRadiusMi)
        val startRight = destinationPoint(lat, lon, (motionToDeg + 90.0) % 360.0, baseRadiusMi)
        leftEdge.add(GeoPoint(roundTo(startLeft.lat, 5), roundTo(startLeft.lon, 5)))
        rightEdge.add(GeoPoint(roundTo(startRight.lat, 5), roundTo(startRight.lon, 5)))

        val spreadTan = tan(Math.toRadians(spreadDeg))
        for (mins in horizonsMin) {
            val dist = speedMph * (mins / 60.0)
            val center = destinationPoint(lat, lon, motionToDeg, dist)
            val radius = baseRadiusMi + dist * spreadTan
            track.add(
                ForecastTrackPoint(
                    minutes = mins,
                    lat = roundTo(center.lat, 5),
                    lon = roundTo(center.lon, 5),
                    radiusMi = roundTo(radius, 2)
                )
            )
            val lp = destinationPoint(center.lat, center.lon, ((motionToDeg - 90.0) + 360.0) % 360.0, radius)
            val rp = destinationPoint(center.lat, center.lon, (motionToDeg + 90.0) % 360.0, radius)
            leftEdge.add(GeoPoint(roundTo(lp.lat, 5), roundTo(lp.lon, 5)))
            rightEdge.add(GeoPoint(roundTo(rp.lat, 5), roundTo(rp.lon, 5)))
        }

        val last = track.last()
        val cap = mutableListOf<GeoPoint>()
        for (a in intArrayOf(-60, -30, 0, 30, 60)) {
            val p = destinationPoint(last.lat, last.lon, ((motionToDeg + a) + 360.0) % 360.0, last.radiusMi)
            cap.add(GeoPoint(roundTo(p.lat, 5), roundTo(p.lon, 5)))
        }

        val conePoly = ArrayList<GeoPoint>(leftEdge.size + cap.size + rightEdge.size + 1)
        conePoly.addAll(leftEdge)
        conePoly.addAll(cap)
        conePoly.addAll(rightEdge.reversed())
        conePoly.add(leftEdge.first())
        return ForecastCone(track, conePoly)
    }

    fun pointInRing(lat: Double, lon: Double, ring: List<DoubleArray>): Boolean {
        var inside = false
        val n = ring.size
        if (n < 3) return false
        var j = n - 1
        for (i in 0 until n) {
            val xi = ring[i][0]
            val yi = ring[i][1]
            val xj = ring[j][0]
            val yj = ring[j][1]
            val denom = if (yj - yi == 0.0) 1e-12 else (yj - yi)
            if (((yi > lat) != (yj > lat)) && (lon < (xj - xi) * (lat - yi) / denom + xi)) {
                inside = !inside
            }
            j = i
        }
        return inside
    }

    fun pointInGeoJson(lat: Double, lon: Double, geom: GeoJsonGeometry?): Boolean {
        if (geom == null) return false
        for (poly in geom.polygons) {
            if (poly.isEmpty()) continue
            if (pointInRing(lat, lon, poly[0])) {
                val inHole = poly.drop(1).any { hole -> pointInRing(lat, lon, hole) }
                if (!inHole) return true
            }
        }
        return false
    }

    fun polygonCentroid(geom: GeoJsonGeometry?): GeoPoint? {
        if (geom == null || geom.polygons.isEmpty() || geom.polygons[0].isEmpty()) return null
        val ring = geom.polygons[0][0]
        if (ring.isEmpty()) return null
        val effectiveSize = if (ring.size > 1 && ring.first()[0] == ring.last()[0] && ring.first()[1] == ring.last()[1]) {
            ring.size - 1
        } else {
            ring.size
        }
        if (effectiveSize <= 0) return null
        var sumLon = 0.0
        var sumLat = 0.0
        for (i in 0 until effectiveSize) {
            sumLon += ring[i][0]
            sumLat += ring[i][1]
        }
        return GeoPoint(roundTo(sumLat / effectiveSize, 5), roundTo(sumLon / effectiveSize, 5))
    }

    fun minDistanceToGeometryMi(lat: Double, lon: Double, geom: GeoJsonGeometry?): Double? {
        if (geom == null) return null
        if (pointInGeoJson(lat, lon, geom)) return 0.0
        var best: Double? = null
        for (poly in geom.polygons) {
            if (poly.isEmpty()) continue
            for (pt in poly[0]) {
                val d = haversineMi(lat, lon, pt[1], pt[0])
                if (best == null || d < best) best = d
            }
        }
        return best?.let { roundTo(it, 2) }
    }

    fun parseGeoJsonGeometry(obj: JSONObject?): GeoJsonGeometry? {
        if (obj == null) return null
        val type = obj.optString("type", "")
        val coords = obj.optJSONArray("coordinates") ?: return null
        val polygons = mutableListOf<List<List<DoubleArray>>>()

        fun parseRing(arr: JSONArray): List<DoubleArray> {
            val out = ArrayList<DoubleArray>(arr.length())
            for (i in 0 until arr.length()) {
                val pt = arr.optJSONArray(i) ?: continue
                if (pt.length() >= 2) {
                    out.add(doubleArrayOf(pt.optDouble(0), pt.optDouble(1)))
                }
            }
            return out
        }

        if (type == "Polygon") {
            val rings = mutableListOf<List<DoubleArray>>()
            for (r in 0 until coords.length()) {
                val rArr = coords.optJSONArray(r) ?: continue
                rings.add(parseRing(rArr))
            }
            if (rings.isNotEmpty()) polygons.add(rings)
        } else if (type == "MultiPolygon") {
            for (p in 0 until coords.length()) {
                val pArr = coords.optJSONArray(p) ?: continue
                val rings = mutableListOf<List<DoubleArray>>()
                for (r in 0 until pArr.length()) {
                    val rArr = pArr.optJSONArray(r) ?: continue
                    rings.add(parseRing(rArr))
                }
                if (rings.isNotEmpty()) polygons.add(rings)
            }
        } else {
            return null
        }

        if (polygons.isEmpty()) return null
        return GeoJsonGeometry(type = type, polygons = polygons, rawJson = obj.toString())
    }
}
