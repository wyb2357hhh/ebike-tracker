package com.ebike.tracker.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ebike.tracker.analysis.CornerMetricsCalculator
import com.ebike.tracker.analysis.CornerReport
import com.ebike.tracker.analysis.CornerScore
import com.ebike.tracker.analysis.LatLon
import com.ebike.tracker.analysis.PerformanceEngine
import com.ebike.tracker.analysis.RawFix
import com.ebike.tracker.analysis.RideMetricCalculator
import com.ebike.tracker.analysis.RideMetrics
import com.ebike.tracker.analysis.RideScore
import com.ebike.tracker.analysis.Suggestion
import com.ebike.tracker.analysis.TrackBuilder
import com.ebike.tracker.data.Corner
import com.ebike.tracker.data.CornerAttempt
import com.ebike.tracker.data.Ride
import com.ebike.tracker.data.RideRepository
import com.ebike.tracker.data.RideStatus
import com.ebike.tracker.data.Sample
import com.ebike.tracker.ui.components.MapMarker
import com.ebike.tracker.ui.components.SpeedChart
import com.ebike.tracker.ui.components.SpeedLegendBar
import com.ebike.tracker.ui.components.TrackMap
import com.ebike.tracker.ui.components.TrackPath
import com.ebike.tracker.ui.directionLabel
import com.ebike.tracker.ui.formatDate
import com.ebike.tracker.ui.formatDistance
import com.ebike.tracker.ui.formatDuration
import com.ebike.tracker.ui.formatSpeedKmh
import com.ebike.tracker.ui.rememberRepository
import com.ebike.tracker.ui.simpleViewModelFactory
import com.ebike.tracker.ui.theme.Accent
import com.ebike.tracker.ui.theme.AccentSoft
import com.ebike.tracker.ui.theme.Background
import com.ebike.tracker.ui.theme.Danger
import com.ebike.tracker.ui.theme.GridColor
import com.ebike.tracker.ui.theme.Surface as SurfaceColor
import com.ebike.tracker.ui.theme.SurfaceHigh
import com.ebike.tracker.ui.theme.TextMuted
import com.ebike.tracker.ui.theme.TextPrimary
import com.ebike.tracker.ui.theme.TrackColor
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

data class RideDetailUiState(
    val ride: Ride? = null,
    val samples: List<Sample> = emptyList(),
    val corners: List<Corner> = emptyList(),
    val loading: Boolean = true
)

class RideDetailViewModel(
    repository: RideRepository,
    rideId: Long
) : ViewModel() {
    val state = combine(
        repository.observeRide(rideId),
        repository.observeSamples(rideId),
        repository.observeCorners(rideId)
    ) { ride, samples, corners ->
        RideDetailUiState(ride = ride, samples = samples, corners = corners, loading = false)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = RideDetailUiState()
    )
}

