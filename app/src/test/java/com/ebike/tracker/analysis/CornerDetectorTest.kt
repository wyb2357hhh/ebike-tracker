package com.ebike.tracker.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

class CornerDetectorTest {
    private val baseLat = 30.2800
    private val baseLon = 120.0800
    private val mPerDegLat = 111132.0
    private val mPerDegLon = 111320.0 * cos(Math.toRadians(baseLat))

    @Test
    fun straightLineHasNoCorners() {
        val fixes = generate(straightBeforeS = 30, turnSeconds = 0.0, straightAfterS = 20)
        val result = RideAnalyzer().analyze(fixes)
        assertEquals(0, result.corners.size)
        assertTrue(result.maxSpeedMps > 4.0)
        assertTrue(result.distanceM > 200.0)
    }

    @Test
    fun ninetyDegreeRightTurnIsDetected() {
        val fixes = generate(straightBeforeS = 10, turnSeconds = 3.0, straightAfterS = 10)
        val result = RideAnalyzer().analyze(fixes)
        assertEquals(1, result.corners.size)
        val corner = result.corners.first()
        assertTrue("heading=${corner.headingChangeDeg}", corner.headingChangeDeg in 70.0..110.0)
        assertEquals(CornerDetector.DIRECTION_RIGHT, corner.direction)
        assertTrue("speed=${corner.apexSpeedMps}", abs(corner.apexSpeedMps - 5.0) < 0.3)
        assertTrue("radius=${corner.radiusM}", corner.radiusM in 5.0..20.0)
    }

    @Test
    fun ninetyDegreeLeftTurnIsDetected() {
        val fixes = generate(
            straightBeforeS = 10,
            turnSeconds = 3.0,
            straightAfterS = 10,
            turnRatePerSec = -30.0
        )
        val result = RideAnalyzer().analyze(fixes)
        assertEquals(1, result.corners.size)
        assertEquals(CornerDetector.DIRECTION_LEFT, result.corners.first().direction)
        assertTrue(result.corners.first().headingChangeDeg < -70.0)
    }

    @Test
    fun twoSeparateTurnsAreDetected() {
        val first = generate(straightBeforeS = 8, turnSeconds = 3.0, straightAfterS = 0)
        val second = generate(
            straightBeforeS = 8,
            turnSeconds = 3.0,
            straightAfterS = 8,
            turnRatePerSec = -30.0,
            startTime = first.last().t + 8_000,
            startX = first.last().let { xOf(it) },
            startY = first.last().let { yOf(it) },
            startHeadingDeg = 90.0
        )
        val result = RideAnalyzer().analyze(first + second)
        assertEquals("corners=${result.corners.map { it.headingChangeDeg }}", 2, result.corners.size)
    }

    @Test
    fun gentleWanderDoesNotCreateCorners() {
        val fixes = generate(
            straightBeforeS = 60,
            turnSeconds = 0.0,
            straightAfterS = 0,
            speedMps = 5.0,
            noiseM = 1.0
        )
        val result = RideAnalyzer().analyze(fixes)
        assertEquals("corners=${result.corners.map { it.headingChangeDeg }}", 0, result.corners.size)
    }

    @Test
    fun turnStillDetectedWithGpsNoise() {
        val fixes = generate(
            straightBeforeS = 10,
            turnSeconds = 3.0,
            straightAfterS = 10,
            noiseM = 1.2
        )
        val result = RideAnalyzer().analyze(fixes)
        assertEquals("corners=${result.corners.map { it.headingChangeDeg }}", 1, result.corners.size)
        assertTrue(abs(result.corners.first().headingChangeDeg) in 65.0..120.0)
    }

    private fun generate(
        straightBeforeS: Int,
        turnSeconds: Double,
        straightAfterS: Int,
        turnRatePerSec: Double = 30.0,
        speedMps: Double = 5.0,
        noiseM: Double = 0.0,
        startTime: Long = 1_700_000_000_000L,
        startX: Double = 0.0,
        startY: Double = 0.0,
        startHeadingDeg: Double = 0.0
    ): List<RawFix> {
        var x = startX
        var y = startY
        var heading = startHeadingDeg
        var time = startTime
        val fixes = mutableListOf<RawFix>()
        var index = 0

        fun emit() {
            val rad = Math.toRadians(heading)
            val lateral = if (noiseM > 0.0) {
                listOf(1.0, -1.0, 0.6, -0.6)[index % 4] * noiseM
            } else {
                0.0
            }
            val nx = x + lateral * cos(rad)
            val ny = y - lateral * sin(rad)
            fixes += RawFix(
                t = time,
                lat = baseLat + ny / mPerDegLat,
                lon = baseLon + nx / mPerDegLon,
                speedMps = speedMps,
                accuracyM = 5.0
            )
            index++
        }

        emit()
        repeat(straightBeforeS) {
            time += 1000
            val rad = Math.toRadians(heading)
            x += speedMps * sin(rad)
            y += speedMps * cos(rad)
            emit()
        }

        val turnSteps = ceil(turnSeconds).toInt()
        repeat(turnSteps) {
            time += 1000
            heading += turnRatePerSec
            val rad = Math.toRadians(heading)
            x += speedMps * sin(rad)
            y += speedMps * cos(rad)
            emit()
        }

        repeat(straightAfterS) {
            time += 1000
            val rad = Math.toRadians(heading)
            x += speedMps * sin(rad)
            y += speedMps * cos(rad)
            emit()
        }
        return fixes
    }

    private fun xOf(fix: RawFix): Double = (fix.lon - baseLon) * mPerDegLon
    private fun yOf(fix: RawFix): Double = (fix.lat - baseLat) * mPerDegLat
}
