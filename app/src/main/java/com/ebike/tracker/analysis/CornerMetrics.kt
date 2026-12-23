package com.ebike.tracker.analysis

import kotlin.math.sqrt

/**
 * Speed-oriented measurements for a single corner.
 *
 * Entry is the fastest point in the 30 m before the corner, exit the fastest
 * point in the 50 m after it. Both windows are reported with a completeness
 * flag so corners at the very start/end of a ride are not scored.
 */
data class CornerMetrics(
    val apexSpeedMps: Double,
    val entrySpeedMps: Double?,
    val exitSpeedMps: Double?,
    val entryAvailable: Boolean,
    val exitAvailable: Boolean,
    val decelMps: Double?,
    val decelTimeS: Double?,
    val decelRateMps2: Double?,
    val cornerTimeS: Double,
    val cornerDistanceM: Double,
    val cornerAvgSpeedMps: Double,
    val lateralG: Double,
    val reference30Mps: Double,
    val recovery90S: Double?,
    val recovery90M: Double?,
    val exitGainMps: Double?
) {
    val exitAvailableAndReached: Boolean
        get() = exitAvailable && recovery90S != null
}

object CornerMetricsCalculator {
    const val ENTRY_WINDOW_M = 30.0
    const val EXIT_WINDOW_M = 50.0
    const val MIN_WINDOW_M = 20.0
    const val TARGET_LATERAL_G = 0.30
    private const val GRAVITY = 9.81

    fun compute(
        points: List<TrackPoint>,
        startT: Long,
        endT: Long,
        apexT: Long,
        apexSpeedMps: Double,
        radiusM: Double
    ): CornerMetrics? {
        if (points.size < 5) return null
        val startIdx = points.indexOfFirst { it.t >= startT }
        val endIdx = points.indexOfLast { it.t <= endT }
        if (startIdx < 0 || endIdx <= startIdx) return null

        val apexIdx = points.indices
            .filter { it in startIdx..endIdx }
            .minByOrNull { kotlin.math.abs(points[it].t - apexT) }
            ?: return null

        val cumulative = DoubleArray(points.size)
        for (i in 1 until points.size) {
            val dt = (points[i].t - points[i - 1].t) / 1000.0
            val step = if (dt in 0.2..6.0) {
                Geo.distanceM(
                    points[i - 1].lat, points[i - 1].lon,
                    points[i].lat, points[i].lon
                ).coerceAtMost(80.0)
            } else {
                Double.NaN
            }
            cumulative[i] = cumulative[i - 1] + if (step.isNaN()) 0.0 else step
        }

        // Entry: points in the 30 m before the detected corner start.
        var entryFirst = startIdx
        var entryDistance = 0.0
        for (j in startIdx - 1 downTo 0) {
            val d = cumulative[startIdx] - cumulative[j]
            if (d > ENTRY_WINDOW_M) break
            entryFirst = j
            entryDistance = d
        }
        val entrySpan = (points[startIdx].t - points[entryFirst].t) / 1000.0
        val entryAvailable = entryDistance >= MIN_WINDOW_M &&
            entrySpan >= 2.0 &&
            !hasGap(points, entryFirst, startIdx)
        val entryPeakIdx = (entryFirst until startIdx).maxByOrNull { points[it].speedMps }
        val entrySpeed = entryPeakIdx?.let { points[it].speedMps }

        // Exit: points in the 50 m after the detected corner end.
        var exitLast = endIdx
        var exitDistance = 0.0
        for (j in endIdx + 1 until points.size) {
            val d = cumulative[j] - cumulative[endIdx]
            if (d > EXIT_WINDOW_M) break
            exitLast = j
            exitDistance = d
        }
        val exitSpan = (points[exitLast].t - points[endIdx].t) / 1000.0
        val exitAvailable = exitDistance >= MIN_WINDOW_M &&
            exitSpan >= 2.0 &&
            !hasGap(points, endIdx, exitLast)
        val exitPeakIdx = (endIdx + 1..exitLast).maxByOrNull { points[it].speedMps }
        val exitSpeed = exitPeakIdx?.let { points[it].speedMps }

        val recoveryTarget = entrySpeed?.times(0.90)
        var recoveryIdx: Int? = null
        if (recoveryTarget != null) {
            for (j in apexIdx + 1..exitLast) {
                if (points[j].speedMps >= recoveryTarget) {
                    recoveryIdx = j
                    break
                }
            }
        }

        val decel = if (entrySpeed != null) (entrySpeed - apexSpeedMps).coerceAtLeast(0.0) else null
        val decelTime = if (entryPeakIdx != null && entryPeakIdx < apexIdx) {
            (points[apexIdx].t - points[entryPeakIdx].t) / 1000.0
        } else {
            null
        }
        val decelRate = if (decel != null && decelTime != null && decelTime > 0.2) {
            decel / decelTime
        } else {
            null
        }

        val cornerTime = ((points[endIdx].t - points[startIdx].t) / 1000.0).coerceAtLeast(0.0)
        val cornerDistance = (cumulative[endIdx] - cumulative[startIdx]).coerceAtLeast(0.0)
        val cornerAvg = if (cornerTime > 0.1) cornerDistance / cornerTime else 0.0

        val radius = radiusM.takeIf { it.isFinite() && it in 1.0..500.0 }
        val lateralG = if (radius != null) apexSpeedMps * apexSpeedMps / (radius * GRAVITY) else 0.0
        val reference = if (radius != null) {
            sqrt(TARGET_LATERAL_G * GRAVITY * radius)
        } else {
            0.0
        }

        return CornerMetrics(
            apexSpeedMps = apexSpeedMps,
            entrySpeedMps = entrySpeed,
            exitSpeedMps = exitSpeed,
            entryAvailable = entryAvailable && entrySpeed != null,
            exitAvailable = exitAvailable && exitSpeed != null,
            decelMps = decel,
            decelTimeS = decelTime,
            decelRateMps2 = decelRate,
            cornerTimeS = cornerTime,
            cornerDistanceM = cornerDistance,
            cornerAvgSpeedMps = cornerAvg,
            lateralG = lateralG,
            reference30Mps = reference,
            recovery90S = recoveryIdx?.let { (points[it].t - points[apexIdx].t) / 1000.0 },
            recovery90M = recoveryIdx?.let { cumulative[it] - cumulative[apexIdx] },
            exitGainMps = exitSpeed?.let { it - apexSpeedMps }
        )
    }

    private fun hasGap(points: List<TrackPoint>, from: Int, to: Int): Boolean {
        for (i in from + 1..to) {
            if ((points[i].t - points[i - 1].t) > 3000) return true
        }
        return false
    }
}