@Composable
fun RideDetailScreen(
    rideId: Long,
    onBack: () -> Unit,
    onOpenCompare: (Long) -> Unit
) {
    val repository = rememberRepository()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val detailViewModel: RideDetailViewModel = viewModel(
        key = "ride-$rideId",
        factory = simpleViewModelFactory { RideDetailViewModel(repository, rideId) }
    )
    val state by detailViewModel.state.collectAsStateWithLifecycle()

    var selectedT by remember(rideId) { mutableStateOf<Long?>(null) }
    var selectedCorner by remember { mutableStateOf<Corner?>(null) }
    var showManualDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    val ride = state.ride
    val samples = state.samples
    val corners = state.corners

    val points = remember(samples) {
        TrackBuilder.build(
            samples.map {
                RawFix(it.t, it.lat, it.lon, it.speedMps, it.accuracyM)
            }
        )
    }
    val metrics = remember(points) { RideMetricCalculator.compute(points) }
    val reports = remember(corners, points) {
        corners.mapIndexedNotNull { index, corner ->
            CornerMetricsCalculator.compute(
                points = points,
                startT = corner.startT,
                endT = corner.endT,
                apexT = corner.apexT,
                apexSpeedMps = corner.apexSpeedMps,
                radiusM = corner.radiusM
            )?.let {
                CornerReport(
                    cornerId = corner.id,
                    index = index + 1,
                    direction = corner.direction,
                    headingChangeDeg = corner.headingChangeDeg,
                    radiusM = corner.radiusM,
                    metrics = it
                )
            }
        }
    }
    val cornerScores = remember(reports) {
        reports.associate { it.cornerId to PerformanceEngine.cornerScore(it.metrics) }
    }
    val score = metrics?.let { PerformanceEngine.rideScore(it, reports) }
    val suggestions = if (metrics != null && score != null) {
        PerformanceEngine.suggestions(metrics, reports, score)
    } else {
        emptyList()
    }

    val hasAnalysisTrack = points.size >= 2
    val trackPoints = remember(points, samples, hasAnalysisTrack) {
        if (hasAnalysisTrack) points.map { LatLon(it.lat, it.lon) }
        else samples.map { LatLon(it.lat, it.lon) }
    }
    val trackSpeeds = remember(points, samples, hasAnalysisTrack) {
        if (hasAnalysisTrack) points.map { it.speedMps }
        else samples.map { it.speedMps }
    }

    val selectedPoint = selectedT?.let { time ->
        samples.minByOrNull { abs(it.t - time) }
    }?.let { LatLon(it.lat, it.lon) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) {
                Text("← 返回", color = TextMuted)
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = "骑行详情",
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { showDeleteDialog = true }, enabled = ride != null) {
                Text("删除", color = Danger, fontSize = 13.sp)
            }
        }

        when {
            state.loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Accent)
                }
            }

            ride == null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("记录不存在", color = TextMuted)
                }
            }

            else -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 28.dp)
                ) {
                    if (ride.status == RideStatus.INTERRUPTED) {
                        Text(
                            text = "这次记录被中断，数据可能不完整",
                            color = Danger,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
                        )
                    }

                    TrackMap(
                        paths = listOf(
                            TrackPath(
                                points = trackPoints,
                                color = TrackColor,
                                speeds = trackSpeeds
                            )
                        ),
                        markers = corners.mapIndexed { index, corner ->
                            MapMarker(
                                lat = corner.apexLat,
                                lon = corner.apexLon,
                                label = "${index + 1}",
                                color = Accent
                            )
                        },
                        selected = selectedPoint,
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .fillMaxWidth()
                            .height(240.dp)
                            .clip(RoundedCornerShape(18.dp))
                    )

                    SpeedLegendBar(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 18.dp, top = 8.dp)
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Row(Modifier.fillMaxWidth()) {
                            StatCell(
                                "总时长",
                                formatDuration(metrics?.totalS ?: ride.durationS),
                                Modifier.weight(1f)
                            )
                            StatCell(
                                "里程",
                                formatDistance(metrics?.distanceM ?: ride.distanceM),
                                Modifier.weight(1f)
                            )
                            StatCell(
                                "均速 km/h",
                                formatSpeedKmh(metrics?.avgSpeedMps ?: ride.avgSpeedMps),
                                Modifier.weight(1f)
                            )
                            StatCell(
                                "最高 km/h",
                                formatSpeedKmh(metrics?.maxSpeedMps ?: ride.maxSpeedMps),
                                Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = metrics?.let { trimmedNote(it) }
                                ?: "已自动剔除起步前和到达后的静止",
                            color = TextMuted,
                            fontSize = 10.sp
                        )
                    }

                    SpeedChart(
                        samples = samples,
                        corners = corners,
                        selectedT = selectedT,
                        onSelect = { selectedT = it },
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .height(180.dp)
                    )

                    if (score != null) {
                        Spacer(Modifier.height(4.dp))
                        ScoreCard(
                            score = score,
                            metrics = metrics,
                            suggestions = suggestions
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "弯道 ${corners.size}",
                            color = TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            onClick = { showManualDialog = true },
                            enabled = samples.isNotEmpty()
                        ) {
                            Text("补标", color = Accent, fontSize = 13.sp)
                        }
                    }

                    if (corners.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .height(110.dp)
                                .background(SurfaceColor, RoundedCornerShape(16.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "没有识别到明显弯道\n可以点“补标”手动圈一段",
                                color = TextMuted,
                                fontSize = 12.sp
                            )
                        }
                    } else {
                        corners.forEachIndexed { index, corner ->
                            CornerRow(
                                index = index,
                                corner = corner,
                                report = reports.firstOrNull { it.cornerId == corner.id },
                                score = cornerScores[corner.id],
                                onClick = {
                                    selectedT = corner.apexT
                                    selectedCorner = corner
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    selectedCorner?.let { corner ->
        val index = corners.indexOfFirst { it.id == corner.id }
        val report = reports.firstOrNull { it.cornerId == corner.id }
        val cornerScore = cornerScores[corner.id]
        var attempts by remember(corner.id) {
            mutableStateOf<List<CornerAttempt>?>(null)
        }
        var showDetails by remember(corner.id) { mutableStateOf(false) }
        LaunchedEffect(corner.id) {
            attempts = corner.groupId?.let { repository.getAttemptsForGroup(it) }
                ?: emptyList()
        }

        Dialog(onDismissRequest = { selectedCorner = null }) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = SurfaceHigh
            ) {
                Column(
                    modifier = Modifier
                        .heightIn(max = 620.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(22.dp)
                ) {
                    Text(
                        text = "弯道 ${if (index >= 0) index + 1 else ""}",
                        color = TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${directionLabel(corner.direction)} · " +
                            "${abs(corner.headingChangeDeg).roundToInt()}° · " +
                            radiusText(corner.radiusM),
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "${formatSpeedKmh(corner.apexSpeedMps)} km/h",
                        color = Accent,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Light
                    )
                    Text("弯心最低速", color = TextMuted, fontSize = 11.sp)

                    if (report != null) {
                        val advice = PerformanceEngine.cornerAdvice(
                            report,
                            cornerScore ?: PerformanceEngine.cornerScore(report.metrics)
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = advice.headline,
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 20.sp
                        )
                        Spacer(Modifier.height(5.dp))
                        Text(
                            text = advice.reason,
                            color = TextMuted,
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "怎么骑",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(6.dp))
                        advice.actions.forEachIndexed { actionIndex, action ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 1.dp)
                                        .size(18.dp)
                                        .background(AccentSoft, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${actionIndex + 1}",
                                        color = Accent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = action,
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    } else {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "这次骑行的定位数据不足，无法展开弯道指标。",
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                    if (attempts == null) {
                        Text("正在读取同弯历史…", color = TextMuted, fontSize = 11.sp)
                    } else if (attempts.orEmpty().size <= 1) {
                        Text(
                            "同弯历史：只有这一次记录。跑同一路线再来一次就能对比。",
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                    } else {
                        val history = attempts.orEmpty()
                        val best = history.maxByOrNull { it.apexSpeedMps }
                        Text(
                            text = "同弯历史（${history.size} 次，最佳 " +
                                "${formatSpeedKmh(best?.apexSpeedMps ?: 0.0)} km/h）",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(6.dp))
                        history.takeLast(5).forEach { attempt ->
                            val isThis = attempt.cornerId == corner.id
                            val delta = attempt.apexSpeedMps - (best?.apexSpeedMps ?: 0.0)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = formatDate(attempt.rideStart) +
                                        if (isThis) " 本次" else "",
                                    color = if (isThis) TextPrimary else TextMuted,
                                    fontSize = 11.sp
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = "${formatSpeedKmh(attempt.apexSpeedMps)} km/h",
                                    color = if (isThis) Accent else TextPrimary,
                                    fontSize = 11.sp
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = if (delta > 0.05) {
                                        String.format(Locale.CHINA, "%+.1f", delta)
                                    } else if (delta < -0.05) {
                                        String.format(Locale.CHINA, "%+.1f", delta)
                                    } else {
                                        "最佳"
                                    },
                                    color = if (delta >= -0.05) Accent else TextMuted,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }

                    if (report != null) {
                        TextButton(onClick = { showDetails = !showDetails }) {
                            Text(
                                text = if (showDetails) "收起详细数据" else "看详细数据（数字是什么意思）",
                                color = Accent,
                                fontSize = 11.sp
                            )
                        }
                        if (showDetails) {
                            val m = report.metrics
                            MetricLine(
                                "速度（进/弯/出）",
                                "${if (m.entryAvailable) formatSpeedKmh(m.entrySpeedMps ?: 0.0) else "—"} → " +
                                    "${formatSpeedKmh(m.apexSpeedMps)} → " +
                                    "${if (m.exitAvailable) formatSpeedKmh(m.exitSpeedMps ?: 0.0) else "—"} km/h"
                            )
                            MetricLine(
                                "进弯前减速",
                                m.decelMps?.let { decel ->
                                    buildString {
                                        append("${formatSpeedKmh(decel)} km/h")
                                        m.decelTimeS?.let { append(" · ${secondsValue(it)}") }
                                        m.decelRateMps2?.let { append(" · ${decelPace(it)}") }
                                    }
                                } ?: "—"
                            )
                            MetricLine(
                                "弯里",
                                "${secondsValue(m.cornerTimeS)} · " +
                                    "${m.cornerDistanceM.roundToInt()} m · " +
                                    "${formatSpeedKmh(m.cornerAvgSpeedMps)} km/h"
                            )
                            MetricLine(
                                "抓地力",
                                if (m.reference30Mps > 0) {
                                    "用了干地上限的 " +
                                        "${((m.lateralG / PerformanceEngine.MAX_LATERAL_G) * 100).roundToInt().coerceIn(0, 100)}%" +
                                        " · 这个半径大约能到 ${formatSpeedKmh(m.reference30Mps)} km/h"
                                } else {
                                    "—"
                                }
                            )
                            MetricLine(
                                "出弯恢复",
                                m.recovery90S?.let { seconds ->
                                    "+${secondsValue(seconds)} / " +
                                        "${(m.recovery90M ?: 0.0).roundToInt()} m 回到进弯速度的九成"
                                } ?: "出弯窗口内没恢复"
                            )
                            if (cornerScore != null) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "弯道评分 ${cornerScore.total.roundToInt()} / 100 · " +
                                        "抓地 ${cornerScore.grip.roundToInt()} · " +
                                        "顺滑 ${cornerScore.smooth.roundToInt()}" +
                                        (cornerScore.exit?.let {
                                            " · 出弯 ${it.roundToInt()}"
                                        } ?: ""),
                                    color = TextMuted,
                                    fontSize = 11.sp
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "数字解释：入弯 = 开始转弯前，弯心 = 弯道最深、通常最慢，" +
                                    "出弯 = 车身回正；抓地上限按干沥青算，湿滑路面要更低。",
                                color = TextMuted,
                                fontSize = 10.sp,
                                lineHeight = 15.sp
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = {
                                scope.launch {
                                    repository.deleteCorner(corner.id)
                                    selectedCorner = null
                                }
                            }
                        ) {
                            Text("删除这个弯", color = Danger, fontSize = 13.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        if (corner.groupId != null) {
                            TextButton(
                                onClick = {
                                    val groupId = corner.groupId
                                    selectedCorner = null
                                    onOpenCompare(groupId)
                                }
                            ) {
                                Text("同弯对比", color = Accent, fontSize = 13.sp)
                            }
                        }
                        TextButton(onClick = { selectedCorner = null }) {
                            Text("关闭", color = TextMuted, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }

    if (showManualDialog && samples.isNotEmpty()) {
        val firstT = samples.first().t
        val totalSeconds = ((samples.last().t - firstT) / 1000L).coerceAtLeast(1L)
        val anchor = selectedT?.let { ((it - firstT) / 1000L).coerceIn(0L, totalSeconds) }
        val defaultEnd = anchor ?: minOf(6L, totalSeconds)
        var startText by remember(showManualDialog) {
            mutableStateOf((defaultEnd - 3L).coerceAtLeast(0L).toString())
        }
        var endText by remember(showManualDialog) {
            mutableStateOf(defaultEnd.toString())
        }
        var errorText by remember(showManualDialog) { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            title = { Text("手动补标弯道") },
            text = {
                Column {
                    Text(
                        text = "输入相对第一个定位点的起止秒数，这段区间内会取最低速作为弯心速度。" +
                            if (anchor != null) "已按你在曲线上的点选预填。" else "共 $totalSeconds 秒。",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = startText,
                            onValueChange = { startText = it.filter(Char::isDigit) },
                            label = { Text("开始") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = endText,
                            onValueChange = { endText = it.filter(Char::isDigit) },
                            label = { Text("结束") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (errorText != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(errorText.orEmpty(), color = Danger, fontSize = 11.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val startSeconds = startText.toLongOrNull()
                        val endSeconds = endText.toLongOrNull()
                        if (startSeconds == null || endSeconds == null || endSeconds <= startSeconds) {
                            errorText = "结束时间要大于开始时间"
                        } else {
                            scope.launch {
                                val cornerId = repository.addManualCorner(
                                    rideId,
                                    firstT + startSeconds * 1000L,
                                    firstT + endSeconds * 1000L
                                )
                                if (cornerId == null) {
                                    errorText = "这段区间没有足够的数据"
                                } else {
                                    showManualDialog = false
                                    Toast.makeText(context, "已补标弯道", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showManualDialog = false }) { Text("取消") }
            }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("删除这次骑行？") },
            text = { Text("轨迹、速度曲线和弯道记录会一起删除，无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        scope.launch {
                            repository.deleteRide(rideId)
                            onBack()
                        }
                    }
                ) { Text("删除", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text("取消") }
            }
        )
    }
}

private fun radiusText(radiusM: Double): String {
    return if (radiusM.isFinite() && radiusM in 1.0..500.0) {
        "半径约 ${radiusM.roundToInt()} m"
    } else {
        "半径未知"
    }
}

private fun kmhValue(mps: Double?): String =
    mps?.let { "${formatSpeedKmh(it)} km/h" } ?: "—"

private fun secondsValue(seconds: Double): String =
    String.format(Locale.CHINA, "%.1f s", seconds)

private fun decelPace(rateMps2: Double): String = when {
    rateMps2 > 2.0 -> "刹得偏急"
    rateMps2 > 1.2 -> "力度正常"
    else -> "很柔和"
}

private fun trimmedNote(metrics: RideMetrics): String {
    val start = metrics.trimmedStartS.roundToInt()
    val end = metrics.trimmedEndS.roundToInt()
    return when {
        start >= 1 && end >= 1 -> "已自动剔除起步前 $start 秒、到达后 $end 秒的静止"
        start >= 1 -> "已自动剔除起步前 $start 秒的静止"
        end >= 1 -> "已自动剔除到达后 $end 秒的静止"
        else -> "统计窗口从开始移动到到达为止"
    }
}

private fun scoreColor(value: Double): Color = when {
    value >= 80.0 -> Color(0xFF57B36B)
    value >= 60.0 -> Color(0xFFE5C04A)
    else -> Color(0xFFE05252)
}

@Composable
private fun StatCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, color = TextMuted, fontSize = 10.sp)
        Spacer(Modifier.height(3.dp))
        Text(value, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ScoreCard(
    score: RideScore,
    metrics: RideMetrics,
    suggestions: List<Suggestion>
) {
    var showHelp by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .fillMaxWidth()
            .background(SurfaceColor, RoundedCornerShape(18.dp))
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = "本次评分",
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = score.overall.roundToInt().toString(),
                color = scoreColor(score.overall),
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold
            )
            Text(" /100", color = TextMuted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "途中停车 ${metrics.stopCount} 次 · " +
                "15 km/h 以下 ${(metrics.lowSpeedRatio * 100).roundToInt()}% · " +
                "25 km/h 以上 ${(metrics.cruiseRatio * 100).roundToInt()}%",
            color = TextMuted,
            fontSize = 10.sp
        )
        Spacer(Modifier.height(12.dp))

        if (score.corner != null) {
            ScoreBar("弯道", score.corner, "抓地 / 出弯 / 顺滑")
            Spacer(Modifier.height(9.dp))
        } else {
            Text(
                text = "本次没有可评分的弯道，总分只由节奏与效率组成",
                color = TextMuted,
                fontSize = 10.sp
            )
            Spacer(Modifier.height(9.dp))
        }
        ScoreBar("节奏", score.rhythm, "停车 / 低速 / 巡航")
        Spacer(Modifier.height(9.dp))
        ScoreBar("效率", score.efficiency, "停车 / 急加速 / 急刹")

        Spacer(Modifier.height(14.dp))
        Text(
            text = "建议",
            color = TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(6.dp))
        suggestions.forEach { suggestion ->
            Text(
                text = "· ${suggestion.text}",
                color = TextMuted,
                fontSize = 11.sp,
                lineHeight = 17.sp
            )
            Spacer(Modifier.height(5.dp))
        }

        TextButton(
            onClick = { showHelp = !showHelp },
            modifier = Modifier.padding(top = 2.dp)
        ) {
            Text(
                text = if (showHelp) "收起评分说明" else "评分说明",
                color = Accent,
                fontSize = 11.sp
            )
        }
        if (showHelp) {
            Text(
                text = "固定刻度，不同次、不同半径可以直接比较。\n" +
                    "弯道分：弯心用掉多少抓地力（60%）+ 多快回到进弯速度（25%）+ 减速顺不顺（15%）。\n" +
                    "节奏分：停车占 40% + 15 km/h 以下占 30% + 25 km/h 以上占 30%。\n" +
                    "效率分：只看停车、急加速、急刹次数；不按车速扣分，避免“骑得快就不省电”的误导。\n" +
                    "总分 = 弯道 50% + 节奏 30% + 效率 20%；没有弯道时按 60/40。\n" +
                    "抓地参考按干沥青算，不是鼓励目标；湿滑或轮胎一般时请明显放慢。",
                color = TextMuted,
                fontSize = 10.sp,
                lineHeight = 15.sp
            )
        }
    }
}

@Composable
private fun ScoreBar(
    label: String,
    value: Double,
    hint: String
) {
    val fraction = (value / 100.0).toFloat().coerceIn(0f, 1f)
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = TextPrimary, fontSize = 12.sp)
            Text("  $hint", color = TextMuted, fontSize = 9.sp)
            Spacer(Modifier.weight(1f))
            Text(
                text = value.roundToInt().toString(),
                color = scoreColor(value),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .background(GridColor, RoundedCornerShape(2.dp))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(4.dp)
                    .background(scoreColor(value), RoundedCornerShape(2.dp))
            )
        }
    }
}

@Composable
private fun MetricLine(label: String, value: String, hint: String? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = TextMuted,
            fontSize = 11.sp,
            modifier = Modifier.width(112.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(value, color = TextPrimary, fontSize = 12.sp)
            if (hint != null) {
                Text(hint, color = TextMuted, fontSize = 9.sp)
            }
        }
    }
}

@Composable
private fun CornerRow(
    index: Int,
    corner: Corner,
    report: CornerReport?,
    score: CornerScore?,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(SurfaceColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .background(AccentSoft, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "${index + 1}",
                color = Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${directionLabel(corner.direction)} · ${abs(corner.headingChangeDeg).roundToInt()}°",
                color = TextPrimary,
                fontSize = 14.sp
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = buildString {
                    append(radiusText(corner.radiusM))
                    if (score != null) append(" · 评分 ${score.total.roundToInt()}")
                },
                color = TextMuted,
                fontSize = 11.sp
            )
            val metrics = report?.metrics
            if (metrics != null && (metrics.entryAvailable || metrics.exitAvailable)) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "入弯 ${kmhValue(metrics.entrySpeedMps)} → " +
                        "出弯 ${kmhValue(metrics.exitSpeedMps)}",
                    color = TextMuted,
                    fontSize = 10.sp
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = formatSpeedKmh(corner.apexSpeedMps),
                color = Accent,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold
            )
            Text("弯心 km/h", color = TextMuted, fontSize = 10.sp)
        }
    }
}
