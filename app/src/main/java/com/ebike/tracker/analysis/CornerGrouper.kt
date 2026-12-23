package com.ebike.tracker.analysis

import kotlin.math.abs

data class CornerGroupSnapshot(
    val id: Long,
    val centerLat: Double,
    val centerLon: Double,
    val direction: Int,
    val headingChangeDeg: Double,
    val count: Int,
    val createdAt: Long = 0L
)

object CornerGrouper {
    const val MATCH_RADIUS_M = 30.0
    const val HEADING_TOLERANCE_DEG = 45.0

    fun bestMatch(
        corner: DetectedCorner,
        groups: List<CornerGroupSnapshot>
    ): CornerGroupSnapshot? = groups
        .asSequence()
        .filter { it.direction == corner.direction }
        .filter { abs(it.headingChangeDeg - abs(corner.headingChangeDeg)) <= HEADING_TOLERANCE_DEG }
        .map {
            it to Geo.distanceM(
                corner.apexLat,
                corner.apexLon,
                it.centerLat,
                it.centerLon
            )
        }
        .filter { it.second <= MATCH_RADIUS_M }
        .minByOrNull { it.second }
        ?.first
}
