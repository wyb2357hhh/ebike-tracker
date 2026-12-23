package com.ebike.tracker.analysis

import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class Suggestion(val text: String)

/**
 * Plain-language coaching for one corner: what happened, and where to brake
 * and where to open the throttle. Technical numbers stay in the detail view.
 */
data class CornerAdvice(
    val headline: String,
    val reason: String,
    val actions: List<String>
)

data class CornerReport(
    val cornerId: Long,
    val index: Int,
    val direction: Int,
    val headingChangeDeg: Double,
    val radiusM: Double,
    val metrics: CornerMetrics
)

data class CornerScore(
    val total: Double,
    val grip: Double,
    val exit: Double?,
    val smooth: Double
)

data class RideScore(
    val corner: Double?,
    val rhythm: Double,
    val efficiency: Double,
    val overall: Double
)

/**
 * Fixed-scale scoring plus evidence-based suggestions.
 *
 * Corner grip is scored against 0.30 g on dry asphalt; above that the score
 * saturates, so chasing a higher apex speed cannot inflate the result.
 */
object PerformanceEngine {
    const val MAX_LATERAL_G = 0.30

    fun cornerScore(m: CornerMetrics): CornerScore {
        val grip = ((m.lateralG / MAX_LATERAL_G) * 100.0).coerceIn(0.0, 100.0)

        var penalty = 0.0
        val decelRate = m.decelRateMps2
        if (decelRate != null) {
            penalty += when {
                decelRate > 3.0 -> 20.0
                decelRate > 2.0 -> 12.0
                decelRate > 1.2 -> 5.0
                else -> 0.0
            }
        }
        if (m.apexSpeedMps < 3.0) penalty += 12.0
        val smooth = (100.0 - penalty).coerceIn(20.0, 100.0)

        val exit = m.recovery90S?.let { seconds ->
            val timePenalty = max(0.0, seconds - 5.0) * 8.0
            val distancePenalty = max(0.0, (m.recovery90M ?: 0.0) - 60.0) * 0.3
            (100.0 - timePenalty - distancePenalty).coerceIn(30.0, 100.0)
        }

        val total = if (exit != null) {
            grip * 0.60 + exit * 0.25 + smooth * 0.15
        } else {
            grip * 0.75 + smooth * 0.25
        }
        return CornerScore(total, grip, exit, smooth)
    }

    fun rideScore(metrics: RideMetrics, corners: List<CornerReport>): RideScore {
        val cornerScores = corners.map { cornerScore(it.metrics).total }
        val corner = cornerScores.takeIf { it.isNotEmpty() }?.average()

        val stopScore = (100.0 - metrics.stoppedRatio * 500.0).coerceIn(0.0, 100.0)
        val lowScore = (100.0 - metrics.lowSpeedRatio * 250.0).coerceIn(0.0, 100.0)
        val cruiseScore = ((metrics.cruiseRatio / 0.60) * 100.0).coerceIn(0.0, 100.0)
        val rhythm = stopScore * 0.40 + lowScore * 0.30 + cruiseScore * 0.30

        val efficiency = (100.0 -
            metrics.stops.size * 15.0 -
            metrics.hardAccelCount * 4.0 -
            metrics.hardBrakeCount * 3.0).coerceIn(30.0, 100.0)

        val overall = if (corner != null) {
            corner * 0.50 + rhythm * 0.30 + efficiency * 0.20
        } else {
            rhythm * 0.60 + efficiency * 0.40
        }
        return RideScore(corner, rhythm, efficiency, overall)
    }

