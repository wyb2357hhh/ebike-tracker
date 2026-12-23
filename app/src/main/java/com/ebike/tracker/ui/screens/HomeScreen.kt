package com.ebike.tracker.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ebike.tracker.data.RideRepository
import com.ebike.tracker.data.RideStatus
import com.ebike.tracker.data.RideWithCount
import com.ebike.tracker.diag.DiagLog
import com.ebike.tracker.diag.RideExporter
import com.ebike.tracker.location.RecordingState
import com.ebike.tracker.location.RideService
import com.ebike.tracker.ui.formatDate
import com.ebike.tracker.ui.formatDistance
import com.ebike.tracker.ui.formatDuration
import com.ebike.tracker.ui.formatSpeedKmh
import com.ebike.tracker.ui.rememberRepository
import com.ebike.tracker.ui.simpleViewModelFactory
import com.ebike.tracker.ui.theme.Accent
import com.ebike.tracker.ui.theme.Background
import com.ebike.tracker.ui.theme.Danger
import com.ebike.tracker.ui.theme.Surface as SurfaceColor
import com.ebike.tracker.ui.theme.SurfaceHigh
import com.ebike.tracker.ui.theme.TextMuted
import com.ebike.tracker.ui.theme.TextPrimary
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

class HomeViewModel(repository: RideRepository) : ViewModel() {
    val rides: StateFlow<List<RideWithCount>> = repository.ridesWithCount.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )
}

