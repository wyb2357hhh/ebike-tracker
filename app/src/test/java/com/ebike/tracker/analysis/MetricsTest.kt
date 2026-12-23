package com.ebike.tracker.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetricsTest {
    private val baseLat = 30.2800
    private val baseLon = 120.0800
    private val mPerDegLat = 111132.0
    private val startTime = 1_700_000_000_000L

    private fun fixes(vararg segments: Segment): List<RawFix> {
        var time = startTime
        var y = 0.0
        val out = mutableListOf<RawFix>()
        segments.forEachIndexed { segIndex, segment ->
            repeat(segment.seconds) { second ->
                if (segIndex > 0 || second > 0) time += 1000
                out += RawFix(
                    t = time,
                    lat = baseLat + y / mPerDegLat,
                    lon = baseLon,
                    speedMps = segment.speedMps,
                    accuracyM = 5.0
                )
                y += segment.speedMps
            }
        }
        return out
    }

    private data class Segment(val seconds: Int, val speedMps: Double)

    @Test
    fun waitingAtStartAndEndIsTrimmedButMidRideStopRemains() {
        val data = fixes(
            Segment(10, 0.0),
            Segment(30, 6.0),
            Segment(5, 0.0),
            Segment(10, 6.0),
            Segment(10, 0.0)
        )
        val points = TrackBuilder.build(data)
        val metrics = RideMetricCalculator.compute(points)
        assertNotNull(metrics)
        metrics!!

        assertEquals(10.0, metrics.trimmedStartS, 1.5)
        assertEquals(10.0, metrics.trimmedEndS, 1.5)
        assertEquals(44L, metrics.totalS)
        assertEquals(1, metrics.stopCount)
        assertTrue("stopped=${metrics.stoppedS}", metrics.stoppedS in 3L..5L)
        assertTrue("moving=${metrics.movingS}", metrics.movingS in 38L..41L)
        assertTrue("distance=${metrics.distanceM}", metrics.distanceM in 230.0..250.0)
        assertTrue("avg=${metrics.avgSpeedMps}", metrics.avgSpeedMps in 4.8..5.8)
    }

    @Test
    fun noSustainedMovementProducesNoMetrics() {
        val data = fixes(Segment(20, 0.0))
        val points = TrackBuilder.build(data)
        assertNull(RideMetricCalculator.compute(points))
    }

    @Test
    fun cornerEntryExitAndFixedReferenceAreAvailable() {
        val points = (0..100).map { i ->
            TrackPoint(
                t = startTime + i * 1000L,
                lat = baseLat + (i * 6.0) / mPerDegLat,
                lon = baseLon,
                x = 0.0,
                y = i * 6.0,
                speedMps = 6.0,
                accuracyM = 5.0
            )
        }
        val metrics = CornerMetricsCalculator.compute(
            points = points,
            startT = points[30].t,
            endT = points[40].t,
            apexT = points[35].t,
            apexSpeedMps = 6.0,
            radiusM = 15.0
        )
        assertNotNull(metrics)
        metrics!!

        assertTrue(metrics.entryAvailable)
        assertTrue(metrics.exitAvailable)
        assertEquals(6.0, metrics.entrySpeedMps!!, 0.01)
        assertEquals(6.0, metrics.exitSpeedMps!!, 0.01)
        assertEquals(60.0, metrics.cornerDistanceM, 0.5)
        assertEquals(0.2446, metrics.lateralG, 0.01)
        assertEquals(6.645, metrics.reference30Mps, 0.01)
        assertEquals(1.0, metrics.recovery90S!!, 0.0)
    }

    @Test
    fun cornerScoreUsesFixedGripScaleAndPenalisesHarshBraking() {
        val smooth = CornerMetrics(
            apexSpeedMps = 6.0,
            entrySpeedMps = 8.0,
            exitSpeedMps = 7.0,
            entryAvailable = true,
            exitAvailable = true,
            decelMps = 2.0,
            decelTimeS = 1.5,
            decelRateMps2 = 1.33,
            cornerTimeS = 3.0,
            cornerDistanceM = 18.0,
            cornerAvgSpeedMps = 6.0,
            lateralG = 0.2446,
            reference30Mps = 6.645,
            recovery90S = 6.0,
            recovery90M = 36.0,
            exitGainMps = 1.0
        )
        val score = PerformanceEngine.cornerScore(smooth)
        assertEquals(81.5, score.grip, 0.5)
        assertEquals(95.0, score.smooth, 0.5)
        assertEquals(92.0, score.exit!!, 0.5)
        assertEquals(86.0, score.total, 1.0)

        val harsh = PerformanceEngine.cornerScore(
            smooth.copy(decelRateMps2 = 3.5, apexSpeedMps = 2.0)
        )
        assertTrue(harsh.smooth < score.smooth)
        assertTrue(harsh.total < score.total)
    }

    @Test
    fun cornerAdviceAvoidsJargonAndNamesBrakingAndThrottlePoints() {
        val metrics = CornerMetrics(
            apexSpeedMps = 6.0,
            entrySpeedMps = 8.0,
            exitSpeedMps = 7.0,
            entryAvailable = true,
            exitAvailable = true,
            decelMps = 2.0,
            decelTimeS = 1.5,
            decelRateMps2 = 1.33,
            cornerTimeS = 3.0,
            cornerDistanceM = 18.0,
            cornerAvgSpeedMps = 6.0,
            lateralG = 0.2446,
            reference30Mps = 6.645,
            recovery90S = 6.0,
            recovery90M = 36.0,
            exitGainMps = 1.0
        )
        val report = CornerReport(
            cornerId = 1L,
            index = 1,
            direction = 1,
            headingChangeDeg = 83.0,
            radiusM = 15.0,
            metrics = metrics
        )
        val advice = PerformanceEngine.cornerAdvice(
            report,
            PerformanceEngine.cornerScore(metrics)
        )

        assertTrue(advice.headline.contains("弯心"))
        assertTrue(advice.reason.contains("抓地"))
        assertTrue(advice.actions.size in 1..3)
        assertTrue(
            advice.actions.any {
                it.contains("进弯") || it.contains("减速") || it.contains("给油")
            }
        )
        assertFalse(advice.headline.contains("0.30g"))
        assertFalse(advice.reason.contains("0.30g"))
    }

    @Test
    fun truncatedCornerAdviceSaysExitDataIsMissing() {
        val metrics = CornerMetrics(
            apexSpeedMps = 6.0,
            entrySpeedMps = null,
            exitSpeedMps = null,
            entryAvailable = false,
            exitAvailable = false,
            decelMps = null,
            decelTimeS = null,
            decelRateMps2 = null,
            cornerTimeS = 3.0,
            cornerDistanceM = 18.0,
            cornerAvgSpeedMps = 6.0,
            lateralG = 0.2446,
            reference30Mps = 6.645,
            recovery90S = null,
            recovery90M = null,
            exitGainMps = null
        )
        val report = CornerReport(
            cornerId = 2L,
            index = 2,
            direction = -1,
            headingChangeDeg = -60.0,
            radiusM = 15.0,
            metrics = metrics
        )
        val advice = PerformanceEngine.cornerAdvice(
            report,
            PerformanceEngine.cornerScore(metrics)
        )
        assertTrue(advice.actions.any { it.contains("出弯数据不完整") })
        assertTrue(advice.actions.any { it.contains("起点或终点") })
    }

    @Test
    fun rideScoreAndSuggestionsReflectStopsAndLowSpeed() {
        val metrics = RideMetrics(
            totalS = 100,
            movingS = 75,
            stoppedS = 25,
            distanceM = 600.0,
            avgSpeedMps = 6.0,
            movingAvgSpeedMps = 8.0,
            maxSpeedMps = 9.0,
            stops = listOf(StopEvent(startTime, 15.0)),
            lowSpeedRatio = 0.30,
            cruiseRatio = 0.40,
            cruiseSdMps = 0.5,
            hardAccelCount = 1,
            hardBrakeCount = 1,
            trimmedStartS = 0.0,
            trimmedEndS = 0.0
        )
        val score = PerformanceEngine.rideScore(metrics, emptyList())

        assertNull(score.corner)
        assertEquals(78.0, score.efficiency, 0.01)
        assertEquals(
            score.rhythm * 0.60 + score.efficiency * 0.40,
            score.overall,
            0.01
        )

        val suggestions = PerformanceEngine.suggestions(metrics, emptyList(), score)
        assertTrue(suggestions.any { it.text.contains("停了") })
        assertTrue(suggestions.any { it.text.contains("15 km/h 以下") })
        assertTrue(suggestions.size <= 3)
    }
}