    fun cornerAdvice(report: CornerReport, score: CornerScore): CornerAdvice {
        val m = report.metrics
        val radiusKnown = m.reference30Mps > 0.0
        val target = if (radiusKnown) {
            min(m.reference30Mps, m.apexSpeedMps + 0.7)
        } else {
            m.apexSpeedMps
        }
        val gainKmh = ((target - m.apexSpeedMps) * 3.6).coerceAtLeast(0.0)
        val canGain = radiusKnown && target > m.apexSpeedMps + 0.1
        val gripShare = ((m.lateralG / MAX_LATERAL_G) * 100.0).roundToInt().coerceIn(0, 100)

        val headline = when {
            !radiusKnown -> "这个弯的半径没算准，先按下面的动作把节奏骑顺。"
            score.total >= 85.0 -> "这个弯已经骑得不错：弯心 ${kmh(m.apexSpeedMps)}，按这个半径的干地抓地大约能到 ${kmh(target)}。"
            canGain -> "还能再快一点：弯心 ${kmh(m.apexSpeedMps)}，干地正常抓地大约能到 ${kmh(target)}，" +
                "还有约 ${oneDecimal(gainKmh)} km/h 余量。"
            else -> "弯心速度已经够用：${kmh(m.apexSpeedMps)}，接近这个半径的干地参考 ${kmh(m.reference30Mps)}。"
        }

        val reason = buildString {
            if (radiusKnown) append("弯心用掉的抓地力约是干地上限的 $gripShare%。")
            val decel = m.decelMps
            if (decel != null && decel > 0.05) {
                append("进弯前减了 ${kmh(decel)}")
                val rate = m.decelRateMps2
                if (rate != null) {
                    append(
                        when {
                            rate > 2.0 -> "，而且刹得偏急。"
                            rate > 1.2 -> "，刹车力度正常。"
                            else -> "，刹得很柔和。"
                        }
                    )
                } else {
                    append("。")
                }
            }
            m.recovery90S?.let {
                append("出弯 ${sec(it)} 后回到进弯速度的九成。")
            }
        }.ifBlank { "这次弯道数据不完整，只能给出大致方向。" }

        val entryAction = when {
            !m.entryAvailable || m.entrySpeedMps == null ->
                "这个弯离起点或终点太近，看不到完整的进弯速度；下次把它放在路线中段再测。"
            (m.decelMps ?: 0.0) >= 1.1 -> {
                val rate = m.decelRateMps2
                if (rate != null && rate > 2.0) {
                    "减速点提前：在弯口前 5–10 米先松油门，用更轻、更长的刹车把速度降下来，" +
                        "进弯后就不用再补刹。"
                } else {
                    "减速放在进弯前的直线段：提前一点松油门滑行，用更轻的刹车从 " +
                        "${kmh(m.entrySpeedMps)} 降到弯心附近，别到了弯口才重刹。"
                }
            }
            else -> "这次进弯几乎没有多余刹车，节奏不错；视线好时可以晚一点松油门，带着速度进弯。"
        }

        val apexAction = when {
            !radiusKnown -> "弯心速度先不用刻意追，把进弯和出弯的节奏骑顺更重要。"
            canGain -> "加速点放在弯心之后：刚过弯心、车身开始回正时就轻轻给油，" +
                "弯心试着快 1–2 km/h（约 ${kmh(target)}），不要等到完全出弯才加。"
            else -> "弯心已经接近这个半径的干地参考，别再硬加；把注意力放在出弯走直、早点给油。"
        }

        val exitAction = when {
            !m.exitAvailable ->
                "出弯数据不完整（这个弯太靠近起点或终点），没法判断给油时机；下次把它放在路线中段再测。"
            m.recovery90S == null ->
                "出弯后一直没回到进弯速度的九成：如果不是在慢速路段，就是给油太晚了。"
            m.recovery90S > 6.0 ->
                "出弯给油偏晚：车身回正到一半就可以轻轻给油，不用等完全直；" +
                    "这次用了 ${sec(m.recovery90S)} 才回到进弯速度的九成。"
            else -> "出弯给油时机不错，继续保持。"
        }

        val smoothAction = if (score.smooth < 80.0) {
            "这次扣分主要在减速不够顺：先把刹车点提前、力度放轻，再谈更快。"
        } else {
            null
        }

        val actions = buildList {
            add(entryAction)
            add(apexAction)
            add(exitAction)
            smoothAction?.let { add(it) }
        }.distinct().take(3)

        return CornerAdvice(headline = headline, reason = reason, actions = actions)
    }

