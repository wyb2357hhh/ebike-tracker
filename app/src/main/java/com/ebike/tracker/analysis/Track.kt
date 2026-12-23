package com.ebike.tracker.analysis

import kotlin.math.PI
import kotlin.math.cos

data class RawFix(
    val t: Long,
    val lat: Double,
    val lon: Double,
    val speedMps: Double,
    val accuracyM: Double
)

data class TrackPoint(
    val t: Long,
    val lat: Double,
    val lon: Double,
    val x: Double,
    val y: Double,
    val speedMps: Double,
    val accuracyM: Double
)

data class CornerConfig(
    val minTurnDeg: Double = 40.0,
    val minTurnRateDegPerSec: Double = 3.0,
    val minDurationS: Double = 1.5,
    val maxDurationS: Double = 12.0,
    val mergeGapS: Double = 1.0,
    val maxAccuracyM: Double = 30.0,
    val minApexSpeedMps: Double = 1.0
)

object TrackBuilder {
    fun build(fixes: List<RawFix>, config: CornerConfig = CornerConfig()): List<TrackPoint> {
        val valid = fixes.asSequence()
            .filter { it.accuracyM in 0.1..config.maxAccuracyM }
            .filter { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 }
            .sortedBy { it.t }
            .toList()
        if (valid.size < 5) return emptyList()

        val dedup = mutableListOf<RawFix>()
        for (fix in valid) {
            if (dedup.isEmpty() || fix.t != dedup.last().t) dedup.add(fix)
        }
        if (dedup.size < 5) return emptyList()

        val lat0 = dedup.first().lat
        val lon0 = dedup.first().lon
        val mPerDegLat = 111132.92 - 559.82 * cos(2 * lat0 * PI / 180.0) +
            1.175 * cos(4 * lat0 * PI / 180.0)
        val mPerDegLon = 111412.84 * cos(lat0 * PI / 180.0) -
            93.5 * cos(3 * lat0 * PI / 180.0) +
            0.118 * cos(5 * lat0 * PI / 180.0)

        val raw = dedup.map { fix ->
            TrackPoint(
                t = fix.t,
                lat = fix.lat,
                lon = fix.lon,
                x = (fix.lon - lon0) * mPerDegLon,
                y = (fix.lat - lat0) * mPerDegLat,
                speedMps = fix.speedMps.coerceAtLeast(0.0),
                accuracyM = fix.accuracyM
            )
        }

        val positions = raw.mapIndexed { i, point ->
            if (i == 0 || i == raw.lastIndex) {
                point
            } else {
                val prev = raw[i - 1]
                val next = raw[i + 1]
                if (point.t - prev.t > 5000 || next.t - point.t > 5000) {
                    point
                } else {
                    point.copy(
                        x = prev.x * 0.25 + point.x * 0.5 + next.x * 0.25,
                        y = prev.y * 0.25 + point.y * 0.5 + next.y * 0.25
                    )
                }
            }
        }

        val speeds = positions.map { it.speedMps }
        val smoothed = speeds.mapIndexed { i, _ ->
            medianOf(speeds.subList(maxOf(0, i - 1), minOf(speeds.size, i + 2)))
        }
        return positions.mapIndexed { i, point -> point.copy(speedMps = smoothed[i]) }
    }
}

internal fun medianOf(values: List<Double>): Double {
    if (values.isEmpty()) return 0.0
    val sorted = values.sorted()
    val middle = sorted.size / 2
    return if (sorted.size % 2 == 0) {
        (sorted[middle - 1] + sorted[middle]) / 2.0
    } else {
        sorted[middle]
    }
}
