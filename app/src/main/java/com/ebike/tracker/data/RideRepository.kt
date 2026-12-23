package com.ebike.tracker.data

import androidx.room.withTransaction
import com.ebike.tracker.analysis.CornerConfig
import com.ebike.tracker.analysis.CornerGroupSnapshot
import com.ebike.tracker.analysis.CornerGrouper
import com.ebike.tracker.analysis.DetectedCorner
import com.ebike.tracker.analysis.RawFix
import com.ebike.tracker.analysis.RideAnalyzer
import com.ebike.tracker.analysis.RideMetricCalculator
import com.ebike.tracker.diag.DiagLog
import kotlinx.coroutines.flow.Flow
import java.util.Locale
import kotlin.math.abs

data class RideExportSnapshot(
    val rides: List<Ride>,
    val samples: List<Sample>,
    val corners: List<Corner>,
    val groups: List<CornerGroup>
)

class RideRepository(
    private val db: AppDatabase,
    private val analyzer: RideAnalyzer = RideAnalyzer(CornerConfig())
) {
    val ridesWithCount: Flow<List<RideWithCount>> = db.rideDao().observeAllWithCount()

    fun observeRide(id: Long): Flow<Ride?> = db.rideDao().observeById(id)

    fun observeSamples(rideId: Long): Flow<List<Sample>> = db.sampleDao().observeForRide(rideId)

    fun observeCorners(rideId: Long): Flow<List<Corner>> = db.cornerDao().observeForRide(rideId)

    fun observeGroup(id: Long): Flow<CornerGroup?> = db.cornerGroupDao().observeById(id)

    fun observeAttempts(groupId: Long): Flow<List<CornerAttempt>> =
        db.cornerDao().observeAttempts(groupId)

    suspend fun getAttemptsForGroup(groupId: Long): List<CornerAttempt> =
        db.cornerDao().getAttempts(groupId)

    suspend fun startRide(now: Long = System.currentTimeMillis()): Long {
        return db.rideDao().insert(
            Ride(startTime = now, status = RideStatus.RECORDING)
        )
    }

    suspend fun addSample(
        rideId: Long,
        t: Long,
        lat: Double,
        lon: Double,
        speedMps: Double,
        accuracyM: Double,
        bearingDeg: Double,
        altitudeM: Double
    ) {
        db.sampleDao().insert(
            Sample(
                rideId = rideId,
                t = t,
                lat = lat,
                lon = lon,
                speedMps = speedMps,
                accuracyM = accuracyM,
                bearingDeg = bearingDeg,
                altitudeM = altitudeM
            )
        )
    }

    suspend fun finishRide(rideId: Long, status: String = RideStatus.COMPLETED) {
        db.withTransaction {
            val ride = db.rideDao().getById(rideId) ?: return@withTransaction
            val samples = db.sampleDao().getForRide(rideId)
            val fixes = samples.map {
                RawFix(it.t, it.lat, it.lon, it.speedMps, it.accuracyM)
            }
            val result = analyzer.analyze(fixes)
            val metrics = RideMetricCalculator.compute(result.points)
            val duration = metrics?.totalS ?: if (result.durationS > 0) {
                result.durationS
            } else if (samples.size >= 2) {
                (samples.last().t - samples.first().t) / 1000L
            } else {
                0L
            }

            db.rideDao().update(
                ride.copy(
                    endTime = samples.lastOrNull()?.t ?: ride.endTime,
                    distanceM = metrics?.distanceM ?: result.distanceM,
                    durationS = duration,
                    movingS = metrics?.movingS ?: 0L,
                    stoppedS = metrics?.stoppedS ?: 0L,
                    avgSpeedMps = metrics?.avgSpeedMps ?: result.avgSpeedMps,
                    maxSpeedMps = metrics?.maxSpeedMps ?: result.maxSpeedMps,
                    status = status
                )
            )

            db.cornerDao().deleteForRide(rideId)
            if (result.corners.isNotEmpty()) {
                val snapshots = db.cornerGroupDao().getAll()
                    .map { it.toSnapshot() }
                    .toMutableList()
                for (corner in result.corners) {
                    val groupId = attachGroup(corner, snapshots)
                    db.cornerDao().insert(corner.toEntity(rideId, groupId))
                }
            }
            cleanupGroupsLocked()

            DiagLog.log(
                "analysis",
                String.format(
                    Locale.US,
                    "ride=%d fixes=%d points=%d corners=%d distance=%.1fm duration=%ds moving=%ds stopped=%ds max=%.1fkm/h status=%s",
                    rideId,
                    fixes.size,
                    result.points.size,
                    result.corners.size,
                    metrics?.distanceM ?: result.distanceM,
                    duration,
                    metrics?.movingS ?: 0L,
                    metrics?.stoppedS ?: 0L,
                    metrics?.maxSpeedMps?.times(3.6) ?: (result.maxSpeedMps * 3.6),
                    status
                )
            )
        }
    }

    suspend fun snapshotForExport(): RideExportSnapshot = db.withTransaction {
        RideExportSnapshot(
            rides = db.rideDao().getAll(),
            samples = db.sampleDao().getAll(),
            corners = db.cornerDao().getAll(),
            groups = db.cornerGroupDao().getAll()
        )
    }

    suspend fun addManualCorner(rideId: Long, startT: Long, endT: Long): Long? {
        return db.withTransaction {
            val samples = db.sampleDao().getForRide(rideId)
            val fixes = samples.map {
                RawFix(it.t, it.lat, it.lon, it.speedMps, it.accuracyM)
            }
            val corner = analyzer.measureManual(fixes, startT, endT)
                ?: return@withTransaction null
            val snapshots = db.cornerGroupDao().getAll()
                .map { it.toSnapshot() }
                .toMutableList()
            val groupId = attachGroup(corner, snapshots)
            val cornerId = db.cornerDao().insert(corner.toEntity(rideId, groupId))
            DiagLog.log(
                "corner",
                String.format(
                    Locale.US,
                    "manual add ride=%d range=%d..%d apex=%d speed=%.1fkm/h heading=%.1f°",
                    rideId,
                    startT,
                    endT,
                    corner.apexT,
                    corner.apexSpeedMps * 3.6,
                    corner.headingChangeDeg
                )
            )
            cornerId
        }
    }

    suspend fun deleteCorner(cornerId: Long) {
        db.withTransaction {
            db.cornerDao().deleteById(cornerId)
            cleanupGroupsLocked()
            DiagLog.log("corner", "deleted corner=$cornerId")
        }
    }

    suspend fun deleteRide(rideId: Long) {
        db.withTransaction {
            db.rideDao().delete(rideId)
            cleanupGroupsLocked()
        }
    }

    suspend fun getSamplesForRange(rideId: Long, startT: Long, endT: Long): List<Sample> {
        return db.sampleDao().getRange(rideId, startT, endT)
    }

    suspend fun recoverInterrupted() {
        val active = db.rideDao().getByStatus(RideStatus.RECORDING)
        for (ride in active) {
            finishRide(ride.id, RideStatus.INTERRUPTED)
        }
    }

    /**
     * Recomputes trimmed stats for rides recorded before v0.2.
     * A moving time of zero means the ride predates the metric or never moved.
     */
    suspend fun backfillMetrics(): Int {
        var updated = 0
        for (ride in db.rideDao().getFinished()) {
            if (ride.movingS > 0) continue
            val samples = db.sampleDao().getForRide(ride.id)
            if (samples.size < 3) continue
            val fixes = samples.map {
                RawFix(it.t, it.lat, it.lon, it.speedMps, it.accuracyM)
            }
            val result = analyzer.analyze(fixes)
            val metrics = RideMetricCalculator.compute(result.points) ?: continue
            db.rideDao().update(
                ride.copy(
                    distanceM = metrics.distanceM,
                    durationS = metrics.totalS,
                    movingS = metrics.movingS,
                    stoppedS = metrics.stoppedS,
                    avgSpeedMps = metrics.avgSpeedMps,
                    maxSpeedMps = metrics.maxSpeedMps
                )
            )
            updated++
        }
        if (updated > 0) {
            DiagLog.log("analysis", "backfill metrics rides=$updated")
        }
        return updated
    }

    private suspend fun attachGroup(
        corner: DetectedCorner,
        snapshots: MutableList<CornerGroupSnapshot>
    ): Long {
        val match = CornerGrouper.bestMatch(corner, snapshots)
        if (match == null) {
            val group = CornerGroup(
                centerLat = corner.apexLat,
                centerLon = corner.apexLon,
                direction = corner.direction,
                headingChangeDeg = abs(corner.headingChangeDeg),
                count = 1,
                createdAt = System.currentTimeMillis()
            )
            val id = db.cornerGroupDao().insert(group)
            snapshots += group.copy(id = id).toSnapshot()
            return id
        }

        val count = match.count.toDouble()
        val updated = match.copy(
            centerLat = (match.centerLat * count + corner.apexLat) / (count + 1),
            centerLon = (match.centerLon * count + corner.apexLon) / (count + 1),
            headingChangeDeg =
                (match.headingChangeDeg * count + abs(corner.headingChangeDeg)) / (count + 1),
            count = match.count + 1
        )
        db.cornerGroupDao().update(updated.toEntity())
        val index = snapshots.indexOfFirst { it.id == match.id }
        if (index >= 0) snapshots[index] = updated else snapshots += updated
        return match.id
    }

    private suspend fun cleanupGroupsLocked() {
        for (group in db.cornerGroupDao().getAll()) {
            val corners = db.cornerDao().getForGroup(group.id)
            if (corners.isEmpty()) {
                db.cornerGroupDao().deleteById(group.id)
            } else {
                val updated = group.copy(
                    count = corners.size,
                    centerLat = corners.map { it.apexLat }.average(),
                    centerLon = corners.map { it.apexLon }.average(),
                    headingChangeDeg = corners.map { abs(it.headingChangeDeg) }.average()
                )
                if (updated != group) {
                    db.cornerGroupDao().update(updated)
                }
            }
        }
    }
}

private fun CornerGroup.toSnapshot(): CornerGroupSnapshot = CornerGroupSnapshot(
    id = id,
    centerLat = centerLat,
    centerLon = centerLon,
    direction = direction,
    headingChangeDeg = headingChangeDeg,
    count = count,
    createdAt = createdAt
)

private fun CornerGroupSnapshot.toEntity(): CornerGroup = CornerGroup(
    id = id,
    centerLat = centerLat,
    centerLon = centerLon,
    direction = direction,
    headingChangeDeg = headingChangeDeg,
    count = count,
    createdAt = createdAt
)

private fun DetectedCorner.toEntity(rideId: Long, groupId: Long): Corner = Corner(
    rideId = rideId,
    groupId = groupId,
    startT = startT,
    endT = endT,
    apexT = apexT,
    apexLat = apexLat,
    apexLon = apexLon,
    apexSpeedMps = apexSpeedMps,
    headingChangeDeg = headingChangeDeg,
    direction = direction,
    radiusM = radiusM
)
