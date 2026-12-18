package com.codie.ratherbee.service

import com.codie.ratherbee.map.LatLngPoint
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin route stepper for mock GPS playback, extracted for unit testing.
 */
class RouteStepper(
    private val points: List<LatLngPoint>,
    private val speedMps: Float,
    private val loop: Boolean
) {
    private val validSpeed: Float = if (speedMps.isFinite() && speedMps > 0f) speedMps else 0f
    var current: LatLngPoint = points.firstOrNull() ?: LatLngPoint(0.0, 0.0)
        private set
    var bearing: Float = 0f
        private set
    var speed: Float = if (points.size >= 2 && validSpeed > 0f) validSpeed else 0f
        private set
    var finished: Boolean = points.size < 2 || validSpeed <= 0f
        private set

    private var targetIdx: Int = if (points.size >= 2) 1 else 0

    fun step(): LatLngPoint {
        if (finished || points.size < 2) {
            speed = 0f
            return current
        }

        val target = points[targetIdx]
        val dist = haversineMeters(current.lat, current.lng, target.lat, target.lng)
        bearing = bearingDegrees(current.lat, current.lng, target.lat, target.lng)

        if (dist <= validSpeed || dist == 0.0) {
            current = target
            if (targetIdx == points.lastIndex) {
                if (loop) {
                    targetIdx = 0
                } else {
                    finished = true
                    speed = 0f
                    return current
                }
            } else {
                targetIdx++
            }
        } else {
            val frac = validSpeed / dist
            current = LatLngPoint(
                lat = current.lat + (target.lat - current.lat) * frac,
                lng = current.lng + (target.lng - current.lng) * frac
            )
        }
        speed = validSpeed
        return current
    }

    companion object {
        fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6371000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = (sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2) * sin(dLon / 2)).coerceIn(0.0, 1.0)
            return 2 * r * atan2(sqrt(a), sqrt((1.0 - a).coerceIn(0.0, 1.0)))
        }

        fun bearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
            val phi1 = Math.toRadians(lat1)
            val phi2 = Math.toRadians(lat2)
            val dLon = Math.toRadians(lon2 - lon1)
            val y = sin(dLon) * cos(phi2)
            val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
            return ((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0).toFloat()
        }
    }
}
