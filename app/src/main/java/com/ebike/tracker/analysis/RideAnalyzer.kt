package com.ebike.tracker.analysis

import kotlin.math.max

data class AnalysisResult(
    val points: List<TrackPoint>,
    val corners: List<DetectedCorner>,
    val distanceM: Double,
    val durationS: Long,
    val avgSpeedMps: Double,
    val maxSpeedMps: Double
)

class RideAnalyzer(private val config: CornerConfig = CornerConfig()) {
    fun analyze(fixes: List<RawFix>): AnalysisResult {
        val points = TrackBuilder.build(fixes, config)
        if (points.isEmpty()) {
            return AnalysisResult(emptyList(), emptyList(), 0.0, 0L, 0.0, 0.0)
        }

        val corners = CornerDetector.detect(points, config)
        var distance = 0.0
        var maxSpeed = 0.0

        for (i in points.indices) {
            maxSpeed = max(maxSpeed, points[i].speedMps)
            if (i > 0) {
                val dt = (points[i].t - points[i - 1].t) / 1000.0
                if (dt in 0.2..6.0) {
                    val step = Geo.distanceM(
                        points[i - 1].lat,
                        points[i - 1].lon,
                        points[i].lat,
                        points[i].lon
                    )
                    if (step < 80.0) distance += step
                }
            }
        }

        val durationS = ((points.last().t - points.first().t) / 1000L).coerceAtLeast(0L)
        val avgSpeed = if (durationS > 0) distance / durationS else 0.0

        return AnalysisResult(
            points = points,
            corners = corners,
            distanceM = distance,
            durationS = durationS,
            avgSpeedMps = avgSpeed,
            maxSpeedMps = maxSpeed
        )
    }

    fun measureManual(fixes: List<RawFix>, startT: Long, endT: Long): DetectedCorner? {
        val points = TrackBuilder.build(fixes, config)
        if (points.size < 4) return null
        val startIndex = points.indexOfFirst { it.t >= startT }
        val endIndex = points.indexOfLast { it.t <= endT }
        if (startIndex < 0 || endIndex <= startIndex) return null
        return CornerDetector.measureRange(points, startIndex, endIndex, config)
    }
}
