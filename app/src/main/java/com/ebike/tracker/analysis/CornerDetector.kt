package com.ebike.tracker.analysis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class DetectedCorner(
    val startIndex: Int,
    val endIndex: Int,
    val apexIndex: Int,
    val startT: Long,
    val endT: Long,
    val apexT: Long,
    val apexLat: Double,
    val apexLon: Double,
    val apexX: Double,
    val apexY: Double,
    val apexSpeedMps: Double,
    val headingChangeDeg: Double,
    val direction: Int,
    val radiusM: Double
)

object CornerDetector {
    const val DIRECTION_RIGHT = 1
    const val DIRECTION_LEFT = -1

    fun detect(points: List<TrackPoint>, config: CornerConfig = CornerConfig()): List<DetectedCorner> {
        if (points.size < 6) return emptyList()
        if (points.last().t - points.first().t < 4000) return emptyList()

        val headings = smoothedHeadings(points) ?: return emptyList()
        val rates = turnRates(points, headings)
        val ranges = findRanges(rates, config)
        val measured = ranges.mapNotNull { (start, end) ->
            measure(points, headings, start, end, config)
        }
        return merge(measured, points, config)
    }

    /** Used when the rider marks a corner manually on the speed chart. */
    fun measureRange(
        points: List<TrackPoint>,
        startIndex: Int,
        endIndex: Int,
        config: CornerConfig = CornerConfig()
    ): DetectedCorner? {
        if (points.size < 4) return null
        val headings = smoothedHeadings(points) ?: return null
        val relaxed = config.copy(
            minTurnDeg = 0.0,
            minTurnRateDegPerSec = 0.0,
            minDurationS = 0.5,
            maxDurationS = 300.0,
            minApexSpeedMps = 0.0
        )
        return measure(points, headings, startIndex, endIndex, relaxed)
    }

    private fun smoothedHeadings(points: List<TrackPoint>): DoubleArray? {
        val n = points.size
        val raw = DoubleArray(n) { Double.NaN }

        for (i in 0 until n) {
            val lowerLimit = max(0, i - 2)
            val upperLimit = min(n - 1, i + 2)
            var a = i
            var b = i
            while (a > lowerLimit && distance(points[a], points[i]) < 2.0) a--
            while (b < upperLimit && distance(points[i], points[b]) < 2.0) b++
            val span = distance(points[a], points[b])
            val spanMs = points[b].t - points[a].t
            if (a < b && span >= 3.0 && spanMs in 500..6000) {
                raw[i] = Geo.bearingDeg(points[a].lat, points[a].lon, points[b].lat, points[b].lon)
            }
        }

        if (raw.all { it.isNaN() }) return null

        var last = raw.firstOrNull { !it.isNaN() } ?: return null
        for (i in raw.indices) {
            if (raw[i].isNaN()) raw[i] = last else last = raw[i]
        }

        val unwrapped = DoubleArray(n)
        unwrapped[0] = raw[0]
        for (i in 1 until n) {
            unwrapped[i] = unwrapped[i - 1] + Geo.shortestAngleDeg(unwrapped[i - 1], raw[i])
        }

        val smoothed = DoubleArray(n)
        for (i in 0 until n) {
            val lo = max(0, i - 1)
            val hi = min(n - 1, i + 1)
            var sum = 0.0
            for (j in lo..hi) sum += unwrapped[j]
            smoothed[i] = sum / (hi - lo + 1)
        }
        return smoothed
    }

    private fun turnRates(points: List<TrackPoint>, headings: DoubleArray): DoubleArray {
        val n = points.size
        val raw = DoubleArray(n)
        for (i in 0 until n) {
            val lo = max(0, i - 1)
            val hi = min(n - 1, i + 1)
            val dt = (points[hi].t - points[lo].t) / 1000.0
            raw[i] = if (dt > 0.2) Geo.shortestAngleDeg(headings[lo], headings[hi]) / dt else 0.0
        }
        return DoubleArray(n) { i ->
            val lo = max(0, i - 1)
            val hi = min(n - 1, i + 1)
            val window = ArrayList<Double>(hi - lo + 1)
            for (j in lo..hi) window.add(raw[j])
            medianOf(window)
        }
    }

    private fun findRanges(rates: DoubleArray, config: CornerConfig): List<Pair<Int, Int>> {
        val ranges = mutableListOf<Pair<Int, Int>>()
        var start = -1
        var sign = 0
        var lastStrong = -1

        fun close() {
            if (start >= 0 && lastStrong >= start + 1) {
                ranges += start to lastStrong
            }
            start = -1
            sign = 0
            lastStrong = -1
        }

        for (i in rates.indices) {
            val rate = rates[i]
            if (abs(rate) >= config.minTurnRateDegPerSec) {
                val currentSign = if (rate > 0) 1 else -1
                when {
                    start < 0 -> {
                        start = i
                        sign = currentSign
                        lastStrong = i
                    }
                    currentSign == sign -> lastStrong = i
                    else -> {
                        close()
                        start = i
                        sign = currentSign
                        lastStrong = i
                    }
                }
            } else if (start >= 0 && i - lastStrong > 1) {
                close()
            }
        }
        close()
        return ranges
    }

