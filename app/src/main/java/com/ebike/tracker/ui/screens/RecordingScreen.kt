package com.ebike.tracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ebike.tracker.location.RecordingState
import com.ebike.tracker.location.RideService
import com.ebike.tracker.ui.formatDistance
import com.ebike.tracker.ui.formatDuration
import com.ebike.tracker.ui.formatSpeedKmh
import com.ebike.tracker.ui.theme.Accent
import com.ebike.tracker.ui.theme.Background
import com.ebike.tracker.ui.theme.Danger
import com.ebike.tracker.ui.theme.Surface
import com.ebike.tracker.ui.theme.TextMuted
import com.ebike.tracker.ui.theme.TextPrimary

@Composable
fun RecordingScreen(
    onFinished: (Long) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val isRecording by RecordingState.isRecording.collectAsStateWithLifecycle()
    val elapsed by RecordingState.elapsedS.collectAsStateWithLifecycle()
    val distance by RecordingState.distanceM.collectAsStateWithLifecycle()
    val speed by RecordingState.speedMps.collectAsStateWithLifecycle()
    val sampleCount by RecordingState.sampleCount.collectAsStateWithLifecycle()
    val finishedRideId by RecordingState.finishedRideId.collectAsStateWithLifecycle()
    val error by RecordingState.error.collectAsStateWithLifecycle()
    var stopping by remember { mutableStateOf(false) }

    LaunchedEffect(finishedRideId) {
        val rideId = finishedRideId
        if (rideId != null) {
            RecordingState.finishSignalConsumed()
            onFinished(rideId)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) {
                Text("← 返回", color = TextMuted)
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = if (isRecording) "记录中" else "已结束",
                color = if (isRecording) Accent else TextMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }

        if (!isRecording && finishedRideId == null && !stopping) {
            Spacer(Modifier.weight(1f))
            Text(
                text = "没有正在进行的记录",
                color = TextMuted,
                fontSize = 14.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(Modifier.weight(1f))
            return@Column
        }

        Spacer(Modifier.height(42.dp))
        Text("当前速度", color = TextMuted, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = formatSpeedKmh(speed),
                style = MaterialTheme.typography.displayLarge,
                color = TextPrimary
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "km/h",
                color = TextMuted,
                fontSize = 14.sp,
                modifier = Modifier.padding(bottom = 12.dp)
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = formatDuration(elapsed),
            color = TextPrimary,
            fontSize = 40.sp,
            fontWeight = FontWeight.Light
        )
        Text("已记录时间", color = TextMuted, fontSize = 12.sp)

        Spacer(Modifier.height(28.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricTile(
                label = "距离",
                value = formatDistance(distance),
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "定位点",
                value = sampleCount.toString(),
                modifier = Modifier.weight(1f)
            )
        }

        if (error != null) {
            Spacer(Modifier.height(16.dp))
            Text(error.orEmpty(), color = Danger, fontSize = 12.sp)
        }

        Spacer(Modifier.weight(1f))

        Button(
            onClick = {
                stopping = true
                RideService.stop(context)
            },
            enabled = !stopping && isRecording,
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Accent,
                contentColor = Color(0xFF1B0C05),
                disabledContainerColor = Surface,
                disabledContentColor = TextMuted
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
        ) {
            if (stopping) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = TextMuted
                )
                Spacer(Modifier.width(10.dp))
                Text("正在分析弯道…")
            } else {
                Text("结束记录", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "返回不会结束记录；结束后会保存并自动分析弯道。",
            color = TextMuted,
            fontSize = 11.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(Surface, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Text(label, color = TextMuted, fontSize = 11.sp)
        Spacer(Modifier.height(4.dp))
        Text(value, color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Medium)
    }
}