@Composable
fun HomeScreen(
    onOpenRecording: () -> Unit,
    onOpenRide: (Long) -> Unit
) {
    val context = LocalContext.current
    val repository = rememberRepository()
    val homeViewModel: HomeViewModel = viewModel(
        factory = simpleViewModelFactory { HomeViewModel(repository) }
    )
    val rides by homeViewModel.rides.collectAsStateWithLifecycle()
    val isRecording by RecordingState.isRecording.collectAsStateWithLifecycle()
    val finishedRideId by RecordingState.finishedRideId.collectAsStateWithLifecycle()
    val error by RecordingState.error.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    LaunchedEffect(finishedRideId) {
        val id = finishedRideId
        if (id != null) {
            RecordingState.finishSignalConsumed()
            onOpenRide(id)
        }
    }
    val prefs = remember {
        context.getSharedPreferences("ebike_settings", Context.MODE_PRIVATE)
    }

    var showPermissionDialog by remember { mutableStateOf(false) }
    var showGpsDialog by remember { mutableStateOf(false) }
    var showBackgroundHint by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    val exporter = remember { RideExporter(context.applicationContext, repository) }

    fun gpsEnabled(): Boolean {
        val manager = context.getSystemService(LocationManager::class.java)
        return runCatching {
            manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        }.getOrDefault(false)
    }

    fun begin() {
        if (starting) return
        starting = true
        scope.launch {
            var newRideId = 0L
            runCatching {
                newRideId = repository.startRide()
                RideService.start(context, newRideId)
                onOpenRecording()
            }.onFailure {
                RecordingState.error.value = "无法开始记录：${it.message}"
                if (newRideId > 0L) {
                    runCatching { repository.finishRide(newRideId, RideStatus.INTERRUPTED) }
                }
            }
            starting = false
        }
    }

    fun continueStart() {
        if (!gpsEnabled()) {
            showGpsDialog = true
            return
        }
        if (!prefs.getBoolean("background_hint_shown", false)) {
            showBackgroundHint = true
            return
        }
        begin()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val fineGranted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        if (fineGranted) {
            continueStart()
        } else {
            showPermissionDialog = true
        }
    }

    fun onStartClick() {
        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (fineGranted) {
            continueStart()
        } else {
            val permissions = buildList {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            permissionLauncher.launch(permissions.toTypedArray())
        }
    }

    fun exportLogs() {
        if (exporting) return
        exporting = true
        scope.launch {
            runCatching { exporter.export() }
                .onSuccess { file ->
                    runCatching { shareExport(context, file) }
                        .onFailure {
                            DiagLog.log("export", "share failed: ${it.message}")
                            Toast.makeText(context, "无法分享：${it.message}", Toast.LENGTH_LONG).show()
                        }
                }
                .onFailure {
                    DiagLog.log("export", "failed: ${it.message}")
                    Toast.makeText(context, "导出失败：${it.message}", Toast.LENGTH_LONG).show()
                }
            exporting = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "弯道记录",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "只留速度和走线",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
            TextButton(onClick = { exportLogs() }, enabled = !exporting) {
                Text(
                    text = if (exporting) "打包中…" else "导出日志",
                    color = TextMuted,
                    fontSize = 12.sp
                )
            }
        }

        Spacer(Modifier.height(26.dp))
        Surface(
            onClick = {
                if (isRecording) onOpenRecording() else onStartClick()
            },
            shape = RoundedCornerShape(22.dp),
            color = if (isRecording) SurfaceHigh else Accent,
            modifier = Modifier
                .fillMaxWidth()
                .height(86.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = if (isRecording) "正在记录" else if (starting) "启动中…" else "开始骑行",
                        color = if (isRecording) TextPrimary else Color(0xFF1B0C05),
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (isRecording) "点击查看当前记录" else "手动开始，手动结束",
                        color = if (isRecording) TextMuted else Color(0xCC1B0C05),
                        fontSize = 12.sp
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (isRecording) "查看" else "出发",
                    color = if (isRecording) TextPrimary else Color(0xFF1B0C05),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        if (isRecording) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "记录在后台继续，屏幕可以熄灭",
                color = TextMuted,
                fontSize = 12.sp
            )
        }

        if (error != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = error.orEmpty(),
                color = Danger,
                fontSize = 12.sp
            )
        }

        Spacer(Modifier.height(28.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "最近骑行",
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = rides.size.toString(),
                color = TextMuted,
                fontSize = 12.sp
            )
        }
        Spacer(Modifier.height(12.dp))

        if (rides.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "还没有记录\n把手机放进口袋，出发",
                    color = TextMuted,
                    fontSize = 13.sp
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(rides, key = { it.ride.id }) { item ->
                    RideRow(item = item, onClick = { onOpenRide(item.ride.id) })
                }
            }
        }
    }

    if (showPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionDialog = false },
            title = { Text("需要位置权限") },
            text = {
                Text("记录速度和轨迹需要“精确位置”。请在系统设置里允许该权限，选择“仅在使用时允许”即可。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPermissionDialog = false
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${context.packageName}")
                        )
                        context.startActivity(intent)
                    }
                ) { Text("去设置") }
            },
            dismissButton = {
                TextButton(onClick = { showPermissionDialog = false }) { Text("取消") }
            }
        )
    }

    if (showGpsDialog) {
        AlertDialog(
            onDismissRequest = { showGpsDialog = false },
            title = { Text("GPS 未开启") },
            text = { Text("请打开系统定位。室内可能长时间定不到位，建议到室外再开始。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showGpsDialog = false
                        context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                    }
                ) { Text("去开启") }
            },
            dismissButton = {
                TextButton(onClick = { showGpsDialog = false }) { Text("取消") }
            }
        )
    }

    if (showBackgroundHint) {
        AlertDialog(
            onDismissRequest = { showBackgroundHint = false },
            title = { Text("让记录活到终点") },
            text = {
                Text(
                    "手机放口袋、熄屏后，ColorOS 可能结束后台进程。建议允许本应用后台运行：\n\n" +
                        "设置 → 电池 → 应用耗电管理 → 允许后台活动\n" +
                        "应用管理 → 自启动 → 允许\n\n" +
                        "即使被系统中断，已记录的数据也会保留。"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        prefs.edit().putBoolean("background_hint_shown", true).apply()
                        showBackgroundHint = false
                        begin()
                    }
                ) { Text("知道了，开始") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        prefs.edit().putBoolean("background_hint_shown", true).apply()
                        showBackgroundHint = false
                    }
                ) { Text("取消") }
            }
        )
    }
}

private fun shareExport(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "application/zip"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "导出日志"))
}

@Composable
private fun RideRow(item: RideWithCount, onClick: () -> Unit) {
    val ride = item.ride
    Surface(
        color = SurfaceColor,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = formatDate(ride.startTime),
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    if (ride.status == RideStatus.INTERRUPTED) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "未完成",
                            color = Danger,
                            fontSize = 10.sp
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${formatDistance(ride.distanceM)} · ${formatDuration(ride.durationS)} · " +
                        "${formatSpeedKmh(ride.avgSpeedMps)} km/h 均速",
                    color = TextMuted,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "最高 ${formatSpeedKmh(ride.maxSpeedMps)} km/h",
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = item.cornerCount.toString(),
                    color = Accent,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "个弯",
                    color = TextMuted,
                    fontSize = 10.sp
                )
            }
        }
    }
}
