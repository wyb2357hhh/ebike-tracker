package com.ebike.tracker.ui.components

import android.graphics.Paint
import android.os.Bundle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.MapView
import com.amap.api.maps.model.BitmapDescriptorFactory
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.LatLngBounds
import com.amap.api.maps.model.MarkerOptions
import com.amap.api.maps.model.PolylineOptions
import com.ebike.tracker.BuildConfig
import com.ebike.tracker.analysis.Geo
import com.ebike.tracker.analysis.LatLon
import com.ebike.tracker.ui.theme.GridColor
import com.ebike.tracker.ui.theme.Surface
import com.ebike.tracker.ui.theme.TextMuted
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class TrackPath(
    val points: List<LatLon>,
    val color: Color,
    /** Optional per-point speed (m/s); when present the line is coloured by speed. */
    val speeds: List<Double>? = null
)

private val SpeedSlow = Color(0xFFE05252)
private val SpeedLow = Color(0xFFE08A3C)
private val SpeedMid = Color(0xFFE5C04A)
private val SpeedFast = Color(0xFF57B36B)

fun speedColor(metersPerSecond: Double): Color {
    val kmh = (metersPerSecond * 3.6).coerceIn(0.0, 32.0).toFloat()
    return when {
        kmh <= 12f -> lerp(SpeedSlow, SpeedLow, kmh / 12f)
        kmh <= 20f -> lerp(SpeedLow, SpeedMid, (kmh - 12f) / 8f)
        kmh <= 28f -> lerp(SpeedMid, SpeedFast, (kmh - 20f) / 8f)
        else -> SpeedFast
    }
}

private fun speedBin(metersPerSecond: Double): Int =
    ((metersPerSecond * 3.6).coerceIn(0.0, 32.0) / 32.0 * 5.0).roundToInt().coerceIn(0, 5)

private fun binColor(bin: Int): Color = speedColor(bin * 32.0 / 5.0 / 3.6)

data class MapMarker(
    val lat: Double,
    val lon: Double,
    val label: String,
    val color: Color
)

@Composable
fun TrackMap(
    paths: List<TrackPath>,
    modifier: Modifier = Modifier,
    markers: List<MapMarker> = emptyList(),
    selected: LatLon? = null,
    showFallbackNote: Boolean = true
) {
    val validPaths = paths.filter { it.points.size >= 2 }
    if (validPaths.isEmpty()) {
        Box(modifier.background(Surface), contentAlignment = Alignment.Center) {
            Text("没有可显示的轨迹", color = TextMuted)
        }
        return
    }

    Box(modifier) {
        if (BuildConfig.AMAP_KEY.isBlank()) {
            CanvasTrackMap(
                validPaths, markers, selected,
                Modifier.fillMaxSize(), showFallbackNote
            )
        } else {
            AmapTrackMap(validPaths, markers, selected, Modifier.fillMaxSize())
        }
    }
}

/**
 * Speed-colour key rendered outside the map so it can never cover the track.
 */
@Composable
fun SpeedLegendBar(modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text("轨迹颜色", color = TextMuted, fontSize = 10.sp)
        Spacer(Modifier.width(8.dp))
        Text("慢", color = TextMuted, fontSize = 9.sp)
        Spacer(Modifier.width(4.dp))
        Box(
            modifier = Modifier
                .width(104.dp)
                .height(5.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(SpeedSlow, SpeedLow, SpeedMid, SpeedFast)
                    ),
                    androidx.compose.foundation.shape.RoundedCornerShape(3.dp)
                )
        )
        Spacer(Modifier.width(4.dp))
        Text("快", color = TextMuted, fontSize = 9.sp)
        Spacer(Modifier.width(8.dp))
        Text("12 / 20 / 28 km/h", color = TextMuted, fontSize = 9.sp)
    }
}

private class MapRenderState {
    var lastFitKey: String? = null
    var lastSelected: LatLon? = null
}