    fun suggestions(
        metrics: RideMetrics,
        corners: List<CornerReport>,
        score: RideScore
    ): List<Suggestion> {
        val out = mutableListOf<Suggestion>()

        val improvable = corners
            .filter { it.metrics.entryAvailable && it.metrics.decelMps != null }
            .maxByOrNull { it.metrics.decelMps ?: 0.0 }
        if (improvable != null) {
            val m = improvable.metrics
            val decel = m.decelMps ?: 0.0
            if (decel >= 1.1 && improvable.radiusM in 8.0..500.0) {
                val entry = m.entrySpeedMps ?: m.apexSpeedMps
                val target = min(
                    m.reference30Mps,
                    m.apexSpeedMps + 0.7
                ).coerceAtLeast(m.apexSpeedMps)
                val gain = if (target > m.apexSpeedMps + 0.1) {
                    m.cornerDistanceM * (1.0 / m.apexSpeedMps - 1.0 / target)
                } else {
                    0.0
                }
                val action = if (target > m.apexSpeedMps + 0.1) {
                    "进弯前提前 5–10 米松油门、轻刹，弯心试着到 ${kmh(target)}；这个弯约快 ${sec(gain)}。"
                } else {
                    "弯心已经接近这个半径的正常抓地，优先把走线走顺，不要硬加。"
                }
                out += Suggestion(
                    "弯 ${improvable.index}：入弯 ${kmh(entry)} → 弯心 ${kmh(m.apexSpeedMps)}" +
                        "（-${kmh(decel)}）。按这个半径的干地抓地，大约能到 ${kmh(m.reference30Mps)}；$action"
                )
            }
        }

        val slowExit = corners
            .mapNotNull { it.metrics.recovery90S?.let { seconds -> it to seconds } }
            .filter { it.second > 8.0 }
            .maxByOrNull { it.second }
        if (slowExit != null) {
            out += Suggestion(
                "弯 ${slowExit.first.index} 出弯后 ${sec(slowExit.second)}才回到入弯速度的 90%，" +
                    "弯心后段就可以开始给油，不必等车身完全回正。"
            )
        }

        if (metrics.stopCount > 0 && metrics.stoppedRatio > 0.04) {
            out += Suggestion(
                "途中停了 ${metrics.stopCount} 次，共 ${sec(metrics.stoppedS.toDouble())}；" +
                    "每次从 0 加速到 25 km/h 大约多用 0.7 Wh，相当于 60 米续航。能少停一次就同时省时省电。"
            )
        }

        if (metrics.lowSpeedRatio > 0.20) {
            val lowSeconds = metrics.lowSpeedRatio * metrics.totalS
            out += Suggestion(
                "15 km/h 以下占 ${pct(metrics.lowSpeedRatio)}（${sec(lowSeconds)}），" +
                    "是均速被拉低的主因；这段如果能绕开或提前并入主路，收益比直道拧油门大。"
            )
        }

        if (metrics.cruiseRatio > 0.40 && metrics.cruiseSdMps < 1.0 && out.size < 3) {
            out += Suggestion(
                "25 km/h 以上占 ${pct(metrics.cruiseRatio)}，巡航波动只有 " +
                    "${String.format(Locale.CHINA, "%.1f", metrics.cruiseSdMps * 3.6)} km/h，" +
                    "油门很稳，保持。"
            )
        }

        val truncated = corners.filter { !it.metrics.exitAvailable }
        if (truncated.isNotEmpty() && out.size < 3) {
            out += Suggestion(
                "有 ${truncated.size} 个弯在路线起点/终点附近，入弯或出弯数据不完整；" +
                    "把弯放在路线中段再测一次，评分才可靠。"
            )
        }

        if (out.isEmpty()) {
            out += Suggestion(
                "这次数据完整，弯道、节奏和省电习惯都没有明显短板；" +
                    "下一轮可以用同一条路线做 2–3 次，观察弯心速度是否稳定。"
            )
        }
        return out.take(3)
    }

    private fun kmh(mps: Double): String =
        String.format(Locale.CHINA, "%.1f km/h", mps * 3.6)

    private fun oneDecimal(value: Double): String =
        String.format(Locale.CHINA, "%.1f", value)

    private fun sec(seconds: Double): String =
        if (seconds < 10.0) {
            String.format(Locale.CHINA, "%.1f 秒", seconds)
        } else {
            String.format(Locale.CHINA, "%d 秒", seconds.toInt())
        }

    private fun pct(ratio: Double): String =
        String.format(Locale.CHINA, "%d%%", (ratio * 100).toInt())
}
