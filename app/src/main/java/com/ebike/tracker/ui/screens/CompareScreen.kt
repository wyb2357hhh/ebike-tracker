package com.ebike.tracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ebike.tracker.analysis.LatLon
import com.ebike.tracker.data.CornerAttempt
import com.ebike.tracker.data.CornerGroup
import com.ebike.tracker.data.RideRepository
import com.ebike.tracker.data.Sample
import com.ebike.tracker.ui.components.MapMarker
import com.ebike.tracker.ui.components.TrackMap
import com.ebike.tracker.ui.components.TrackPath
import com.ebike.tracker.ui.directionLabel
import com.ebike.tracker.ui.formatDate
import com.ebike.tracker.ui.formatSpeedKmh
import com.ebike.tracker.ui.rememberRepository
import com.ebike.tracker.ui.simpleViewModelFactory
import com.ebike.tracker.ui.theme.Accent
import com.ebike.tracker.ui.theme.Background
import com.ebike.tracker.ui.theme.GridColor
import com.ebike.tracker.ui.theme.Surface as SurfaceColor
import com.ebike.tracker.ui.theme.SurfaceHigh
import com.ebike.tracker.ui.theme.TextMuted
import com.ebike.tracker.ui.theme.TextPrimary
import com.ebike.tracker.ui.theme.TrackPalette
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlin.math.abs
import kotlin.math.roundToInt

data class CompareAttemptView(
    val attempt: CornerAttempt,
    val samples: List<Sample>
)

data class CompareUiState(
    val group: CornerGroup? = null,
    val attempts: List<CompareAttemptView> = emptyList(),
    val loading: Boolean = true
)

class CompareViewModel(
    repository: RideRepository,
    groupId: Long
) : ViewModel() {
    val state = combine(
        repository.observeGroup(groupId),
        repository.observeAttempts(groupId)
    ) { group, attempts ->
        group to attempts
    }.map { (group, attempts) ->
        CompareUiState(
            group = group,
            attempts = attempts.map { attempt ->
                CompareAttemptView(
                    attempt = attempt,
                    samples = repository.getSamplesForRange(
                        attempt.rideId,
                        attempt.startT,
                        attempt.endT
                    )
                )
            },
            loading = false
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CompareUiState()
    )
}

@Composable
fun CompareScreen(groupId: Long, onBack: () -> Unit) {
    val repository = rememberRepository()
    val compareViewModel: CompareViewModel = viewModel(
        key = "compare-$groupId",
        factory = simpleViewModelFactory { CompareViewModel(repository, groupId) }
    )
    val state by compareViewModel.state.collectAsStateWithLifecycle()
    var selectedIndex by remember { mutableStateOf<Int?>(null) }

    val group = state.group
    val attempts = state.attempts
    val bestSpeed = attempts.maxOfOrNull { it.attempt.apexSpeedMps }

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
                text = "同一弯道",
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(56.dp))
        }

        when {
            state.loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Accent)
                }
            }

            group == null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("弯道不存在", color = TextMuted)
                }
            }

            else -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 24.dp)
                ) {
                    Text(
                        text = "${directionLabel(group.direction)} · " +
                            "${abs(group.headingChangeDeg).roundToInt()}° · " +
                            "${attempts.size} 次经过",
                        color = TextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                    )

                    TrackMap(
                        paths = attempts.mapIndexed { index, view ->
                            TrackPath(
                                points = view.samples.map { LatLon(it.lat, it.lon) },
                                color = TrackPalette[index % TrackPalette.size].copy(
                                    alpha = if (selectedIndex == null || selectedIndex == index) 1f else 0.25f
                                )
                            )
                        },
                        markers = attempts.mapIndexed { index, view ->
                            MapMarker(
                                lat = view.attempt.apexLat,
                                lon = view.attempt.apexLon,
                                label = "${index + 1}",
                                color = TrackPalette[index % TrackPalette.size]
                            )
                        },
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .fillMaxWidth()
                            .height(260.dp)
                            .clip(RoundedCornerShape(18.dp)),
                        showFallbackNote = true
                    )

                    Spacer(Modifier.height(18.dp))

                    if (attempts.size <= 1) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .background(SurfaceColor, RoundedCornerShape(16.dp))
                                .padding(16.dp)
                        ) {
                            Text(
                                text = "再骑一次同一个弯，这里就会出现速度对比。",
                                color = TextMuted,
                                fontSize = 12.sp
                            )
                        }
                    }

                    attempts.forEachIndexed { index, view ->
                        val color = TrackPalette[index % TrackPalette.size]
                        val isBest = bestSpeed != null &&
                            abs(view.attempt.apexSpeedMps - bestSpeed) < 0.05
                        AttemptRow(
                            index = index,
                            view = view,
                            color = color,
                            bestSpeed = bestSpeed,
                            isBest = isBest,
                            selected = selectedIndex == index,
                            onClick = {
                                selectedIndex = if (selectedIndex == index) null else index
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AttemptRow(
    index: Int,
    view: CompareAttemptView,
    color: androidx.compose.ui.graphics.Color,
    bestSpeed: Double?,
    isBest: Boolean,
    selected: Boolean,
    onClick: () -> Unit
) {
    val apex = view.attempt.apexSpeedMps
    val fraction = if (bestSpeed != null && bestSpeed > 0.0) {
        (apex / bestSpeed).toFloat().coerceIn(0.02f, 1f)
    } else {
        0.02f
    }
    val deltaText = when {
        bestSpeed == null -> ""
        isBest -> "最快"
        apex < bestSpeed -> "慢 ${formatSpeedKmh(bestSpeed - apex)}"
        else -> "快 ${formatSpeedKmh(apex - bestSpeed)}"
    }

    Row(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) SurfaceHigh else SurfaceColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .background(color, CircleShape)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${index + 1} · ${formatDate(view.attempt.rideStart)}",
                    color = TextPrimary,
                    fontSize = 13.sp
                )
                if (isBest) {
                    Spacer(Modifier.width(8.dp))
                    Text("最快", color = Accent, fontSize = 10.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(GridColor, RoundedCornerShape(2.dp))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .background(color, RoundedCornerShape(2.dp))
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = formatSpeedKmh(apex),
                color = color,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = if (deltaText.isEmpty()) "km/h" else "km/h · $deltaText",
                color = TextMuted,
                fontSize = 10.sp
            )
        }
    }
}