@Composable
private fun AmapTrackMap(
    paths: List<TrackPath>,
    markers: List<MapMarker>,
    selected: LatLon?,
    modifier: Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember {
        MapView(context).apply { onCreate(Bundle()) }
    }
    val renderState = remember { MapRenderState() }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            mapView.onResume()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDestroy()
        }
    }

    val fitKey = remember(paths) {
        buildString {
            paths.forEach {
                append(it.points.size)
                append(':')
                append(it.points.firstOrNull())
                append(':')
                append(it.points.lastOrNull())
                append('|')
            }
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { view ->
            val map = view.map
            map.mapType = AMap.MAP_TYPE_NIGHT
            map.uiSettings.apply {
                isZoomControlsEnabled = false
                isCompassEnabled = false
                isScaleControlsEnabled = false
                isRotateGesturesEnabled = false
                isTiltGesturesEnabled = false
            }
            map.clear()

            paths.forEach { path ->
                val points = path.points.map {
                    val gcj = Geo.wgs84ToGcj02(it.lat, it.lon)
                    LatLng(gcj.lat, gcj.lon)
                }
                val speeds = path.speeds
                if (speeds == null || speeds.size != points.size) {
                    map.addPolyline(
                        PolylineOptions()
                            .addAll(points)
                            .width(12f)
                            .color(path.color.toArgb())
                    )
                } else {
                    var runStart = 0
                    var runBin = speedBin((speeds[0] + speeds[1]) / 2.0)
                    for (i in 2 until points.size) {
                        val bin = speedBin((speeds[i - 1] + speeds[i]) / 2.0)
                        if (bin != runBin) {
                            map.addPolyline(
                                PolylineOptions()
                                    .addAll(points.subList(runStart, i))
                                    .width(12f)
                                    .color(binColor(runBin).toArgb())
                            )
                            runStart = i - 1
                            runBin = bin
                        }
                    }
                    map.addPolyline(
                        PolylineOptions()
                            .addAll(points.subList(runStart, points.size))
                            .width(12f)
                            .color(binColor(runBin).toArgb())
                    )
                }
            }

            markers.forEach { marker ->
                val gcj = Geo.wgs84ToGcj02(marker.lat, marker.lon)
                map.addMarker(
                    MarkerOptions()
                        .position(LatLng(gcj.lat, gcj.lon))
                        .title(marker.label)
                        .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_ORANGE))
                )
            }

            selected?.let { point ->
                val gcj = Geo.wgs84ToGcj02(point.lat, point.lon)
                map.addMarker(
                    MarkerOptions()
                        .position(LatLng(gcj.lat, gcj.lon))
                        .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE))
                        .zIndex(10f)
                )
            }

            if (fitKey != renderState.lastFitKey) {
                val builder = LatLngBounds.Builder()
                var hasPoint = false
                paths.forEach { path ->
                    path.points.forEach { point ->
                        val gcj = Geo.wgs84ToGcj02(point.lat, point.lon)
                        builder.include(LatLng(gcj.lat, gcj.lon))
                        hasPoint = true
                    }
                }
                markers.forEach { marker ->
                    val gcj = Geo.wgs84ToGcj02(marker.lat, marker.lon)
                    builder.include(LatLng(gcj.lat, gcj.lon))
                    hasPoint = true
                }
                if (hasPoint) {
                    runCatching {
                        map.moveCamera(CameraUpdateFactory.newLatLngBounds(builder.build(), 90))
                    }
                    renderState.lastFitKey = fitKey
                }
            }

            if (selected != null && selected != renderState.lastSelected) {
                val gcj = Geo.wgs84ToGcj02(selected.lat, selected.lon)
                map.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(LatLng(gcj.lat, gcj.lon), 17f)
                )
                renderState.lastSelected = selected
            }
        }
    )
}

