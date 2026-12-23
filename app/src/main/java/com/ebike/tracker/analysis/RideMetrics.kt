package com.ebike.tracker.analysis

import kotlin.math.sqrt

data class StopEvent(
    val startT: Long,
    val durationS: Double
)

/**
 * Per-ride statistics over the effective riding window.
 *
 * The window begins at the first sustained movement and ends at the last one,
 * so waiting before pulling away and standing still after arriving are removed.
 * Stops inside the window (traffic lights, etc.) still count as stopped time.
 */
data class RideMetrics(
    val totalS: Long,
    val movingS: Long,
    val stoppedS: Long,
    val distanceM: Double,
    val avgSpeedMps: Double,
    val movingAvgSpeedMps: Double,
    val maxSpeedMps: Double,
    val stops: List<StopEvent>,
    val lowSpeedRatio: Double,
    val cruiseRatio: Double,
    val cruiseSdMps: Double,
    val hardAccelCount: Int,
    val hardBrakeCount: Int,
    val trimmedStartS: Double,
    val trimmedEndS: Double
) {
    val stopCount: Int = stops.size
    val stoppedRatio: Double = if (totalS > 0) stoppedS.toDouble() / totalS else 0.0
}

object RideMetricCalculator {
    /** Considered moving above this speed (5.4 km/h); below it GPS drift dominates. */
    const val MOVE_THRESHOLD_MPS = 1.5
    const val LOW_SPEED_MPS = 4.17        // 15 km/h
    const val CRUISE_SPEED_MPS = 6.94     // 25 km/h
    private const val MIN_STOP_S = 2.0
    private const val MAX_STEP_M = 80.0

    fun fromFixes(fixes: List<RawFix>, config: CornerConfig = CornerConfig()): RideMetrics? =
        compute(TrackBuilder.build(fixes, config))

    fun compute(points: List<TrackPoint>): RideMetrics? {
        if (points.size < 3) return null
        val moving = points.map { it.speedMps >= MOVE_THRESHOLD_MPS }

        var start = -1
        for (i in 0 until points.lastIndex) {
            if (moving[i] && moving[i + 1]) {
                start = i
                break
            }
        }
        if (start < 0) return null

        var end = -1
        for (i in points.lastIndex downTo 1) {
            if (moving[i] && moving[i - 1]) {
                end = i
                break
            }
        }
        if (end <= start) return null

        val window = points.subList(start, end + 1)
        var distance = 0.0
        var movingS = 0.0
        var lowS = 0.0
        var cruiseS = 0.0
        val cruiseSpeeds = mutableListOf<Double>()
        val stops = mutableListOf<StopEvent>()
        var stopStartT: Long? = null
        var stopDuration = 0.0
        var hardAccel = 0
        var hardBrake = 0
        var lastAccelT = Long.MIN_VALUE / 2
        var lastBrakeT = Long.MIN_VALUE / 2

        for (i in 1 until window.size) {
            val prev = window[i - 1]
            val cur = window[i]
            val dt = (cur.t - prev.t) / 1000.0
            if (dt < 0.2 || dt > 6.0) {
                stopStartT = null
                stopDuration = 0.0
                continue
            }
            val step = Geo.distanceM(prev.lat, prev.lon, cur.lat, cur.lon)
            if (step <= MAX_STEP_M) distance += step
            if (dt in 0.5..2.5) {
                val accel = (cur.speedMps - prev.speedMps) / dt
                if (accel > 0.8 && cur.t - lastAccelT > 3000) {
                    hardAccel++
                    lastAccelT = cur.t
                }
                if (accel < -0.8 && cur.t - lastBrakeT > 3000) {
                    hardBrake++
                    lastBrakeT = cur.t
                }
            }
            val midSpeed = (prev.speedMps + cur.speedMps) / 2.0
            if (midSpeed >= MOVE_THRESHOLD_MPS) {
                movingS += dt
                if (midSpeed < LOW_SPEED_MPS) lowS += dt
                if (midSpeed >= CRUISE_SPEED_MPS) {
                    cruiseS += dt
                    cruiseSpeeds += midSpeed
                }
                if (stopDuration >= MIN_STOP_S && stopStartT != null) {
                    stops += StopEvent(stopStartT, stopDuration)
                }
                stopStartT = null
                stopDuration = 0.0
            } else {
                if (stopStartT == null) stopStartT = prev.t
                stopDuration += dt
            }
        }
        if (stopDuration >= MIN_STOP_S && stopStartT != null) {
            stops += StopEvent(stopStartT, stopDuration)
        }

        val totalS = ((window.last().t - window.first().t) / 1000L).coerceAtLeast(1L)
        val total = totalS.toDouble()
        val stopped = (total - movingS).coerceAtLeast(0.0)
        val maxSpeed = window.maxOf { it.speedMps }
        val avg = distance / total
        val movingAvg = if (movingS > 0) distance / movingS else 0.0
        val sd = if (cruiseSpeeds.size >= 2) {
            val mean = cruiseSpeeds.average()
            sqrt(cruiseSpeeds.sumOf { (it - mean) * (it - mean) } / cruiseSpeeds.size)
        } else {
            0.0
        }

        return RideMetrics(
            totalS = totalS,
            movingS = movingS.toLong(),
            stoppedS = stopped.toLong(),
            distanceM = distance,
            avgSpeedMps = avg,
            movingAvgSpeedMps = movingAvg,
            maxSpeedMps = maxSpeed,
            stops = stops,
            lowSpeedRatio = if (total > 0) lowS / total else 0.0,
            cruiseRatio = if (total > 0) cruiseS / total else 0.0,
            cruiseSdMps = sd,
            hardAccelCount = hardAccel,
            hardBrakeCount = hardBrake,
            trimmedStartS = (window.first().t - points.first().t) / 1000.0,
            trimmedEndS = (points.last().t - window.last().t) / 1000.0
        )
    }

}
