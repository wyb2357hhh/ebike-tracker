package com.ebike.tracker.diag

import android.content.Context
import com.ebike.tracker.analysis.Geo
import com.ebike.tracker.data.Corner
import com.ebike.tracker.data.CornerGroup
import com.ebike.tracker.data.Ride
import com.ebike.tracker.data.RideExportSnapshot
import com.ebike.tracker.data.RideRepository
import com.ebike.tracker.data.RideStatus
import com.ebike.tracker.data.Sample
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.roundToInt

/**
 * Packages everything needed to review a test ride off-device:
 * human summary, raw 1 Hz samples, detected corners, grouping info,
 * device/environment metadata and the runtime event log.
 */
class RideExporter(
    private val context: Context,
    private val repository: RideRepository
) {

    suspend fun export(): File = withContext(Dispatchers.IO) {
        DiagLog.log("export", "packaging started")
        val snapshot = repository.snapshotForExport()
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        pruneOldExports(dir)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val file = File(dir, "ebike-diag-$stamp.zip")

        val firstFix = snapshot.samples.groupBy { it.rideId }
            .mapValues { (_, samples) -> samples.first().t }

        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            fun put(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("summary.txt", buildSummary(snapshot))
            put("metadata.json", DeviceInfo.metadataJson(context))
            put("rides.csv", buildRidesCsv(snapshot, firstFix))
            put("corners.csv", buildCornersCsv(snapshot, firstFix))
            put("groups.csv", buildGroupsCsv(snapshot.groups))
            put("samples.csv", buildSamplesCsv(snapshot, firstFix))
            put("events.log", DiagLog.readAll())
        }

        DiagLog.log(
            "export",
            "file=${file.name} rides=${snapshot.rides.size} samples=${snapshot.samples.size} " +
                "corners=${snapshot.corners.size} bytes=${file.length()}"
        )
        file
    }

    private fun pruneOldExports(dir: File) {
        dir.listFiles()
            ?.sortedByDescending { it.lastModified() }
            ?.drop(3)
            ?.forEach { it.delete() }
    }

    private fun buildSummary(snapshot: RideExportSnapshot): String {
        val sb = StringBuilder()
        val samplesByRide = snapshot.samples.groupBy { it.rideId }
        val cornersByRide = snapshot.corners.groupBy { it.rideId }
        val groupCounts = snapshot.groups.associate { it.id to it.count }

        sb.appendLine("弯道记录 · 实验数据")
        sb.appendLine("导出时间: ${time(System.currentTimeMillis())}")
        sb.appendLine(DeviceInfo.environmentSummary(context))
        sb.appendLine()
        sb.appendLine("== 总览 ==")
        sb.appendLine(
            "骑行 ${snapshot.rides.size} 次 / 定位点 ${snapshot.samples.size} 个 / " +
                "弯道 ${snapshot.corners.size} 个 / 同弯组 ${snapshot.groups.size} 个"
        )
        val repeated = snapshot.groups.count { it.count >= 2 }
        sb.appendLine("其中可对比的同弯组（≥2 次经过）: $repeated")
        sb.appendLine()
        sb.appendLine("检测参数: 转角≥${CornerConfigText.MIN_TURN}°，转角速率≥${CornerConfigText.MIN_RATE}°/s，" +
            "持续 ${CornerConfigText.MIN_DUR}–${CornerConfigText.MAX_DUR}s，精度≤${CornerConfigText.MAX_ACC}m；" +
            "同弯匹配半径 ${CornerConfigText.GROUP_RADIUS}m")
        sb.appendLine()

        if (snapshot.rides.isEmpty()) {
            sb.appendLine("还没有骑行记录。")
            return sb.toString()
        }

        for (ride in snapshot.rides.sortedBy { it.startTime }) {
            val samples = samplesByRide[ride.id].orEmpty().sortedBy { it.t }
            val corners = cornersByRide[ride.id].orEmpty().sortedBy { it.apexT }
            val stats = RideStats.compute(ride, samples, corners)

            sb.appendLine("== 骑行 ${ride.id} · ${time(ride.startTime)} ==")
            sb.appendLine(
                "状态: ${ride.status}  时长 ${clock(ride.durationS.toDouble())}  " +
                    "骑行 ${clock(ride.movingS.toDouble())}  停止 ${clock(ride.stoppedS.toDouble())}  " +
                    "距离 ${"%.2f".format(Locale.US, ride.distanceM / 1000.0)} km  " +
                    "均速 ${fmt(ride.avgSpeedMps * 3.6)} km/h  最高 ${fmt(ride.maxSpeedMps * 3.6)} km/h"
            )
            if (samples.isEmpty()) {
                sb.appendLine("定位点: 0（没有采到 GPS，检查权限/后台限制）")
            } else {
                sb.appendLine(
                    "定位点: ${samples.size}  首个定位延迟 ${fmt(stats.firstFixDelayS)} s  " +
                        "间隔中位 ${fmt(stats.medianIntervalS)} s / 最大 ${fmt(stats.maxIntervalS)} s  " +
                        ">3s 断档 ${stats.gapCount} 次"
                )
                sb.appendLine(
                    "精度: 中位 ${fmt(stats.accuracyP50)} m / P90 ${fmt(stats.accuracyP90)} m / " +
                        ">30m ${stats.accuracyOver30} 个  " +
                        "零速点 ${stats.zeroSpeedCount} 个 (${(stats.zeroSpeedRatio * 100).roundToInt()}%)  " +
                        "最大相邻跳变 ${fmt(stats.maxJumpM)} m (${fmt(stats.maxJumpMps)} m/s)"
                )
                stats.warnings.forEach { sb.appendLine("注意: $it") }
            }
            sb.appendLine("弯道: ${corners.size} 个")

            if (corners.isNotEmpty() && samples.isNotEmpty()) {
                val firstT = samples.first().t
                corners.forEachIndexed { index, corner ->
                    val group = corner.groupId?.let { "同弯组 $it（共 ${groupCounts[it] ?: "?"} 次）" } ?: "无同弯组"
                    sb.appendLine(
                        "  #${index + 1} ${if (corner.direction > 0) "右" else "左"}弯 " +
                            "${corner.headingChangeDeg.roundToInt()}° " +
                            "半径${radius(corner.radiusM)} 弯心 ${fmt(corner.apexSpeedMps * 3.6)} km/h " +
                            "区间 ${offset(corner.startT, firstT)}–${offset(corner.endT, firstT)} " +
                            "弯心 ${offset(corner.apexT, firstT)} · $group"
                    )
                }
            }
            sb.appendLine()
        }

        if (snapshot.groups.isNotEmpty()) {
            sb.appendLine("== 同弯组 ==")
            for (group in snapshot.groups.sortedBy { it.id }) {
                sb.appendLine(
                    "组 ${group.id}: ${if (group.direction > 0) "右" else "左"}弯 " +
                        "${group.headingChangeDeg.roundToInt()}° 累计 ${group.count} 次 " +
                        "中心 ${"%.6f".format(Locale.US, group.centerLat)}, ${"%.6f".format(Locale.US, group.centerLon)}"
                )
            }
            sb.appendLine()
        }

        sb.appendLine("原始数据见 samples.csv / corners.csv，运行事件见 events.log。")
        return sb.toString()
    }

    private fun buildRidesCsv(snapshot: RideExportSnapshot, firstFix: Map<Long, Long>): String {
        val samplesByRide = snapshot.samples.groupBy { it.rideId }
        val cornersByRide = snapshot.corners.groupBy { it.rideId }
        val sb = StringBuilder()
        sb.appendLine(
            "rideId,startEpochMs,endEpochMs,durationS,movingS,stoppedS,distanceM,avgSpeedMps,maxSpeedMps,status," +
                "cornerCount,fixCount,firstFixDelayS,medianIntervalS,maxIntervalS,gapOver3s," +
                "accuracyP50M,accuracyP90M,accuracyOver30,zeroSpeedCount,zeroSpeedRatio,maxJumpM,maxJumpMps"
        )
        for (ride in snapshot.rides.sortedBy { it.startTime }) {
            val samples = samplesByRide[ride.id].orEmpty().sortedBy { it.t }
            val corners = cornersByRide[ride.id].orEmpty()
            val stats = RideStats.compute(ride, samples, corners)
            sb.appendLine(
                listOf(
                    ride.id.toString(),
                    ride.startTime.toString(),
                    (ride.endTime ?: 0L).toString(),
                    ride.durationS.toString(),
                    ride.movingS.toString(),
                    ride.stoppedS.toString(),
                    fmt(ride.distanceM, 1),
                    fmt(ride.avgSpeedMps, 3),
                    fmt(ride.maxSpeedMps, 3),
                    ride.status,
                    corners.size.toString(),
                    samples.size.toString(),
                    fmt(stats.firstFixDelayS),
                    fmt(stats.medianIntervalS),
                    fmt(stats.maxIntervalS),
                    stats.gapCount.toString(),
                    fmt(stats.accuracyP50),
                    fmt(stats.accuracyP90),
                    stats.accuracyOver30.toString(),
                    stats.zeroSpeedCount.toString(),
                    fmt(stats.zeroSpeedRatio, 3),
                    fmt(stats.maxJumpM),
                    fmt(stats.maxJumpMps)
                ).joinToString(",")
            )
        }
        return sb.toString()
    }

    private fun buildCornersCsv(snapshot: RideExportSnapshot, firstFix: Map<Long, Long>): String {
        val sb = StringBuilder()
        sb.appendLine(
            "rideId,cornerId,groupId,startOffsetS,endOffsetS,apexOffsetS,apexSpeedMps,apexSpeedKmh," +
                "headingChangeDeg,direction,radiusM"
        )
        for (corner in snapshot.corners.sortedWith(compareBy({ it.rideId }, { it.apexT }))) {
            val base = firstFix[corner.rideId]
            sb.appendLine(
                listOf(
                    corner.rideId.toString(),
                    corner.id.toString(),
                    (corner.groupId ?: 0L).toString(),
                    base?.let { fmt((corner.startT - it) / 1000.0) } ?: "",
                    base?.let { fmt((corner.endT - it) / 1000.0) } ?: "",
                    base?.let { fmt((corner.apexT - it) / 1000.0) } ?: "",
                    fmt(corner.apexSpeedMps, 3),
                    fmt(corner.apexSpeedMps * 3.6),
                    fmt(corner.headingChangeDeg, 1),
                    corner.direction.toString(),
                    fmt(corner.radiusM)
                ).joinToString(",")
            )
        }
        return sb.toString()
    }

    private fun buildGroupsCsv(groups: List<CornerGroup>): String {
        val sb = StringBuilder()
        sb.appendLine("groupId,centerLat,centerLon,direction,headingChangeDeg,count,createdAtEpochMs")
        for (group in groups.sortedBy { it.id }) {
            sb.appendLine(
                listOf(
                    group.id.toString(),
                    fmt(group.centerLat, 6),
                    fmt(group.centerLon, 6),
                    group.direction.toString(),
                    fmt(group.headingChangeDeg, 1),
                    group.count.toString(),
                    group.createdAt.toString()
                ).joinToString(",")
            )
        }
        return sb.toString()
    }

    private fun buildSamplesCsv(snapshot: RideExportSnapshot, firstFix: Map<Long, Long>): String {
        val sb = StringBuilder()
        sb.appendLine("rideId,tEpochMs,tOffsetS,lat,lon,speedMps,accuracyM,bearingDeg,altitudeM")
        for (sample in snapshot.samples.sortedWith(compareBy({ it.rideId }, { it.t }))) {
            val base = firstFix[sample.rideId]
            sb.appendLine(
                listOf(
                    sample.rideId.toString(),
                    sample.t.toString(),
                    base?.let { fmt((sample.t - it) / 1000.0) } ?: "",
                    fmt(sample.lat, 6),
                    fmt(sample.lon, 6),
                    fmt(sample.speedMps, 3),
                    fmt(sample.accuracyM),
                    fmt(sample.bearingDeg, 1),
                    fmt(sample.altitudeM)
                ).joinToString(",")
            )
        }
        return sb.toString()
    }

    private fun fmt(value: Double, decimals: Int = 1): String =
        String.format(Locale.US, "%.${decimals}f", value)

    private fun time(epochMs: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date(epochMs))

    private fun clock(seconds: Double): String {
        val total = seconds.toLong().coerceAtLeast(0)
        return String.format(Locale.US, "%d:%02d", total / 60, total % 60)
    }

    private fun offset(t: Long, firstT: Long): String = clock((t - firstT) / 1000.0)

    private fun radius(radiusM: Double): String =
        if (radiusM.isFinite() && radiusM in 1.0..500.0) "约 ${radiusM.roundToInt()}m" else "未知"
}