@Composable
private fun CanvasTrackMap(
    paths: List<TrackPath>,
    markers: List<MapMarker>,
    selected: LatLon?,
    modifier: Modifier,
    showFallbackNote: Boolean
) {
    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF2F4F7.toInt()
            textAlign = Paint.Align.CENTER
        }
    }

    Box(modifier.background(Surface)) {
        Canvas(Modifier.fillMaxSize()) {
            val allPoints = buildList {
                paths.forEach { addAll(it.points) }
                markers.forEach { add(LatLon(it.lat, it.lon)) }
                selected?.let { add(it) }
            }
            if (allPoints.isEmpty()) return@Canvas

            val originLat = allPoints.map { it.lat }.average()
            val originLon = allPoints.map { it.lon }.average()
            val lonScale = cos(Math.toRadians(originLat))
            fun local(point: LatLon): Offset = Offset(
                x = ((point.lon - originLon) * 111320.0 * lonScale).toFloat(),
                y = ((point.lat - originLat) * 111132.0).toFloat()
            )

            var minX = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            allPoints.forEach { point ->
                val localPoint = local(point)
                minX = min(minX, localPoint.x)
                maxX = max(maxX, localPoint.x)
                minY = min(minY, localPoint.y)
                maxY = max(maxY, localPoint.y)
            }
            val spanX = max(maxX - minX, 12f)
            val spanY = max(maxY - minY, 12f)
            val padding = 28.dp.toPx()
            val scale = min(
                (size.width - padding * 2) / spanX,
                (size.height - padding * 2) / spanY
            )
            val centerX = (minX + maxX) / 2f
            val centerY = (minY + maxY) / 2f

            fun screen(point: LatLon): Offset {
                val localPoint = local(point)
                return Offset(
                    x = size.width / 2f + (localPoint.x - centerX) * scale,
                    y = size.height / 2f - (localPoint.y - centerY) * scale
                )
            }

            for (i in 1..3) {
                val y = size.height * i / 4f
                drawLine(GridColor, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            }

            paths.forEach { path ->
                val speeds = path.speeds
                if (speeds != null && speeds.size == path.points.size) {
                    for (i in 1 until path.points.size) {
                        val a = screen(path.points[i - 1])
                        val b = screen(path.points[i])
                        drawLine(
                            color = speedColor((speeds[i - 1] + speeds[i]) / 2.0),
                            start = a,
                            end = b,
                            strokeWidth = 3.5.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                } else {
                    val composePath = Path()
                    path.points.forEachIndexed { index, point ->
                        val screenPoint = screen(point)
                        if (index == 0) composePath.moveTo(screenPoint.x, screenPoint.y)
                        else composePath.lineTo(screenPoint.x, screenPoint.y)
                    }
                    drawPath(
                        path = composePath,
                        color = path.color,
                        style = Stroke(
                            width = 3.5.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            }

            labelPaint.textSize = 10.sp.toPx()
            markers.forEach { marker ->
                val screenPoint = screen(LatLon(marker.lat, marker.lon))
                drawCircle(marker.color, radius = 4.5.dp.toPx(), center = screenPoint)
                drawCircle(Color.White, radius = 4.5.dp.toPx(), center = screenPoint, style = Stroke(1.dp.toPx()))
                drawContext.canvas.nativeCanvas.drawText(
                    marker.label,
                    screenPoint.x,
                    screenPoint.y - 9.dp.toPx(),
                    labelPaint
                )
            }

            selected?.let { point ->
                val screenPoint = screen(point)
                drawCircle(Color.White, radius = 5.dp.toPx(), center = screenPoint)
                drawCircle(Color(0xFF4EA8DE), radius = 7.dp.toPx(), center = screenPoint, style = Stroke(2.dp.toPx()))
            }
        }

        if (showFallbackNote) {
            Text(
                text = "简化轨迹 · 未配置高德 Key",
                color = TextMuted,
                fontSize = 10.sp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
            )
        }
    }
}
