package com.ebike.tracker.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RideDao {
    @Insert
    suspend fun insert(ride: Ride): Long

    @Update
    suspend fun update(ride: Ride)

    @Query("SELECT * FROM rides WHERE id = :id")
    suspend fun getById(id: Long): Ride?

    @Query("SELECT * FROM rides WHERE id = :id")
    fun observeById(id: Long): Flow<Ride?>

    @Query("SELECT * FROM rides WHERE status = :status")
    suspend fun getByStatus(status: String): List<Ride>

    @Query(
        """
        SELECT r.*, (SELECT COUNT(*) FROM corners c WHERE c.rideId = r.id) AS cornerCount
        FROM rides r
        WHERE r.status != 'RECORDING'
        ORDER BY r.startTime DESC
        """
    )
    fun observeAllWithCount(): Flow<List<RideWithCount>>

    @Query("DELETE FROM rides WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM rides ORDER BY startTime ASC")
    suspend fun getAll(): List<Ride>

    @Query("SELECT * FROM rides WHERE status != 'RECORDING' ORDER BY startTime ASC")
    suspend fun getFinished(): List<Ride>
}

@Dao
interface SampleDao {
    @Insert
    suspend fun insert(sample: Sample): Long

    @Query("SELECT * FROM samples WHERE rideId = :rideId ORDER BY t ASC")
    suspend fun getForRide(rideId: Long): List<Sample>

    @Query("SELECT * FROM samples WHERE rideId = :rideId ORDER BY t ASC")
    fun observeForRide(rideId: Long): Flow<List<Sample>>

    @Query(
        "SELECT * FROM samples WHERE rideId = :rideId AND t BETWEEN :startT AND :endT ORDER BY t ASC"
    )
    suspend fun getRange(rideId: Long, startT: Long, endT: Long): List<Sample>

    @Query("SELECT * FROM samples ORDER BY rideId ASC, t ASC")
    suspend fun getAll(): List<Sample>
}

@Dao
interface CornerDao {
    @Insert
    suspend fun insert(corner: Corner): Long

    @Query("SELECT * FROM corners WHERE id = :id")
    suspend fun getById(id: Long): Corner?

    @Query("SELECT * FROM corners WHERE rideId = :rideId ORDER BY apexT ASC")
    fun observeForRide(rideId: Long): Flow<List<Corner>>

    @Query("SELECT * FROM corners WHERE rideId = :rideId ORDER BY apexT ASC")
    suspend fun getForRide(rideId: Long): List<Corner>

    @Query("SELECT * FROM corners WHERE groupId = :groupId ORDER BY apexT ASC")
    suspend fun getForGroup(groupId: Long): List<Corner>

    @Query("DELETE FROM corners WHERE rideId = :rideId")
    suspend fun deleteForRide(rideId: Long)

    @Query("DELETE FROM corners WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COUNT(*) FROM corners WHERE groupId = :groupId")
    suspend fun countForGroup(groupId: Long): Int

    @Query(
        """
        SELECT c.id AS cornerId,
               c.rideId AS rideId,
               r.startTime AS rideStart,
               c.apexT AS apexT,
               c.apexLat AS apexLat,
               c.apexLon AS apexLon,
               c.apexSpeedMps AS apexSpeedMps,
               c.headingChangeDeg AS headingChangeDeg,
               c.direction AS direction,
               c.startT AS startT,
               c.endT AS endT
        FROM corners c
        INNER JOIN rides r ON r.id = c.rideId
        WHERE c.groupId = :groupId
        ORDER BY r.startTime ASC
        """
    )
    fun observeAttempts(groupId: Long): Flow<List<CornerAttempt>>

    @Query(
        """
        SELECT c.id AS cornerId,
               c.rideId AS rideId,
               r.startTime AS rideStart,
               c.apexT AS apexT,
               c.apexLat AS apexLat,
               c.apexLon AS apexLon,
               c.apexSpeedMps AS apexSpeedMps,
               c.headingChangeDeg AS headingChangeDeg,
               c.direction AS direction,
               c.startT AS startT,
               c.endT AS endT
        FROM corners c
        INNER JOIN rides r ON r.id = c.rideId
        WHERE c.groupId = :groupId
        ORDER BY r.startTime ASC
        """
    )
    suspend fun getAttempts(groupId: Long): List<CornerAttempt>

    @Query("SELECT * FROM corners ORDER BY rideId ASC, apexT ASC")
    suspend fun getAll(): List<Corner>
}

@Dao
interface CornerGroupDao {
    @Insert
    suspend fun insert(group: CornerGroup): Long

    @Update
    suspend fun update(group: CornerGroup)

    @Query("SELECT * FROM corner_groups")
    suspend fun getAll(): List<CornerGroup>

    @Query("SELECT * FROM corner_groups WHERE id = :id")
    suspend fun getById(id: Long): CornerGroup?

    @Query("SELECT * FROM corner_groups WHERE id = :id")
    fun observeById(id: Long): Flow<CornerGroup?>

    @Query("DELETE FROM corner_groups WHERE id = :id")
    suspend fun deleteById(id: Long)
}
