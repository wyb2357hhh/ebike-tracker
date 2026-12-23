package com.ebike.tracker.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

object RideStatus {
    const val RECORDING = "RECORDING"
    const val COMPLETED = "COMPLETED"
    const val INTERRUPTED = "INTERRUPTED"
}

@Entity(tableName = "rides")
data class Ride(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val startTime: Long,
    val endTime: Long? = null,
    val distanceM: Double = 0.0,
    val durationS: Long = 0L,
    @ColumnInfo(defaultValue = "0") val movingS: Long = 0L,
    @ColumnInfo(defaultValue = "0") val stoppedS: Long = 0L,
    val avgSpeedMps: Double = 0.0,
    val maxSpeedMps: Double = 0.0,
    val status: String = RideStatus.RECORDING
)

@Entity(
    tableName = "samples",
    foreignKeys = [
        ForeignKey(
            entity = Ride::class,
            parentColumns = ["id"],
            childColumns = ["rideId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("rideId")]
)
data class Sample(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val rideId: Long,
    val t: Long,
    val lat: Double,
    val lon: Double,
    val speedMps: Double,
    val accuracyM: Double,
    val bearingDeg: Double,
    val altitudeM: Double
)

@Entity(
    tableName = "corner_groups"
)
data class CornerGroup(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val centerLat: Double,
    val centerLon: Double,
    val direction: Int,
    val headingChangeDeg: Double,
    val count: Int,
    val createdAt: Long
)

@Entity(
    tableName = "corners",
    foreignKeys = [
        ForeignKey(
            entity = Ride::class,
            parentColumns = ["id"],
            childColumns = ["rideId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = CornerGroup::class,
            parentColumns = ["id"],
            childColumns = ["groupId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("rideId"), Index("groupId")]
)
data class Corner(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val rideId: Long,
    val groupId: Long? = null,
    val startT: Long,
    val endT: Long,
    val apexT: Long,
    val apexLat: Double,
    val apexLon: Double,
    val apexSpeedMps: Double,
    val headingChangeDeg: Double,
    val direction: Int,
    val radiusM: Double
)

data class RideWithCount(
    @Embedded val ride: Ride,
    val cornerCount: Int
)

data class CornerAttempt(
    val cornerId: Long,
    val rideId: Long,
    val rideStart: Long,
    val apexT: Long,
    val apexLat: Double,
    val apexLon: Double,
    val apexSpeedMps: Double,
    val headingChangeDeg: Double,
    val direction: Int,
    val startT: Long,
    val endT: Long
)