private data class RideStats(
    val firstFixDelayS: Double,
    val medianIntervalS: Double,
    val maxIntervalS: Double,
    val gapCount: Int,
    val accuracyP50: Double,
    val accuracyP90: Double,
    val accuracyOver30: Int,
    val zeroSpeedCount: Int,
    val zeroSpeedRatio: Double,
    val maxJumpM: Double,
    val maxJumpMps: Double,
    val warnings: List<String>
) {
    companion object {
        fun compute(ride: Ride, samples: List<Sample>, corners: List<Corner>): RideStats {
            if (samples.isEmpty()) {
                return RideStats(0.0, 0.0, 0.0, 0, 0.0, 0.0, 0, 0, 0.0, 0.0, 0.0, emptyList())
            }
            val sorted = samples.sortedBy { it.t }
            val intervals = sorted.zipWithNext { a, b -> (b.t - a.t) / 1000.0 }
                .filter { it > 0.0 }
            val gaps = intervals.filter { it > 3.0 }
            val accuracies = sorted.map { it.accuracyM }.sorted()
            val zeroSpeed = sorted.count { it.speedMps < 0.05 }

            var maxJumpM = 0.0
            var maxJumpMps = 0.0
            for (i in 1 until sorted.size) {
                val a = sorted[i - 1]
                val b = sorted[i]
                val dt = (b.t - a.t) / 1000.0
                if (dt < 0.2 || dt > 6.0) continue
                val step = Geo.distanceM(a.lat, a.lon, b.lat, b.lon)
                if (step > maxJumpM) {
                    maxJumpM = step
                    maxJumpMps = step / dt
                }
            }

            val firstFixDelay = (sorted.first().t - ride.startTime) / 1000.0
            val zeroRatio = zeroSpeed.toDouble() / sorted.size
            val accP90 = percentile(accuracies, 0.9)
            val warnings = buildList {
                if (firstFixDelay > 20.0) add("首个定位等待 ${firstFixDelay.roundToInt()} 秒，可能室内或权限/后台受限")
                if (gaps.isNotEmpty()) add("存在 ${gaps.size} 次超过 3 秒的定位断档，最大 ${maxInterval(intervals)} 秒")
                if (accP90 > 15.0) add("定位精度偏差较大（P90 ${accP90.roundToInt()} m）")
                if (zeroRatio > 0.2) add("${(zeroRatio * 100).roundToInt()}% 的点速度为 0，可能该机型 GPS 未提供 Doppler 速度")
                if (ride.status == RideStatus.INTERRUPTED) add("记录被中断，统计可能不完整")
                if (corners.isEmpty() && sorted.size > 30) add("未识别到弯道，若路线上有弯需检查阈值")
            }

            return RideStats(
                firstFixDelayS = firstFixDelay.coerceAtLeast(0.0),
                medianIntervalS = percentile(intervals.sorted(), 0.5),
                maxIntervalS = maxInterval(intervals),
                gapCount = gaps.size,
                accuracyP50 = percentile(accuracies, 0.5),
                accuracyP90 = accP90,
                accuracyOver30 = sorted.count { it.accuracyM > 30.0 },
                zeroSpeedCount = zeroSpeed,
                zeroSpeedRatio = zeroRatio,
                maxJumpM = maxJumpM,
                maxJumpMps = maxJumpMps,
                warnings = warnings
            )
        }

        private fun percentile(sorted: List<Double>, p: Double): Double {
            if (sorted.isEmpty()) return 0.0
            val index = ((sorted.size - 1) * p).roundToInt().coerceIn(0, sorted.size - 1)
            return sorted[index]
        }

        private fun maxInterval(intervals: List<Double>): Double =
            intervals.maxOrNull() ?: 0.0
    }
}

private object CornerConfigText {
    private val config = com.ebike.tracker.analysis.CornerConfig()
    val MIN_TURN: Double = config.minTurnDeg
    val MIN_RATE: Double = config.minTurnRateDegPerSec
    val MIN_DUR: Double = config.minDurationS
    val MAX_DUR: Double = config.maxDurationS
    val MAX_ACC: Double = config.maxAccuracyM
    val GROUP_RADIUS: Double = com.ebike.tracker.analysis.CornerGrouper.MATCH_RADIUS_M
}