    private fun measure(
        points: List<TrackPoint>,
        headings: DoubleArray,
        startIndex: Int,
        endIndex: Int,
        config: CornerConfig
    ): DetectedCorner? {
        val n = points.size
        val s = startIndex.coerceIn(0, n - 1)
        val e = endIndex.coerceIn(0, n - 1)
        if (e <= s) return null
        if (points[e].t - points[s].t > 5000) return null

        val durationS = (points[e].t - points[s].t) / 1000.0
        if (durationS < config.minDurationS || durationS > config.maxDurationS) return null

        val delta = Geo.shortestAngleDeg(headings[s], headings[e])
        if (abs(delta) < config.minTurnDeg || abs(delta) > 175.0) return null

        val pathLength = pathLength(points, s, e)
        if (pathLength < 4.0) return null

        val apexFrom = min(e, s + 1)
        val apexTo = max(apexFrom, e - 1)
        if (apexTo < apexFrom) return null
        val apexIndex = (apexFrom..apexTo).minByOrNull { points[it].speedMps } ?: return null
        val speedWindow = ArrayList<Double>(3)
        for (i in max(apexFrom, apexIndex - 1)..min(apexTo, apexIndex + 1)) {
            speedWindow.add(points[i].speedMps)
        }
        val apexSpeed = medianOf(speedWindow)
        if (apexSpeed < config.minApexSpeedMps) return null

        val apex = points[apexIndex]
        val radius = if (abs(delta) > 1.0) {
            pathLength / Math.toRadians(abs(delta))
        } else {
            Double.POSITIVE_INFINITY
        }

        return DetectedCorner(
            startIndex = s,
            endIndex = e,
            apexIndex = apexIndex,
            startT = points[s].t,
            endT = points[e].t,
            apexT = apex.t,
            apexLat = apex.lat,
            apexLon = apex.lon,
            apexX = apex.x,
            apexY = apex.y,
            apexSpeedMps = apexSpeed,
            headingChangeDeg = delta,
            direction = if (delta >= 0) DIRECTION_RIGHT else DIRECTION_LEFT,
            radiusM = radius
        )
    }

    private fun merge(
        corners: List<DetectedCorner>,
        points: List<TrackPoint>,
        config: CornerConfig
    ): List<DetectedCorner> {
        if (corners.size <= 1) return corners
        val output = mutableListOf<DetectedCorner>()
        for (corner in corners.sortedBy { it.startT }) {
            val previous = output.lastOrNull()
            val gapS = previous?.let { (corner.startT - it.endT) / 1000.0 } ?: Double.MAX_VALUE
            val combinedDuration = previous?.let { (corner.endT - it.startT) / 1000.0 } ?: Double.MAX_VALUE
            if (previous != null &&
                previous.direction == corner.direction &&
                gapS <= config.mergeGapS &&
                combinedDuration <= config.maxDurationS + 2.0
            ) {
                val apex = if (previous.apexSpeedMps <= corner.apexSpeedMps) previous else corner
                val heading = previous.headingChangeDeg + corner.headingChangeDeg
                val length = pathLength(points, previous.startIndex, corner.endIndex)
                val radius = if (abs(heading) > 1.0) {
                    length / Math.toRadians(abs(heading))
                } else {
                    Double.POSITIVE_INFINITY
                }
                output[output.lastIndex] = previous.copy(
                    endIndex = corner.endIndex,
                    endT = corner.endT,
                    apexIndex = apex.apexIndex,
                    apexT = apex.apexT,
                    apexLat = apex.apexLat,
                    apexLon = apex.apexLon,
                    apexX = apex.apexX,
                    apexY = apex.apexY,
                    apexSpeedMps = apex.apexSpeedMps,
                    headingChangeDeg = heading,
                    radiusM = radius
                )
            } else {
                output += corner
            }
        }
        return output
    }

    private fun pathLength(points: List<TrackPoint>, start: Int, end: Int): Double {
        var total = 0.0
        for (i in start until end) {
            val dt = points[i + 1].t - points[i].t
            if (dt in 200..5000) {
                total += distance(points[i], points[i + 1])
            }
        }
        return total
    }

    private fun distance(a: TrackPoint, b: TrackPoint): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }
}
